package org.rknown.backend.api.utils.doc2pdf

import com.typesafe.config.{Config, ConfigException}

import java.net.URI
import java.util.Locale
import scala.concurrent.duration.{DurationInt, FiniteDuration, NANOSECONDS}
import scala.util.Try

sealed trait Doc2pdfSettings

object Doc2pdfSettings {

  case object Lambda extends Doc2pdfSettings

  sealed trait ContainerAccess
  object ContainerAccess {
    case object Network extends ContainerAccess
    case object Host extends ContainerAccess
  }

  final case class Docker(image: String,
                          engineEndpoint: URI,
                          network: String,
                          installationId: String,
                          port: Int,
                          maxContainers: Int,
                          pool: Pool,
                          resources: Resources,
                          timeouts: Timeouts,
                          s3EmulatorEndpoint: Option[URI],
                          containerAccess: ContainerAccess = ContainerAccess.Network) extends Doc2pdfSettings

  final case class Pool(enabled: Boolean, idleTimeout: FiniteDuration)

  final case class Resources(memoryLimitBytes: Long, cpuLimit: Double)

  final case class Timeouts(engineRequest: FiniteDuration,
                            preparation: FiniteDuration,
                            startup: FiniteDuration,
                            runtime: FiniteDuration,
                            invocation: FiniteDuration,
                            request: FiniteDuration,
                            stopGracePeriod: FiniteDuration,
                            cleanup: FiniteDuration,
                            reconciliationInterval: FiniteDuration,
                            shutdown: FiniteDuration)

  /** Load Docker options only when that strategy is explicitly selected. */
  def load(config: Config): Doc2pdfSettings = {
    val cfg = config.getConfig("cm.doc2pdf")
    val mode = if (cfg.hasPath("execution-mode")) cfg.getString("execution-mode") else "lambda"
    mode match {
      case "lambda" => Lambda
      case "docker" => loadDocker(config, cfg.getConfig("docker"))
      case _ => throw new ConfigException.BadValue("cm.doc2pdf.execution-mode", "Expected 'lambda' or 'docker'.")
    }
  }

  private def loadDocker(config: Config, cfg: Config): Docker = {
    def requiredString(path: String): String = {
      val value = cfg.getString(path).trim
      check(value.nonEmpty, path, "Must not be empty in Docker mode.")
      value
    }

    def duration(path: String): FiniteDuration = {
      val value = FiniteDuration(cfg.getDuration(path).toNanos, NANOSECONDS)
      check(value.length > 0, path, "Must be a positive finite duration.")
      value
    }

    def wholeSeconds(path: String): FiniteDuration = {
      val value = duration(path)
      check(value.toNanos % 1.second.toNanos == 0 && value.toSeconds <= Int.MaxValue,
        path, "Must be a positive whole number of seconds within the 32-bit integer range.")
      value
    }

    val image = requiredString("image")
    val engineEndpoint = parseEndpoint(requiredString("engine-endpoint"), "engine-endpoint", Set("unix", "npipe", "http", "https"))
    val containerAccess = (if (cfg.hasPath("container-access")) cfg.getString("container-access") else "network") match {
      case "network" => ContainerAccess.Network
      case "host" => ContainerAccess.Host
      case _ => throw new ConfigException.BadValue("cm.doc2pdf.docker.container-access", "Expected 'network' or 'host'.")
    }
    check(containerAccess != ContainerAccess.Host || Set("unix", "npipe").contains(engineEndpoint.getScheme) ||
      Set("localhost", "127.0.0.1", "[::1]").contains(engineEndpoint.getHost), "container-access",
      "Host access requires a local Docker Engine endpoint because published ports bind to loopback only.")
    val network = requiredString("network")
    val installationId = requiredString("installation-id")
    check(installationId.matches("[A-Za-z0-9][A-Za-z0-9-]{0,62}"), "installation-id",
      "Must contain 1 to 63 letters, digits or hyphens and start with a letter or digit.")
    val port = cfg.getInt("port")
    check(port > 0 && port <= 65535, "port", "Must be between 1 and 65535.")
    val maxContainers = cfg.getInt("max-containers")
    check(maxContainers > 0 && maxContainers <= Int.MaxValue - 2, "max-containers", "Must be positive and leave room for Engine control connections.")
    val pool = Pool(cfg.getBoolean("pool.enabled"), duration("pool.idle-timeout"))
    val memoryLimitBytes = cfg.getBytes("memory-limit").longValue()
    check(memoryLimitBytes > 0, "memory-limit", "Must be a positive byte size.")
    val cpuLimit = cfg.getDouble("cpu-limit")
    check(java.lang.Double.isFinite(cpuLimit) && cpuLimit >= 0.000000001 && cpuLimit * 1000000000 < Long.MaxValue.toDouble,
      "cpu-limit", "Must be a positive finite CPU limit representable in nanocpus.")

    val timeouts = Timeouts(
      engineRequest = duration("engine-request-timeout"),
      preparation = duration("preparation-timeout"),
      startup = duration("startup-timeout"),
      runtime = wholeSeconds("runtime-timeout"),
      invocation = duration("invocation-timeout"),
      request = duration("request-timeout"),
      stopGracePeriod = wholeSeconds("stop-grace-period"),
      cleanup = duration("cleanup-timeout"),
      reconciliationInterval = duration("reconciliation-interval"),
      shutdown = duration("shutdown-timeout")
    )
    check(timeouts.invocation > timeouts.runtime, "invocation-timeout", "Must exceed runtime-timeout.")
    check(timeouts.request > timeouts.preparation + timeouts.startup + timeouts.invocation + timeouts.cleanup,
      "request-timeout", "Must exceed preparation-timeout + startup-timeout + invocation-timeout + cleanup-timeout.")
    check(timeouts.cleanup > timeouts.stopGracePeriod, "cleanup-timeout", "Must exceed stop-grace-period.")
    check(timeouts.shutdown > timeouts.cleanup, "shutdown-timeout", "Must exceed cleanup-timeout.")

    val phasePath = "pekko.coordinated-shutdown.phases.before-service-unbind.timeout"
    val defaultPhasePath = "pekko.coordinated-shutdown.default-phase-timeout"
    val phaseTimeoutPath = if (config.hasPath(phasePath)) Some(phasePath)
    else Some(defaultPhasePath).filter(config.hasPath)
    phaseTimeoutPath.foreach { path =>
      val phaseTimeout = FiniteDuration(config.getDuration(path).toNanos, NANOSECONDS)
      check(timeouts.shutdown < phaseTimeout, "shutdown-timeout", s"Must be shorter than $path.")
    }

    val emulatorEndpoint = Option(cfg.getString("s3-emulator-endpoint").trim).filter(_.nonEmpty)
      .map(value => parseEndpoint(value, "s3-emulator-endpoint", Set("http", "https")))
    val emulatorEnabled = config.hasPath("cm.s3-emulator.enabled") && config.getBoolean("cm.s3-emulator.enabled")
    check(!emulatorEnabled || emulatorEndpoint.isDefined, "s3-emulator-endpoint",
      "A Docker-reachable endpoint is required when the S3 emulator is enabled.")
    emulatorEndpoint.foreach { endpoint =>
      val host = endpoint.getHost.toLowerCase(Locale.ROOT)
      check(!Set("localhost", "0.0.0.0", "127.0.0.1", "[::1]", "[::]").contains(host), "s3-emulator-endpoint",
        "Must address the S3 emulator through the Docker network, not a loopback or listener bind address.")
    }

    Docker(image, engineEndpoint, network, installationId, port, maxContainers, pool,
      Resources(memoryLimitBytes, cpuLimit), timeouts, emulatorEndpoint, containerAccess)
  }

  private def parseEndpoint(value: String, path: String, schemes: Set[String]): URI = {
    val endpoint = Try(new URI(value)).getOrElse {
      throw new ConfigException.BadValue(s"cm.doc2pdf.docker.$path", "Must be a valid absolute endpoint URI.")
    }
    check(endpoint.isAbsolute && !endpoint.isOpaque && schemes.contains(endpoint.getScheme), path,
      s"Must use one of these schemes: ${schemes.toSeq.sorted.mkString(", ")}.")
    check(endpoint.getUserInfo == null && endpoint.getQuery == null && endpoint.getFragment == null,
      path, "Must not include user information, a query or a fragment.")
    if (endpoint.getScheme == "unix") {
      check(endpoint.getAuthority == null && Option(endpoint.getPath).exists(path => path.startsWith("/") && path.length > 1),
        path, "Must point to an absolute Unix socket path.")
    } else if (endpoint.getScheme == "npipe") {
      val pipe = Option(endpoint.getPath).getOrElse("").stripPrefix("//./pipe/")
      check(endpoint.getAuthority == null && Option(endpoint.getPath).exists(_.startsWith("//./pipe/")) &&
        pipe.nonEmpty && !pipe.contains('/') && !pipe.contains('\\'), path,
        "Must point to a local Windows named pipe, for example npipe:////./pipe/docker_engine.")
    } else {
      check(Option(endpoint.getHost).exists(_.nonEmpty), path, "Must include a valid hostname.")
      check(endpoint.getPort == -1 || endpoint.getPort > 0 && endpoint.getPort <= 65535,
        path, "Must use a port between 1 and 65535 when specified.")
    }
    endpoint
  }

  private def check(condition: Boolean, path: String, message: String): Unit = {
    if (!condition) throw new ConfigException.BadValue(s"cm.doc2pdf.docker.$path", message)
  }
}
