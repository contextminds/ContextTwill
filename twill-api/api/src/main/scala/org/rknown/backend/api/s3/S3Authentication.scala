package org.rknown.backend.api.s3

import org.apache.pekko.http.scaladsl.model.{HttpMethods, HttpRequest}

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.{Clock, Instant, LocalDateTime, ZoneOffset}
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import scala.util.Try

final class S3Authentication(settings: S3Settings, clock: Clock = Clock.systemUTC()) {
  import S3Protocol._
  private val formatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
  private val accessDenied = S3Error(403, "AccessDenied", "Valid S3 credentials are required")
  private val signatureMismatch = S3Error(403, "SignatureDoesNotMatch", "The request signature does not match")

  def header(request: HttpRequest, name: String): Option[String] =
    request.headers.find(_.is(name.toLowerCase(java.util.Locale.ROOT))).map(_.value())

  private def hmac(key: Array[Byte], data: String): Array[Byte] = {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(new SecretKeySpec(key, "HmacSHA256"))
    mac.doFinal(data.getBytes(UTF_8))
  }
  private def signingKey(date: String): Array[Byte] =
    hmac(hmac(hmac(hmac(("AWS4" + settings.credentials.secretAccessKey).getBytes(UTF_8), date), settings.region), "s3"), "aws4_request")

  def rejectUnsupported(request: HttpRequest): Unit = {
    val query = request.uri.query().toVector
    val checksumMode = header(request, "x-amz-checksum-mode")
    if (request.headers.count(_.is("x-amz-checksum-mode")) > 1) throw invalid("Duplicate checksum mode")
    if (checksumMode.isDefined) {
      if (request.method != HttpMethods.GET && request.method != HttpMethods.HEAD) throw notImplemented
      if (!checksumMode.contains("ENABLED")) throw invalid("Invalid checksum mode")
    }
    val unsupportedHeader = request.headers.exists(h => (h.lowercaseName().startsWith("x-amz-checksum-") && !h.is("x-amz-checksum-mode")) ||
      Set("x-amz-sdk-checksum-algorithm", "x-amz-trailer", "x-amz-security-token", "x-amz-decoded-content-length")(h.lowercaseName()))
    val encoding = header(request, "content-encoding").getOrElse("").toLowerCase(java.util.Locale.ROOT)
    if (unsupportedHeader || query.exists(p => p._1.toLowerCase(java.util.Locale.ROOT).startsWith("x-amz-") || Set("AWSAccessKeyId", "Signature", "Expires")(p._1)) ||
      encoding.split(',').exists(_.trim == "aws-chunked") || header(request, "x-amz-content-sha256").exists(_.startsWith("STREAMING-")))
      throw notImplemented
  }

  def authenticate(request: HttpRequest, anonymousAllowed: Boolean): S3ExpectedPayload = {
    rejectUnsupported(request)
    val authorization = header(request, "authorization")
    if (Set("authorization", "host", "x-amz-date", "x-amz-content-sha256", "content-md5").exists(name => request.headers.count(_.is(name)) > 1))
      throw accessDenied
    if (authorization.isEmpty) {
      if (!anonymousAllowed) throw accessDenied
      return S3ExpectedPayload(None, None)
    }
    val auth = authorization.get
    if (!auth.startsWith("AWS4-HMAC-SHA256 ")) throw notImplemented
    val entries = auth.substring("AWS4-HMAC-SHA256 ".length).split(',').map(_.trim.split("=", 2))
    if (entries.exists(_.length != 2) || entries.map(_(0)).distinct.length != entries.length) throw accessDenied
    val fields = entries.map(a => a(0) -> a(1)).toMap
    if (fields.keySet != Set("Credential", "SignedHeaders", "Signature")) throw accessDenied
    val scope = fields("Credential").split("/", -1)
    if (scope.length != 5 || scope(0) != settings.credentials.accessKeyId || scope(2) != settings.region || scope(3) != "s3" || scope(4) != "aws4_request")
      throw accessDenied
    val signed = fields("SignedHeaders").split(";", -1).toVector
    if (signed.isEmpty || signed != signed.distinct.sorted || signed.exists(!_.matches("[a-z0-9-]+")) ||
      !signed.contains("host") || !signed.contains("x-amz-date")) throw accessDenied
    val date = header(request, "x-amz-date").getOrElse(throw accessDenied)
    val instant = Try(LocalDateTime.parse(date, formatter).toInstant(ZoneOffset.UTC)).getOrElse(throw accessDenied)
    if (date.take(8) != scope(1)) throw accessDenied
    if (java.time.Duration.between(instant, Instant.now(clock)).abs().toMillis > settings.maxClockSkew.toMillis)
      throw S3Error(403, "RequestTimeTooSkewed", "The request timestamp is outside the allowed clock skew")
    val payload = header(request, "x-amz-content-sha256").getOrElse(throw accessDenied)
    if (payload != "UNSIGNED-PAYLOAD" && !payload.matches("[a-f0-9]{64}")) throw invalid("Invalid payload hash")
    val amzHeaders = request.headers.map(_.lowercaseName()).filter(_.startsWith("x-amz-"))
    if (amzHeaders.exists(name => name != "x-amz-content-sha256" && !signed.contains(name))) throw accessDenied
    val canonicalHeaders = signed.map { name =>
      val values = request.headers.filter(_.is(name)).map(_.value())
      val actual = if (values.nonEmpty) values
      else name match {
        case "content-type" => Vector(request.entity.contentType.toString())
        case "content-length" => request.entity.contentLengthOption.map(_.toString).toVector
        case _ => Vector.empty
      }
      if (actual.isEmpty) throw accessDenied
      name + ":" + actual.map(_.trim.replaceAll("\\s+", " ")).mkString(",") + "\n"
    }.mkString
    // Percent-encode decoded UTF-8 bytes once; preserve the S3 key's slashes.
    val path = if (request.uri.path.isEmpty) "/" else request.uri.path.toString().split("/", -1)
      .map(s => encode(URLDecoder.decode(s.replace("+", "%2B"), UTF_8.name()))).mkString("/")
    val query = request.uri.query().toVector.map { case (name, value) => encode(name) -> encode(value) }
      .sortBy(identity).map { case (name, value) => s"$name=$value" }.mkString("&")
    val canonical = Vector(request.method.value, path, query, canonicalHeaders, fields("SignedHeaders"), payload).mkString("\n")
    val stringToSign = Vector("AWS4-HMAC-SHA256", date, scope.drop(1).mkString("/"), hash(canonical)).mkString("\n")
    val received = fields("Signature")
    if (!received.matches("[a-f0-9]{64}") || !MessageDigest.isEqual(hmac(signingKey(scope(1)), stringToSign), unhex(received))) throw signatureMismatch
    S3ExpectedPayload(Option.when(payload != "UNSIGNED-PAYLOAD")(payload), header(request, "content-md5"))
  }

  def verifyBytes(expected: S3ExpectedPayload, bytes: Array[Byte]): Unit = {
    val sha = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    val md5 = java.util.Base64.getEncoder.encodeToString(MessageDigest.getInstance("MD5").digest(bytes))
    if (expected.sha256.exists(_ != sha) || expected.md5.exists(_ != md5)) throw S3Error(400, "BadDigest", "The payload checksum does not match")
  }
}
