package org.rknown.backend.api.models

import org.apache.commons.io.FileUtils
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.stream.scaladsl.{FileIO, Sink, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.utils.Files
import org.rknown.backend.api.utils.Files.Paths
import org.rknown.backend.core.Conf
import org.rknown.backend.core.models.{Graph, Id}
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.BasicExtractors.AnyToInt
import org.rknown.backend.core.util.SafeFileOps
import org.rknown.backend.core.util.FutureOps.waitForAll
import org.rknown.backend.files.models.FileInfo

import java.io.File
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.StandardOpenOption.{CREATE, TRUNCATE_EXISTING, WRITE}
import java.nio.file.{AtomicMoveNotSupportedException, Files => JFiles}
import scala.concurrent.{ExecutionContext, Future, blocking}
import scala.util.{Success, Try}
import scala.util.matching.Regex

class GraphSourceFile(graphId: Id.Name,
                      val sourceStem: String,
                      val source: FileInfo,
                      val optimizedFiles: Seq[GraphSourceFile.OptimizedFile],
                      val compressed: Option[FileInfo]) {

  import GraphSourceFile._

  val optimized: Seq[FileInfo] = optimizedFiles.map(_.file)

  lazy val compressionTempFiles: CompressionTempFiles = CompressionTempFiles.forSource(graphId, sourceStem, source)

  def deleteOptimized()(implicit system: ActorSystem[_], ec: ExecutionContext, files: Files): Future[Seq[FileInfo]] = {
    // Settle every started deletion before completing the source mutation, including failures.
    Source(optimized).mapAsync(optimizedDeletionParallelism) { file =>
      Future.fromTry(Try(files.deleteFile(file.path))).flatten.transform(result => Success(result))
    }.runWith(Sink.seq).map(_.flatMap(_.get))
  }

  def deleteCompressed()(implicit ec: ExecutionContext, files: Files): Future[Option[FileInfo]] = {
    val deletedCompressed = compressed.fold(Future.successful(Option.empty[FileInfo]))(file => files.deleteFile(file.path))
    val deletedTemp = Future.fromTry(Try(compressionTempFiles.delete())).flatten
    waitForAll(deletedCompressed, deletedTemp).flatMap(_ => deletedCompressed)
  }

  def deleteDerived()(implicit system: ActorSystem[_], ec: ExecutionContext, files: Files): Future[Seq[FileInfo]] = {
    val deletedCompressed = Future.fromTry(Try(deleteCompressed())).flatten
    val deletedOptimized = Future.fromTry(Try(deleteOptimized())).flatten
    waitForAll(deletedCompressed, deletedOptimized).flatMap(_ => deletedOptimized)
  }

  def delete()(implicit system: ActorSystem[_], ec: ExecutionContext, files: Files): Future[Option[FileInfo]] = {
    deleteDerived().flatMap(_ => files.deleteFile(source.path))
  }

}

object GraphSourceFile {

  private lazy val compressedTempFolder = SafeFileOps.getDirOrCreate(Conf[File]("cm.compression.temp-folder").value)
  private val markdownContentType = ContentType.parse("text/markdown; charset=UTF-8").toOption.get
  private val optimizedDeletionParallelism = 3

  val PublicPattern: Regex = "^(?:[a-zA-Z\\d]+[.](?!(?i:optimized|compressed)$)[a-zA-Z\\d]+|[a-zA-Z\\d]+[.]optimized(?:[.][1-9]\\d*)?[.]pdf|[a-zA-Z\\d]+[.]compressed[.]md)$".r

  private val SourcePattern = "^([a-zA-Z\\d]+)[.](?!(?i:optimized|compressed)$)([a-zA-Z\\d]+)$".r
  private val OptimizedPattern = "^([a-zA-Z\\d]+)[.]optimized(?:[.]([1-9]\\d*))?[.]pdf$".r
  private val CompressedPattern = "^([a-zA-Z\\d]+)[.]compressed[.]md$".r

  final case class OptimizedFile(file: FileInfo, partIndex: Option[Int]) {
    require(partIndex.forall(_ > 0), "Optimized part index must be positive.")
  }

  class CompressionTempFiles(directory: File, publishedPath: String) {
    val finalFile: CompressionTempFile = create("final.md")

    def leaf(index: Int): CompressionTempFile = {
      require(index > 0, "Leaf index must be positive.")
      create(s"leaf.$index.md")
    }

    def merge(level: Int, batch: Int): CompressionTempFile = {
      require(level > 0, "Merge level must be positive.")
      require(batch > 0, "Merge batch must be positive.")
      create(s"merge.$level.$batch.md")
    }

    def delete()(implicit ec: ExecutionContext): Future[Unit] = Future(blocking(FileUtils.deleteDirectory(directory)))

    private def create(name: String): CompressionTempFile = new CompressionTempFile(new File(directory, name), publishedPath)
  }

  object CompressionTempFiles {
    private[models] def forSource(graphId: Id.Name, sourceStem: String, source: FileInfo): CompressionTempFiles = {
      new CompressionTempFiles(
        directory = new File(new File(compressedTempFolder, graphId.name), sourceStem),
        publishedPath = s"${source.path.stripSuffix(source.name)}$sourceStem.compressed.md"
      )
    }
  }

  final class CompressionTempFile private[models](file: File, publishedPath: String) {
    private val incompleteFile = new File(file.getParentFile, s"${file.getName}.incomplete")

    val path: String = file.getPath

    def exists: Boolean = file.isFile

    def write(data: Source[ByteString, _])(implicit system: ActorSystem[_], ec: ExecutionContext): Future[CompressionTempFile] = {
      Future(blocking {
        SafeFileOps.getDirOrCreate(file.getParentFile)
        JFiles.deleteIfExists(incompleteFile.toPath)
      }).flatMap { _ =>
        data.runWith(FileIO.toPath(incompleteFile.toPath, Set(CREATE, TRUNCATE_EXISTING, WRITE))).flatMap { result =>
          Future.fromTry(result.status).flatMap(_ => moveIncompleteFile())
        }
      }.recoverWith { case throwable =>
        deleteIncompleteFile().transformWith(_ => Future.failed(throwable))
      }
    }

    def read: Source[ByteString, _] = FileIO.fromPath(file.toPath)

    def publish(files: Files): Future[FileInfo] = {
      files.upload(publishedPath, markdownContentType, file.length(), None, read)
    }

    private def moveIncompleteFile()(implicit ec: ExecutionContext): Future[CompressionTempFile] = Future(blocking {
      try {
        JFiles.move(incompleteFile.toPath, file.toPath, ATOMIC_MOVE, REPLACE_EXISTING)
      } catch {
        case _: AtomicMoveNotSupportedException => JFiles.move(incompleteFile.toPath, file.toPath, REPLACE_EXISTING)
      }
      this
    })

    private def deleteIncompleteFile()(implicit ec: ExecutionContext): Future[Unit] = Future(blocking {
      JFiles.deleteIfExists(incompleteFile.toPath)
    })
  }

  implicit class PimpedFileInfo(val fileInfo: FileInfo) extends AnyVal {
    def withHiddenPath: FileInfo = fileInfo.copy(path = fileInfo.name)
  }

  implicit class PimpedOptionalSourceFile(val sourceFile: Future[Option[GraphSourceFile]]) extends AnyVal {
    def requiredSourceFile: Future[GraphSourceFile] = sourceFile.flatMap {
      case Some(sourceFile) => Future.successful(sourceFile)
      case None => Future.failed(ValidationException("MissingSourceFile", "Source file is missing."))
    }(ExecutionContext.parasitic)
  }

  def fromGraph(graph: Graph)(implicit ec: ExecutionContext, files: Files): Future[Seq[GraphSourceFile]] = {
    Paths.graphFilesFolderPath(graph).zip(graph.futureId1).flatMap { case (folder, graphId) =>
      files.getFiles(folder).map { files =>
        case class TempGraphSourceFile(source: Option[FileInfo],
                                       compressed: Option[FileInfo],
                                       oneOptimized: Option[OptimizedFile],
                                       optimized: List[OptimizedFile])
        val hmap = collection.mutable.HashMap.empty[String, TempGraphSourceFile]
        val empty = Some(TempGraphSourceFile(None, None, None, Nil))
        files.foreach { file =>
          file.name match {
            case SourcePattern(stem, _) =>
              hmap.updateWith(stem)(_.orElse(empty).map(_.copy(source = Some(file))))
            case OptimizedPattern(stem, null) =>
              hmap.updateWith(stem)(_.orElse(empty).map(_.copy(oneOptimized = Some(OptimizedFile(file, None)))))
            case OptimizedPattern(stem, AnyToInt(index)) =>
              hmap.updateWith(stem)(_.orElse(empty).map(x => x.copy(optimized = OptimizedFile(file, Some(index)) :: x.optimized)))
            case CompressedPattern(stem) =>
              hmap.updateWith(stem)(_.orElse(empty).map(x => x.copy(compressed = Some(file))))
            case _ =>
          }
        }
        hmap.iterator.collect { case (stem, x) if x.source.isDefined =>
          new GraphSourceFile(graphId, stem, x.source.get, x.oneOptimized.fold(x.optimized.sortBy(_.partIndex))(List(_)), x.compressed)
        }.toSeq
      }
    }
  }

  def fromSourceFileName(fileName: String, graph: Graph)(implicit ec: ExecutionContext, files: Files): Future[Option[GraphSourceFile]] = {
    fileName match {
      case SourcePattern(_*) => fromGraph(graph).map(_.find(_.source.name == fileName))
      case _ => Future.failed(ValidationException("InvalidSourceFileName", s"File name does not have a valid source pattern."))
    }
  }

  def accessibleFilePath(fileName: String, graph: Graph)(implicit ec: ExecutionContext): Future[String] = {
    fileName match {
      case SourcePattern(_*) | OptimizedPattern(_*) | CompressedPattern(_*) =>
        Paths.graphFilesFolderPath(graph).map(folder => s"$folder/$fileName")
      case _ => Future.failed(ValidationException("InvalidGraphFileName", s"File name does not have a valid pattern."))
    }
  }

  def accessibleSourceFilePath(fileName: String, graph: Graph)(implicit ec: ExecutionContext): Future[String] = {
    fileName match {
      case SourcePattern(_*) =>
        Paths.graphFilesFolderPath(graph).map(folder => s"$folder/$fileName")
      case _ => Future.failed(ValidationException("InvalidSourceFileName", s"Source file name does not have a valid pattern."))
    }
  }

}
