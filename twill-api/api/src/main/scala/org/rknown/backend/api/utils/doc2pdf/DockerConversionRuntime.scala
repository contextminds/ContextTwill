package org.rknown.backend.api.utils.doc2pdf

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source, Tcp}
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.utils.Doc2pdfService.{ConversionRequest, Doc2pdfProtocol}
import org.rknown.backend.api.utils.doc2pdf.DockerContainerClient.{ConversionContainer, PreparedImage}
import org.rknown.backend.api.utils.doc2pdf.DockerConversionRuntime.{ConversionSession, Operations, dockerServiceName}
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.retries.StandardRetryStrategy
import software.amazon.awssdk.http.nio.netty.NettyNioAsyncHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.lambda.LambdaAsyncClient

import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration._
import scala.util.{Failure, Success, Try}

/** Handles I/O; admission, reuse, timers and capacity remain exclusively in the pool actor. */
final class DockerConversionRuntime(storage: Future[Doc2pdfStorageSettings],
                                    settings: Doc2pdfSettings.Docker)
                                   (implicit system: ActorSystem[_], ec: ExecutionContext) extends Operations {
  private implicit val mat: Materializer = Materializer(system)
  private val closed = new AtomicBoolean(false)

  def initialize(): Future[Done] = storage.transformWith {
    case Success(_) => Future.successful(Done)
    case Failure(_) => Future.failed(ServiceException(dockerServiceName, "StorageConfigurationInvalid",
      "Docker conversion requires matching S3 bucket, endpoint, region and fixed credentials; check backend and emulator configuration.", 503))
  }

  def create(engine: DockerContainerClient, image: PreparedImage, name: String, ownerId: String, requestId: String): Future[ConversionContainer] = storage.flatMap { config =>
    engine.create(image, name, ownerId, requestId,
      config.environment + ("AWS_LAMBDA_FUNCTION_TIMEOUT" -> settings.timeouts.runtime.toSeconds.toString))
  }

  def start(engine: DockerContainerClient, container: ConversionContainer): Future[ConversionSession] = for {
    _ <- engine.start(container)
    endpoint <- engine.endpoint(container, settings.port, settings.containerAccess)
    config <- storage
  } yield {
      if (closed.get()) throw ServiceException(dockerServiceName, "ServiceUnavailable", "Conversion runtime is closed.", 503)
      val timeout = Duration.ofNanos(settings.timeouts.invocation.toNanos)
      val client = LambdaAsyncClient.builder()
        .region(Region.of(config.region))
        .endpointOverride(endpoint)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")))
        .overrideConfiguration(ClientOverrideConfiguration.builder()
          .apiCallTimeout(timeout).apiCallAttemptTimeout(timeout)
          .retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build()).build())
        .httpClientBuilder(NettyNioAsyncHttpClient.builder()
          .maxConcurrency(1).readTimeout(timeout).writeTimeout(timeout)
          .connectionTimeout(Duration.ofNanos(settings.timeouts.engineRequest.toNanos)))
        .build()
      val session = ConversionSession(container, client, config.bucketName)
      // Keep the handle in the result even if close fails, so the owner can retry finalization.
      if (closed.get()) Try(session.closeNow())
      session
  }

  def probe(engine: DockerContainerClient, container: ConversionContainer): Future[Boolean] = engine.inspect(container).flatMap {
    case Some(state) if state.running => engine.endpoint(container, settings.port, settings.containerAccess).flatMap { endpoint =>
      val ((finish, connected), _) = Source.maybe[ByteString]
        .viaMat(Tcp()(system.classicSystem).outgoingConnection(
          InetSocketAddress.createUnresolved(endpoint.getHost, endpoint.getPort), halfClose = false,
          connectTimeout = settings.timeouts.engineRequest.min(1.second)))(Keep.both)
        .toMat(Sink.ignore)(Keep.both).run()
      connected.transform {
        case Success(_) => finish.trySuccess(None); Success(true)
        case Failure(_) => finish.trySuccess(None); Success(false)
      }
    }
    case _ => Future.failed(ServiceException(dockerServiceName, "ContainerExited", "The conversion container exited during startup.", 503))
  }

  def invoke(session: ConversionSession, request: ConversionRequest): Future[Seq[String]] =
    Future(session.invoke(request)).flatMap(identity).recoverWith {
      // A lost invocation response is not admission rejection and must not invite a 503 retry.
      case error: ServiceException if error.statusCode == 503 =>
        Future.failed(ServiceException(dockerServiceName, "InvocationUncertain", "The conversion response could not be confirmed.", 502))
    }

  def closeSession(session: ConversionSession): Future[Done] = Future {
    session.closeNow()
    Done
  }

  /** A small cancellation flag prevents a queued SDK construction from starting during teardown. */
  def stop(): Unit = closed.set(true)
}

object DockerConversionRuntime {

  private val dockerServiceName = "Doc2pdfDocker"

  /** Pool-facing I/O boundary; implementations do not own admission or container lifecycle state. */
  trait Operations {
    def initialize(): Future[Done]
    def create(engine: DockerContainerClient, image: PreparedImage, name: String, ownerId: String, requestId: String): Future[ConversionContainer]
    def start(engine: DockerContainerClient, container: ConversionContainer): Future[ConversionSession]
    def probe(engine: DockerContainerClient, container: ConversionContainer): Future[Boolean]
    def invoke(session: ConversionSession, request: ConversionRequest): Future[Seq[String]]
    def closeSession(session: ConversionSession): Future[Done]
    def stop(): Unit
  }

  final case class ConversionSession(container: ConversionContainer, client: LambdaAsyncClient, bucketName: String) extends Doc2pdfProtocol {
    private var closed = false

    /** Serialize only finalization of this one resource; failure leaves it available for a retry. */
    private[doc2pdf] def closeNow(): Unit = synchronized {
      if (!closed) {
        client.close()
        closed = true
      }
    }

    protected def functionName: String = "function"

    protected def qualifier: Option[String] = None

    protected def lambdaClient: LambdaAsyncClient = client

    protected def serviceName: String = dockerServiceName

    override def invoke(request: ConversionRequest)(implicit ec: ExecutionContext): Future[Seq[String]] = super.invoke(request)
  }

}
