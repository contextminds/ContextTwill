package org.rknown.backend.api.s3

import com.typesafe.config.Config

import java.nio.file.{Path, Paths}
import scala.concurrent.duration.{FiniteDuration, NANOSECONDS}
import scala.jdk.CollectionConverters._

final case class S3Bucket(name: String, publicRead: Boolean)

final case class S3Credentials(accessKeyId: String, secretAccessKey: String) {
  override def toString: String = "S3Credentials(<redacted>)"
}

final case class S3Settings(
  host: String,
  port: Int,
  root: Path,
  region: String,
  credentials: S3Credentials,
  buckets: Map[String, S3Bucket],
  requestTimeout: FiniteDuration,
  maxObjectSize: Long,
  maxPartSize: Long,
  maxControlBodySize: Long,
  maxActiveUploads: Int,
  maxConcurrentTransfers: Int,
  uploadIdleTimeout: FiniteDuration,
  maxClockSkew: FiniteDuration,
  cleanupInterval: FiniteDuration
)

object S3Settings {
  def load(config: Config): Option[S3Settings] = {
    val cfg = config.getConfig("cm.s3-emulator")
    if (!cfg.getBoolean("enabled")) None
    else {
      def duration(path: String): FiniteDuration = {
        val value = FiniteDuration(cfg.getDuration(path).toNanos, NANOSECONDS)
        require(value.length > 0, s"S3 emulator setting $path must be positive")
        value
      }
      def positive(path: String): Int = {
        val value = cfg.getInt(path)
        require(value > 0, s"S3 emulator setting $path must be positive")
        value
      }
      def size(path: String): Long = {
        val value = cfg.getBytes(path)
        require(value > 0, s"S3 emulator setting $path must be positive")
        value
      }
      val host = cfg.getString("http.host")
      val port = cfg.getInt("http.port")
      require(host.nonEmpty && port > 0 && port <= 65535, "Invalid S3 emulator listener")
      // Different interfaces can overlap (for example localhost and 0.0.0.0).
      require(port != config.getInt("cm.http.server.port"), "S3 emulator and REST must use different ports")
      val region = cfg.getString("region")
      require(region.matches("[a-z0-9-]+"), "Invalid S3 emulator region")
      val credentials = S3Credentials(cfg.getString("credentials.access-key-id"), cfg.getString("credentials.secret-access-key"))
      require(credentials.accessKeyId.matches("[A-Za-z0-9_-]+") && credentials.secretAccessKey.nonEmpty,
        "An enabled S3 emulator requires an access key ID and secret access key")
      val buckets = cfg.getConfigList("buckets").asScala.map(c => S3Bucket(c.getString("name"), c.getBoolean("public-read"))).toVector
      require(buckets.nonEmpty && buckets.map(_.name).distinct.size == buckets.size, "S3 buckets must be nonempty and unique")
      require(buckets.forall(b => b.name.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]") && !b.name.contains("..")), "Invalid S3 bucket name")
      val directory = cfg.getString("root-directory")
      require(directory.nonEmpty, "S3 emulator root directory must be nonempty")
      Some(S3Settings(host, port, Paths.get(directory).toAbsolutePath.normalize(), region, credentials,
        buckets.map(b => b.name -> b).toMap, duration("http.request-timeout"),
        size("limits.max-object-size"), size("limits.max-part-size"), size("limits.max-control-body-size"),
        positive("limits.max-active-uploads"), positive("limits.max-concurrent-transfers"),
        duration("limits.upload-idle-timeout"), duration("authentication.max-clock-skew"), duration("cleanup-interval")))
    }
  }
}
