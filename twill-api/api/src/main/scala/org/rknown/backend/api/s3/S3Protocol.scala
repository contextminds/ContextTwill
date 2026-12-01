package org.rknown.backend.api.s3

import org.apache.pekko.http.scaladsl.model.{ContentType, ContentTypes, HttpEntity, HttpResponse, StatusCodes}
import org.apache.pekko.http.scaladsl.model.headers.RawHeader
import org.apache.pekko.util.ByteString

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.{Base64, UUID}
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.{Element, Node}
import scala.util.Try

final case class S3Error(status: Int, code: String, description: String)
  extends RuntimeException(description)

final case class S3Object(bucket: String, key: String, generation: String, size: Long,
                          contentType: String, etag: String, lastModified: Instant,
                          checksumCRC32: Option[String] = None)
final case class S3Part(number: Int, path: Path, size: Long, etag: String)
final case class S3Staged(path: Path, size: Long, md5: String, sha256: String, checksumCRC32: Option[String] = None)
final case class S3ExpectedPayload(sha256: Option[String], md5: Option[String])
final case class S3ListRequest(prefix: String = "", maxKeys: Int = 1000, token: Option[String] = None,
                               startAfter: Option[String] = None, delimiter: Option[String] = None, encoded: Boolean = false)
final case class S3ListEntry(key: String, metadata: Option[S3Object])
final case class S3ListPage(entries: Vector[S3ListEntry], nextToken: Option[String])

object S3Protocol {
  val namespace = "http://s3.amazonaws.com/doc/2006-03-01/"
  val xmlContentType: ContentType = ContentType.parse("application/xml; charset=UTF-8").toOption.get
  val emptyHash: String = hex(MessageDigest.getInstance("SHA-256").digest(Array.emptyByteArray))
  val noSuchUpload: S3Error = S3Error(404, "NoSuchUpload", "The specified upload does not exist")
  val operationAborted: S3Error = S3Error(409, "OperationAborted", "A conflicting upload operation is in progress")
  val notImplemented: S3Error = S3Error(501, "NotImplemented", "This S3 operation or payload mode is not supported")
  def invalid(message: String): S3Error = S3Error(400, "InvalidArgument", message)
  def id(): String = UUID.randomUUID().toString
  def quote(etag: String): String = "\"" + etag.stripPrefix("\"").stripSuffix("\"") + "\""
  def hex(bytes: Array[Byte]): String = bytes.iterator.map(b => f"${b & 0xff}%02x").mkString
  def unhex(value: String): Array[Byte] = value.grouped(2).map(Integer.parseInt(_, 16).toByte).toArray
  def hash(value: String): String = hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)))
  def xml(value: String): String = value.flatMap {
    case '&' => "&amp;"
    case '<' => "&lt;"
    case '>' => "&gt;"
    case '"' => "&quot;"
    case '\'' => "&apos;"
    case c => c.toString
  }
  def element(name: String, value: String): String = s"<$name>${xml(value)}</$name>"
  def document(name: String, body: String, namespaced: Boolean = true): String = {
    val attributes = if (namespaced) s" xmlns=\"$namespace\"" else ""
    s"<?xml version=\"1.0\" encoding=\"UTF-8\"?><$name$attributes>$body</$name>"
  }
  def response(body: String, status: Int = 200): HttpResponse = HttpResponse(
    status = StatusCodes.getForKey(status).get,
    entity = HttpEntity(xmlContentType, ByteString(body, UTF_8)))
  def error(error: S3Error, requestId: String, head: Boolean): HttpResponse = {
    val entity = if (head) HttpEntity.Empty else HttpEntity(xmlContentType,
      // Botocore recognizes S3 errors by the unqualified root tag, unlike success documents.
      ByteString(document("Error", element("Code", error.code) + element("Message", error.description) + element("RequestId", requestId), namespaced = false), UTF_8))
    HttpResponse(StatusCodes.getForKey(error.status).get, List(RawHeader("x-amz-request-id", requestId)), entity)
  }
  def contentType(value: String): ContentType = ContentType.parse(value).fold(_ => throw invalid("Invalid content type"), identity)

  def parseCompletion(bytes: Array[Byte]): Vector[(Int, String)] = {
    val factory = DocumentBuilderFactory.newInstance()
    factory.setNamespaceAware(true)
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    factory.setXIncludeAware(false)
    factory.setExpandEntityReferences(false)
    val root = Try(factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes)).getDocumentElement)
      .getOrElse(throw S3Error(400, "MalformedXML", "Invalid completion XML"))
    def children(node: Node): Vector[Element] = {
      val nodes = node.getChildNodes
      (0 until nodes.getLength).iterator.map(nodes.item).collect { case e: Element => e }.toVector
    }
    if (root.getLocalName != "CompleteMultipartUpload") throw S3Error(400, "MalformedXML", "Invalid completion document")
    val parts = children(root).map { part =>
      val fields = children(part)
      if (part.getLocalName != "Part" || fields.map(_.getLocalName).sorted != Vector("ETag", "PartNumber"))
        throw S3Error(400, "MalformedXML", "Invalid completion part")
      val number = Try(fields.find(_.getLocalName == "PartNumber").get.getTextContent.trim.toInt)
        .getOrElse(throw invalid("Invalid part number"))
      number -> fields.find(_.getLocalName == "ETag").get.getTextContent.trim.stripPrefix("\"").stripSuffix("\"")
    }
    if (parts.isEmpty || parts.size > 10000) throw invalid("Invalid part count")
    parts
  }

  def encode(value: String, slash: Boolean = false): String = value.getBytes(UTF_8).iterator.map { b =>
    val c = b & 0xff
    if ((c >= 65 && c <= 90) || (c >= 97 && c <= 122) || (c >= 48 && c <= 57) || "-._~".contains(c.toChar) || (slash && c == 47)) c.toChar.toString
    else f"%%$c%02X"
  }.mkString
  val utf8Ordering: Ordering[String] = new Ordering[String] {
    def compare(a: String, b: String): Int = java.util.Arrays.compareUnsigned(a.getBytes(UTF_8), b.getBytes(UTF_8))
  }
  def tokenContext(bucket: String, request: S3ListRequest): String = hash(
    Vector(bucket, request.prefix, request.delimiter.getOrElse(""), request.encoded.toString).map(x => s"${x.length}:$x").mkString)
  def encodeToken(bucket: String, request: S3ListRequest, cursor: String): String =
    Base64.getUrlEncoder.withoutPadding().encodeToString(s"1:${tokenContext(bucket, request)}:$cursor".getBytes(UTF_8))
  def decodeToken(bucket: String, request: S3ListRequest, token: String): String = {
    val text = Try(new String(Base64.getUrlDecoder.decode(token), UTF_8)).getOrElse(throw invalid("Invalid continuation token"))
    val prefix = s"1:${tokenContext(bucket, request)}:"
    if (!text.startsWith(prefix)) throw invalid("Invalid continuation token context")
    text.substring(prefix.length)
  }
}
