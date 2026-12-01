package org.rknown.backend.api.utils

import com.typesafe.scalalogging.Logger
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source}
import org.apache.pekko.stream.{Materializer, QueueOfferResult}
import org.rknown.backend.api.utils.Doc2pdfService.{ConversionRequest, ConversionStrategy}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}
import software.amazon.awssdk.core.SdkBytes
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.lambda.LambdaAsyncClient
import software.amazon.awssdk.services.lambda.model.{InvocationType, InvokeRequest, InvokeResponse, LambdaException}
import spray.json.DefaultJsonProtocol._
import spray.json._

import java.net.URI
import java.util.concurrent.CompletionException
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.jdk.FutureConverters.CompletionStageOps
import scala.util.{Failure, Success, Try}

class Doc2pdfService(strategy: ConversionStrategy) {
  def ready: Future[Done] = strategy.ready

  def requestTimeout: FiniteDuration = strategy.requestTimeout

  def this(bucketName: String)(implicit system: ActorSystem[_], ec: ExecutionContext) =
    this(new ConversionStrategy.Lambda(bucketName))

  /** Defer artifact preparation until the selected strategy has admitted the conversion. */
  def withConversionPermit(entryName: String, maxDocSize: Long, maxPages: Int, overlappingPages: Option[Int])
                          (prepare: () => Future[Unit]): Future[Seq[String]] =
    strategy.withPreparation(ConversionRequest(entryName, maxDocSize, maxPages, overlappingPages), prepare)
}

object Doc2pdfService {

  final case class ConversionRequest(entryName: String, maxDocSize: Long, maxPages: Int, overlappingPages: Option[Int])

  private case class ConvertJob(request: ConversionRequest, promise: Promise[Seq[String]])

  private sealed trait LambdaResponse

  private case class ResponseFiles(files: Seq[String]) extends LambdaResponse

  private case class ResponseError(errorMessage: String, errorType: String, requestId: String, stackTrace: Seq[String]) extends LambdaResponse

  private implicit val responseFilesFormat: RootJsonFormat[ResponseFiles] = jsonFormat1(ResponseFiles)

  private implicit val responseErrorFormat: RootJsonFormat[ResponseError] = jsonFormat4(ResponseError)

  trait Doc2pdfProtocol {
    protected def functionName: String
    protected def qualifier: Option[String]
    protected def bucketName: String
    protected def lambdaClient: LambdaAsyncClient
    protected def serviceName: String

    private def payload(request: ConversionRequest): SdkBytes = {
      val fields = Map(
        "bucketName" -> JsString(bucketName),
        "entryName" -> JsString(request.entryName),
        "maxDocSize" -> JsNumber(request.maxDocSize),
        "maxPages" -> JsNumber(request.maxPages)
      ) ++ request.overlappingPages.map(value => "overlappingPages" -> JsNumber(value))
      SdkBytes.fromUtf8String(JsObject(fields).compactPrint)
    }

    private def parseResponse(response: InvokeResponse): Future[Seq[String]] = {
      Option(response.functionError()).filter(_.nonEmpty) match {
        case Some(functionError) =>
          Future.failed(ServiceException(
            serviceName,
            functionError,
            Option(response.payload()).map(_.asUtf8String()).filter(_.nonEmpty).getOrElse("Lambda function failed."),
            500
          ))
        case None =>
          Try(response.payload().asUtf8String().parseJson) match {
            case Success(json) =>
              val result: Try[LambdaResponse] = Try(json.convertTo[ResponseFiles]).orElse(Try(json.convertTo[ResponseError]))
              result match {
                case Failure(th) => Future.failed(ServiceException(serviceName, "InvalidResponse", s"${th.getMessage}\nResponse:\n${json.prettyPrint}", 500))
                case Success(value) => value match {
                  case ResponseFiles(files) => Future.successful(files)
                  case ResponseError(errorMessage, errorType, _, stackTrace) =>
                    Logger(getClass).error(s"[$serviceName] [$errorType] [$errorMessage]\nStack trace:\n${stackTrace.mkString("\n")}")
                    Future.failed(ServiceException(serviceName, errorType, errorMessage, 500))
                }
              }
            case Failure(th) => Future.failed(ServiceException(serviceName, "InvalidResponse", th.getMessage, 500))
          }
      }
    }

    protected def invoke(request: ConversionRequest)(implicit ec: ExecutionContext): Future[Seq[String]] = {
      val requestBuilder = InvokeRequest
        .builder()
        .functionName(functionName)
        .invocationType(InvocationType.REQUEST_RESPONSE)
        .payload(payload(request))

      qualifier.foreach(requestBuilder.qualifier)

      // Capture SDK failures thrown before a CompletableFuture is returned.
      Future.fromTry(Try(lambdaClient.invoke(requestBuilder.build()).asScala)).flatten
        .recoverWith {
          case th: CompletionException if th.getCause != null => Future.failed(th.getCause)
        }
        .flatMap(parseResponse)
        .recoverWith {
          case th: LambdaException =>
            val details = Option(th.awsErrorDetails())
            val errorCode = details.flatMap(d => Option(d.errorCode())).filter(_.nonEmpty).getOrElse(th.getClass.getSimpleName)
            val errorMessage = details.flatMap(d => Option(d.errorMessage())).filter(_.nonEmpty)
              .orElse(Option(th.getMessage)).getOrElse("Lambda invocation failed.")
            val statusCode = if (th.statusCode() == 409) 503 else Option(th.statusCode()).filter(_ > 0).getOrElse(500)
            Future.failed(ServiceException(serviceName, errorCode, errorMessage, statusCode))
          case th: SdkClientException =>
            Future.failed(ServiceException(serviceName, th.getClass.getSimpleName, th.getMessage, 503))
        }
    }
  }

  sealed trait ConversionStrategy {
    def ready: Future[Done] = Future.successful(Done)

    def requestTimeout: FiniteDuration = 2.minutes

    def withPreparation(request: ConversionRequest, prepare: () => Future[Unit]): Future[Seq[String]]
  }

  object ConversionStrategy {
    final class Docker(submitPrepared: (ConversionRequest, () => Future[Unit]) => Future[Seq[String]],
                                         override val ready: Future[Done],
                                         override val requestTimeout: FiniteDuration) extends ConversionStrategy {

      override def withPreparation(request: ConversionRequest, prepare: () => Future[Unit]): Future[Seq[String]] =
        Try(submitPrepared(request, prepare)).fold(Future.failed, identity)
    }

    final class Lambda(protected val bucketName: String)(implicit system: ActorSystem[_], ec: ExecutionContext) extends ConversionStrategy with Doc2pdfProtocol {
      private implicit val mat: Materializer = Materializer(system)

      protected val serviceName = "Doc2pdfLambda"
      protected val functionName: String = Conf[String]("cm.doc2pdf.lambda.function-name").value
      protected val qualifier: Option[String] = Conf[String]("cm.doc2pdf.lambda.qualifier").toOption.filter(_.nonEmpty)
      private val parallelism: Int = Conf[Int]("cm.doc2pdf.lambda.parallelism").value
      private val endpoint: Option[String] = Conf[String]("cm.doc2pdf.lambda.endpoint").toOption.filter(_.nonEmpty)

      protected val lambdaClient: LambdaAsyncClient = {
        val builder = LambdaAsyncClient.builder()
        Conf[String]("cm.doc2pdf.lambda.region").toOption.filter(_.nonEmpty).foreach(region => builder.region(Region.of(region)))
        endpoint.foreach { endpoint =>
          builder
            .endpointOverride(URI.create(endpoint))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")))
        }
        builder.build()
      }

      private val (queue, streamCompleted) = Source
        .queue[ConvertJob](1)
        .mapAsync(parallelism)(processJob)
        .toMat(Sink.ignore)(Keep.both)
        .run()

      CoordinatedShutdown(system).addTask(CoordinatedShutdown.PhaseBeforeServiceUnbind, "doc2pdf lambda client close") { () =>
        queue.complete()
        streamCompleted.logFailed().transform { _ =>
          lambdaClient.close()
          Success(Done)
        }
      }

      private def enqueueConversion(request: ConversionRequest): Future[Seq[String]] = {
        val promise = Promise[Seq[String]]()
        queue.offer(ConvertJob(request, promise)) match {
          case QueueOfferResult.Enqueued => promise.future
          case QueueOfferResult.Dropped =>
            Future.failed(ServiceException(serviceName, "ServiceBusy", "Doc2pdf conversion queue is full.", 503))
          case QueueOfferResult.QueueClosed =>
            Future.failed(ServiceException(serviceName, "ServiceUnavailable", "Doc2pdf conversion queue is closed.", 503))
          case QueueOfferResult.Failure(th) =>
            Future.failed(ServiceException(serviceName, "QueueFailure", th.getMessage, 503))
        }
      }

      override def withPreparation(request: ConversionRequest, prepare: () => Future[Unit]): Future[Seq[String]] =
        Try(prepare()).fold(Future.failed, identity).flatMap(_ => enqueueConversion(request))

      private def processJob(job: ConvertJob): Future[Done] = {
        invoke(job.request).transform { result =>
          job.promise.complete(result)
          Success(Done)
        }
      }
    }
  }

}
