package org.rknown.backend.api.utils.doc2pdf

import com.typesafe.config.ConfigException
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.connectors.s3.{S3Ext, S3Settings => ConnectorSettings}
import org.rknown.backend.api.s3.{S3Credentials, S3Settings => EmulatorSettings}
import org.rknown.backend.core.pekko.ExecutionContexts
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials

import java.net.URI
import java.util.Locale
import scala.concurrent.Future
import scala.util.Try

final class Doc2pdfStorageSettings private(val bucketName: String,
                                          val region: String,
                                          val endpoint: Option[URI],
                                          private val credentials: S3Credentials) {

  /** Only these S3 settings are delegated; process and Lambda credentials are never copied. */
  def environment: Map[String, String] = Map(
    "AWS_ACCESS_KEY_ID" -> credentials.accessKeyId,
    "AWS_SECRET_ACCESS_KEY" -> credentials.secretAccessKey,
    "AWS_DEFAULT_REGION" -> region
  ) ++ endpoint.map(value => "AWS_ENDPOINT_URL" -> value.toString)

  override def toString: String = "Doc2pdfStorageSettings(<redacted>)"
}

object Doc2pdfStorageSettings {

  /** Credential providers may perform blocking I/O, so resolve them on the existing Background EC. */
  def load(settings: Doc2pdfSettings.Docker, bucketName: String)
          (implicit system: ActorSystem[_], ecs: ExecutionContexts): Future[Doc2pdfStorageSettings] = Future {
    val config = system.settings.config
    requireSetting(config.getString("cm.files.s3.bucket") == bucketName, "cm.files.s3.bucket",
      "The conversion bucket must match the backend file-storage bucket.")
    resolve(S3Ext.get(system).settings, EmulatorSettings.load(config), bucketName, settings.s3EmulatorEndpoint)
  }(ecs(ExecutionContexts.Background))

  private[doc2pdf] def resolve(connector: ConnectorSettings,
                              emulator: Option[EmulatorSettings],
                              bucketName: String,
                              emulatorEndpoint: Option[URI]): Doc2pdfStorageSettings = {
    requireSetting(bucketName.nonEmpty, "cm.files.s3.bucket", "A file-storage bucket is required.")
    val backendEndpoint = connector.endpointUrl.filter(_.nonEmpty).map(parseEndpoint)
    emulator.foreach { settings =>
      requireSetting(settings.buckets.contains(bucketName), "cm.s3-emulator.buckets",
        "The conversion bucket must be configured in the S3 emulator.")
      requireSetting(emulatorEndpoint.isDefined, "cm.doc2pdf.docker.s3-emulator-endpoint",
        "A Docker-reachable S3 emulator endpoint is required.")
      requireSetting(backendEndpoint.exists(endpoint => sameEndpoint(endpoint, emulatorEndpoint.get) ||
        isLocalEmulator(endpoint, settings)), "pekko.connectors.s3.endpoint-url",
        "Backend file storage must use the same S3 emulator as the conversion container.")
    }

    val region = Try(Option(connector.s3RegionProvider.getRegion).map(_.id()).filter(_.nonEmpty)).getOrElse {
      throw new ConfigException.BadValue("pekko.connectors.s3.aws.region", "Unable to resolve the backend S3 region.")
    }.getOrElse {
      throw new ConfigException.BadValue("pekko.connectors.s3.aws.region", "A backend S3 region is required.")
    }
    emulator.foreach { settings =>
      requireSetting(region == settings.region, "pekko.connectors.s3.aws.region",
        "The backend S3 region must match the emulator region.")
    }

    val resolvedCredentials = Try(Option(connector.credentialsProvider.resolveCredentials())).getOrElse {
      throw new ConfigException.BadValue("pekko.connectors.s3.aws.credentials",
        "Unable to resolve the fixed S3 credentials required by Docker conversion.")
    }.getOrElse {
      throw new ConfigException.BadValue("pekko.connectors.s3.aws.credentials", "Fixed S3 credentials are required.")
    }
    requireSetting(!resolvedCredentials.isInstanceOf[AwsSessionCredentials], "pekko.connectors.s3.aws.credentials",
      "Docker conversion supports fixed S3 credentials only; session credentials are not supported.")
    requireSetting(Option(resolvedCredentials.accessKeyId()).exists(_.nonEmpty) &&
      Option(resolvedCredentials.secretAccessKey()).exists(_.nonEmpty), "pekko.connectors.s3.aws.credentials",
      "Both the S3 access key ID and secret access key are required.")

    val backendCredentials = S3Credentials(resolvedCredentials.accessKeyId(), resolvedCredentials.secretAccessKey())
    emulator match {
      case Some(settings) =>
        requireSetting(backendCredentials == settings.credentials, "pekko.connectors.s3.aws.credentials",
          "Backend file storage must use the emulator credentials.")
        new Doc2pdfStorageSettings(bucketName, settings.region, emulatorEndpoint, settings.credentials)
      case None =>
        new Doc2pdfStorageSettings(bucketName, region, backendEndpoint, backendCredentials)
    }
  }

  private def parseEndpoint(value: String): URI = {
    val endpoint = Try(new URI(value)).getOrElse {
      throw new ConfigException.BadValue("pekko.connectors.s3.endpoint-url", "A valid HTTP or HTTPS S3 endpoint is required.")
    }
    requireSetting(Set("http", "https").contains(endpoint.getScheme) && Option(endpoint.getHost).exists(_.nonEmpty) &&
      endpoint.getUserInfo == null && endpoint.getQuery == null && endpoint.getFragment == null &&
      (endpoint.getPort == -1 || endpoint.getPort > 0 && endpoint.getPort <= 65535),
      "pekko.connectors.s3.endpoint-url", "A valid HTTP or HTTPS S3 endpoint without embedded credentials is required.")
    endpoint
  }

  private def effectivePort(endpoint: URI): Int =
    if (endpoint.getPort != -1) endpoint.getPort else if (endpoint.getScheme == "https") 443 else 80

  private def endpointPath(endpoint: URI): String = Option(endpoint.getPath).filter(_.nonEmpty).getOrElse("/")

  private def sameEndpoint(left: URI, right: URI): Boolean =
    left.getScheme.equalsIgnoreCase(right.getScheme) && left.getHost.equalsIgnoreCase(right.getHost) &&
      effectivePort(left) == effectivePort(right) && endpointPath(left) == endpointPath(right)

  private def isLocalEmulator(endpoint: URI, settings: EmulatorSettings): Boolean = {
    val host = endpoint.getHost.toLowerCase(Locale.ROOT)
    val isLoopback = Set("localhost", "127.0.0.1", "[::1]").contains(host)
    val bindsLocally = Set("localhost", "127.0.0.1", "::1", "0.0.0.0", "::").contains(settings.host.toLowerCase(Locale.ROOT))
    isLoopback && bindsLocally && endpoint.getScheme == "http" && effectivePort(endpoint) == settings.port && endpointPath(endpoint) == "/"
  }

  private def requireSetting(condition: Boolean, path: String, message: String): Unit = {
    if (!condition) throw new ConfigException.BadValue(path, message)
  }
}
