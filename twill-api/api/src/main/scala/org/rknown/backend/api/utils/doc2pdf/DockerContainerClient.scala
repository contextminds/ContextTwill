package org.rknown.backend.api.utils.doc2pdf

import com.github.dockerjava.api.DockerClient
import com.github.dockerjava.api.exception.{NotFoundException, NotModifiedException}
import com.github.dockerjava.api.model.{ExposedPort, HostConfig, Ports, RestartPolicy}
import com.github.dockerjava.core.{DefaultDockerClientConfig, DockerClientImpl}
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient
import com.github.dockerjava.transport.{DockerHttpClient, SSLConfig}
import org.apache.pekko.Done
import org.rknown.backend.api.utils.doc2pdf.DockerContainerClient.{ContainerCleanup, ContainerState, ConversionContainer, PreparedImage}
import org.rknown.backend.api.utils.doc2pdf.Doc2pdfSettings.ContainerAccess
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import spray.json._

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.CollectionConverters._
import scala.util.Try

trait DockerContainerClient {
  def preflight(): Future[PreparedImage]
  def create(image: PreparedImage, name: String, ownerId: String, requestId: String, environment: Map[String, String]): Future[ConversionContainer]
  def start(container: ConversionContainer): Future[Done]
  def inspect(container: ConversionContainer): Future[Option[ContainerState]]
  def endpoint(container: ConversionContainer, port: Int, access: ContainerAccess): Future[URI] = access match {
    case ContainerAccess.Network => Future.successful(URI.create(s"http://${container.name}:$port"))
    case ContainerAccess.Host => Future.failed(ServiceException("Doc2pdfDocker", "ServiceUnavailable", "Published container endpoint is not available.", 503))
  }
  def findOwned(): Future[Vector[ConversionContainer]]
  def cleanup(container: ConversionContainer, requireRemoval: Boolean): Future[ContainerCleanup]
  def close(): Future[Done]
}

object DockerContainerClient {

  final case class ConversionContainer(id: String, name: String)
  final case class ContainerState(container: ConversionContainer, running: Boolean)
  final case class ContainerCleanup(terminated: Boolean, removed: Boolean)
  final case class PreparedImage(imageId: String, networkId: String)

  private def unavailable(message: String): ServiceException =
    ServiceException("Doc2pdfDocker", "ServiceUnavailable", message, 503)

  object Java {
    /** The pool owns this Future and closes a connection returned after shutdown. */
    def connect(settings: Doc2pdfSettings.Docker)(implicit ec: ExecutionContext): Future[DockerContainerClient] = Future {
        val configured = settings.engineEndpoint
        val host = if (Set("unix", "npipe").contains(configured.getScheme)) configured else
          new URI("tcp", null, configured.getHost,
            if (configured.getPort != -1) configured.getPort else if (configured.getScheme == "https") 443 else 80,
            Option(configured.getPath).filter(_.nonEmpty).getOrElse("/"), null, null)
        val timeout = Duration.ofNanos(settings.timeouts.engineRequest.toNanos)
        val builder = new ApacheDockerHttpClient.Builder()
          .dockerHost(host).maxConnections(settings.maxContainers + 2)
          .connectionTimeout(timeout).responseTimeout(timeout)
        if (configured.getScheme == "https") {
          builder.sslConfig(new SSLConfig { override def getSSLContext: SSLContext = SSLContext.getDefault })
        }
        val http = builder.build()
        try {
          // Negotiate through the unversioned endpoint before building the versioned client.
          val response = http.execute(DockerHttpClient.Request.builder().method("GET").path("/version").build())
          val version = try {
            if (response.getStatusCode != 200) throw unavailable("Unable to negotiate the Docker Engine API version.")
            new String(response.getBody.readAllBytes(), UTF_8).parseJson.asJsObject.fields.get("ApiVersion") match {
              case Some(JsString(value)) if value.matches("[0-9]+\\.[0-9]+") => value
              case _ => throw unavailable("Docker Engine did not return a valid API version.")
            }
          } finally response.close()
          val config = DefaultDockerClientConfig.createDefaultConfigBuilder()
            .withDockerHost(host.toString).withDockerTlsVerify(false).withApiVersion(version).build()
          val value = DockerClientImpl.getInstance(config, http)
          new Java(settings, value)
        } catch {
          case scala.util.control.NonFatal(error) =>
            Try(http.close())
            throw error
        }
    }
  }

  /** All synchronous Engine calls run on the caller's existing Background execution context. */
  final class Java private(settings: Doc2pdfSettings.Docker, client: DockerClient)(implicit ec: ExecutionContext) extends DockerContainerClient {
    private val ownership = Map("org.rknown.twill.component" -> "doc2pdf", "org.rknown.twill.installation" -> settings.installationId)
    private val closed = new AtomicBoolean(false)

    private def operation[A](f: DockerClient => A): Future[A] = Future {
      if (closed.get()) throw unavailable("The Docker client is closed.")
      f(client)
    }

    override def preflight(): Future[PreparedImage] = operation { docker =>
      docker.pingCmd().exec()
      val image = docker.inspectImageCmd(settings.image).exec()
      val network = docker.inspectNetworkCmd().withNetworkId(settings.network).exec()
      if (network.getDriver != "bridge" || network.getName == "bridge")
        throw unavailable("Doc2pdf requires a user-defined Docker bridge network.")
      val imageId = Option(image.getId).filter(_.nonEmpty)
      val networkId = Option(network.getId).filter(_.nonEmpty)
      if (imageId.isEmpty || networkId.isEmpty) throw unavailable("Docker image or network identity is missing.")
      PreparedImage(imageId.get, networkId.get)
    }

    override def create(image: PreparedImage, name: String, ownerId: String, requestId: String, environment: Map[String, String]): Future[ConversionContainer] = operation { docker =>
      val host = HostConfig.newHostConfig()
        .withNetworkMode(image.networkId)
        .withMemory(settings.resources.memoryLimitBytes)
        .withMemorySwap(settings.resources.memoryLimitBytes)
        .withNanoCPUs(math.round(settings.resources.cpuLimit * 1000000000))
        .withRestartPolicy(RestartPolicy.noRestart())
        .withPrivileged(false).withAutoRemove(true)
      val publishedPort = Option.when(settings.containerAccess == ContainerAccess.Host)(ExposedPort.tcp(settings.port))
      publishedPort.foreach { port =>
        host.withPortBindings(new Ports(port, Ports.Binding.bindIpAndPort("127.0.0.1", 0)))
      }
      val labels = ownership ++ Map("org.rknown.twill.owner" -> ownerId, "org.rknown.twill.request" -> requestId)
      // Never log this request: its explicit environment contains storage credentials.
      val command = docker.createContainerCmd(image.imageId).withName(name).withHostConfig(host)
        .withLabels(labels.asJava).withEnv(environment.toVector.sortBy(_._1).map { case (key, value) => s"$key=$value" }.asJava)
      publishedPort.foreach(port => command.withExposedPorts(port))
      val result = command.exec()
      ConversionContainer(result.getId, name)
    }

    override def start(container: ConversionContainer): Future[Done] = operation { docker =>
      requireOwnership(docker, container)
      docker.startContainerCmd(container.id).exec()
      Done
    }

    private def requireOwnership(docker: DockerClient, container: ConversionContainer): Unit = {
      val response = docker.inspectContainerCmd(container.id).exec()
      val labels = Option(response.getConfig).flatMap(config => Option(config.getLabels)).map(_.asScala.toMap).getOrElse(Map.empty)
      if (!ownership.forall { case (key, value) => labels.get(key).contains(value) })
        throw unavailable("Refusing to operate on a container owned by another installation.")
    }

    override def inspect(container: ConversionContainer): Future[Option[ContainerState]] = operation { docker =>
      try {
        requireOwnership(docker, container)
        val state = docker.inspectContainerCmd(container.id).exec().getState
        Some(ContainerState(container, state == null || java.lang.Boolean.TRUE == state.getRunning || java.lang.Boolean.TRUE == state.getRestarting))
      } catch { case _: NotFoundException => None }
    }

    override def findOwned(): Future[Vector[ConversionContainer]] = operation { docker =>
      docker.listContainersCmd().withShowAll(true).withLabelFilter(ownership.asJava).exec().asScala.toVector.map { container =>
        val name = Option(container.getNames).flatMap(_.headOption).map(_.stripPrefix("/")).getOrElse(container.getId)
        ConversionContainer(container.getId, name)
      }
    }

    override def endpoint(container: ConversionContainer, port: Int, access: ContainerAccess): Future[URI] = access match {
      case ContainerAccess.Network => super.endpoint(container, port, access)
      case ContainerAccess.Host => operation { docker =>
        requireOwnership(docker, container)
        val response = docker.inspectContainerCmd(container.id).exec()
        val bindings = for {
          network <- Option(response.getNetworkSettings)
          ports <- Option(network.getPorts)
          values <- Option(ports.getBindings)
          bindings <- Option(values.get(ExposedPort.tcp(port)))
        } yield bindings.toVector
        val published = bindings.toVector.flatten.filter(_.getHostIp == "127.0.0.1")
          .flatMap(binding => Try(binding.getHostPortSpec.toInt).toOption).filter(value => value > 0 && value <= 65535)
        if (bindings.toVector.flatten.size != 1 || published.size != 1)
          throw unavailable("The conversion container requires one published loopback port.")
        URI.create(s"http://127.0.0.1:${published.head}")
      }
    }

    override def cleanup(container: ConversionContainer, requireRemoval: Boolean): Future[ContainerCleanup] = {
      val stop = operation { docker =>
        requireOwnership(docker, container)
        try docker.stopContainerCmd(container.id).withTimeout(settings.timeouts.stopGracePeriod.toSeconds.toInt).exec()
        catch { case _: NotModifiedException => () }
        Done
      }.recoverWith {
        case _: NotFoundException => Future.successful(Done)
        case _ => operation { docker =>
          requireOwnership(docker, container)
          docker.killContainerCmd(container.id).exec()
          Done
        }.recover { case _: NotFoundException => Done }
      }
      stop.transformWith { _ =>
        inspect(container).flatMap {
          case None => Future.successful(ContainerCleanup(terminated = true, removed = true))
          case Some(state) if state.running => Future.successful(ContainerCleanup(terminated = false, removed = false))
          case Some(_) => operation { docker =>
            requireOwnership(docker, container)
            docker.removeContainerCmd(container.id).withRemoveVolumes(true).exec()
            ContainerCleanup(terminated = true, removed = true)
          }.recover {
            case _: NotFoundException => ContainerCleanup(terminated = true, removed = true)
            case _ => ContainerCleanup(terminated = !requireRemoval, removed = false)
          }
        }
      }
    }

    override def close(): Future[Done] = Future {
      if (closed.compareAndSet(false, true)) client.close()
      Done
    }
  }

}
