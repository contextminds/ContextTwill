package org.rknown.backend.api.utils

import com.google.protobuf.{ByteString => ProtobufByteString}
import com.typesafe.scalalogging.Logger
import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.GraphSourceFile
import org.rknown.backend.api.models.GraphSourceFile.{CompressionTempFile, CompressionTempFiles}
import org.rknown.backend.api.utils.ML.{logMdContent, maximumTokenLimit, parallelism}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.protobuf.services.{CompressDocumentRequest, MergeTextsAndCompressBody, MergeTextsAndCompressHeader, MergeTextsAndCompressRequest, MlServiceClient}
import org.rknown.backend.core.util.BasicExceptions.{ServiceException, ValidationException}
import org.rknown.backend.files.models.FileInfo

import scala.concurrent.{ExecutionContext, Future}

final class ML(val api: MlServiceClient, private val files: Files)(implicit system: ActorSystem[_], ec: ExecutionContext) {
  private val logger = Logger(getClass)

  def compress(graphSourceFile: GraphSourceFile, maxOutputTokens: Int, maxOutputTokensPerChunk: Int, options: String): Future[FileInfo] = {
    if (maxOutputTokens <= 0 || maxOutputTokensPerChunk <= 0 || maxOutputTokens > maximumTokenLimit) {
      Future.failed(ValidationException("InvalidCompressionLimits", s"Token limits must be positive and maxOutputTokens must not exceed $maximumTokenLimit."))
    } else if (graphSourceFile.optimized.isEmpty) {
      Future.failed(ValidationException("OptimizedPdfRequired", s"Optimized PDFs must be created before compressing ${graphSourceFile.source.name}."))
    } else {
      val effectiveMaxOutputTokensPerChunk = math.min(maxOutputTokensPerChunk, maximumTokenLimit / 2)
      val mergeFanIn = maximumTokenLimit / effectiveMaxOutputTokensPerChunk
      val compressionMaxOutputTokens = graphSourceFile.optimizedFiles match {
        case Seq(_) => maxOutputTokens
        case _ => effectiveMaxOutputTokensPerChunk
      }
      val tempFiles = graphSourceFile.compressionTempFiles
      for {
        leaves <- compressLeaves(graphSourceFile, compressionMaxOutputTokens, options)
        finalTemporary <- mergeRecursively(tempFiles, leaves, mergeFanIn, effectiveMaxOutputTokensPerChunk, maxOutputTokens, options, level = 1)
        published <- finalTemporary.publish(files)
        _ <- tempFiles.delete().recover { case throwable =>
          logger.error(s"Failed to clean temporary compression files for ${graphSourceFile.source.name}", throwable)
        }
      } yield published
    }
  }

  private def compressLeaves(graphSourceFile: GraphSourceFile, maxOutputTokens: Int, options: String): Future[Seq[CompressionTempFile]] = {
    collectAttempts(compressionInputs(graphSourceFile)) { case (input, target) =>
      reuseOrCreate(target) {
        val request = CompressDocumentRequest(s3File = input.path, maxOutputTokens = maxOutputTokens, options = options)
        val data = api.compressDocument(request).map(reply => ByteString(reply.chunk.toByteArray))
        target.write(data)
      }
    }(value => value._1.path)
  }

  private def compressionInputs(graphSourceFile: GraphSourceFile): Seq[(FileInfo, CompressionTempFile)] = {
    val tempFiles = graphSourceFile.compressionTempFiles
    graphSourceFile.optimizedFiles match {
      case Seq(input) => Seq(input.file -> tempFiles.finalFile)
      case inputs => inputs.map { input =>
        input.file -> tempFiles.leaf(input.partIndex.getOrElse {
          throw new IllegalStateException(s"Missing part index for split optimized file ${input.file.name}.")
        })
      }
    }
  }

  private def mergeRecursively(tempFiles: CompressionTempFiles,
                               inputs: Seq[CompressionTempFile],
                               mergeFanIn: Int,
                               intermediateMaxOutputTokens: Int,
                               finalMaxOutputTokens: Int,
                               options: String,
                               level: Int): Future[CompressionTempFile] = {
    if (inputs.size == 1) {
      Future.successful(inputs.head)
    } else if (inputs.size <= mergeFanIn) {
      mergeBatch(inputs, tempFiles.finalFile, finalMaxOutputTokens, options)
    } else {
      val batches = inputs.grouped(mergeFanIn).toSeq.zipWithIndex
      collectAttempts(batches) {
        case (Seq(single), _) => Future.successful(single)
        case (batch, batchIndex) => mergeBatch(batch, tempFiles.merge(level, batchIndex + 1), intermediateMaxOutputTokens, options)
      }(value => s"merge level $level batch ${value._2 + 1}").flatMap { merged =>
        mergeRecursively(tempFiles, merged, mergeFanIn, intermediateMaxOutputTokens, finalMaxOutputTokens, options, level + 1)
      }
    }
  }

  private def mergeBatch(inputs: Seq[CompressionTempFile],
                         target: CompressionTempFile,
                         maxOutputTokens: Int,
                         options: String): Future[CompressionTempFile] = {
    reuseOrCreate(target) {
      val header = mergeHeaderRequest(maxOutputTokens, options)
      val bodies = Source(inputs.zipWithIndex).flatMapConcat { case (input, documentIndex) =>
        input.read.map(bytes => mergeBodyRequest(documentIndex, bytes))
      }
      val requests: Source[MergeTextsAndCompressRequest, NotUsed] = Source.single(header).concat(bodies).mapMaterializedValue(_ => NotUsed)
      val data = api.mergeTextsAndCompress(requests).map(reply => ByteString(reply.chunk.toByteArray))
      target.write(data)
    }
  }

  private def mergeHeaderRequest(maxOutputTokens: Int, options: String): MergeTextsAndCompressRequest = {
    MergeTextsAndCompressRequest(MergeTextsAndCompressRequest.Type.Header(
      MergeTextsAndCompressHeader(maxOutputTokens = maxOutputTokens, options = options)
    ))
  }

  private def mergeBodyRequest(documentIndex: Int, bytes: ByteString): MergeTextsAndCompressRequest = {
    MergeTextsAndCompressRequest(MergeTextsAndCompressRequest.Type.Body(
      MergeTextsAndCompressBody(documentIndex = documentIndex, chunk = ProtobufByteString.copyFrom(bytes.toArray))
    ))
  }

  private def reuseOrCreate(target: CompressionTempFile)(create: => Future[CompressionTempFile]): Future[CompressionTempFile] = {
    if (target.exists) Future.successful(target) else create.flatMap(logMarkdownContent)
  }

  private def logMarkdownContent(file: CompressionTempFile): Future[CompressionTempFile] = {
    if (!logMdContent) {
      Future.successful(file)
    } else {
      file.read.runFold(ByteString.empty)(_ ++ _).map { content =>
        logger.info(s"Compression Markdown ${file.path}:\n${content.utf8String}")
        file
      }.recover { case throwable =>
        logger.error(s"Failed to log compression Markdown ${file.path}", throwable)
        file
      }
    }
  }

  private def collectAttempts[A](values: Seq[A])(operation: A => Future[CompressionTempFile])(label: A => String): Future[Seq[CompressionTempFile]] = {
    Source(values).mapAsync(parallelism) { value =>
      operation(value)
        .map[Either[(String, Throwable), CompressionTempFile]](Right(_))
        .recover { case throwable => Left(label(value) -> throwable) }
    }.runWith(Sink.seq).flatMap { results =>
      val failures = results.collect { case Left(value) => value }
      if (failures.isEmpty) {
        Future.successful(results.collect { case Right(file) => file })
      } else {
        failures.foreach { case (name, throwable) => logger.error(s"Compression failed for $name", throwable) }
        Future.failed(ServiceException("ML", "DocumentCompressionPartialFailure", s"Compression failed for: ${failures.map(_._1).mkString(", ")}", 500))
      }
    }
  }

}

object ML {
  private val logMdContent = Conf[Boolean]("cm.compression.log-md-content").value
  private val maximumTokenLimit = Conf[Int]("cm.compression.maximum-token-limit").value
  private val parallelism = Conf[Int]("cm.compression.parallelism").value

  require(maximumTokenLimit >= 2, "Maximum compression token limit must be at least 2.")
  require(parallelism > 0, "Compression parallelism must be positive.")
}
