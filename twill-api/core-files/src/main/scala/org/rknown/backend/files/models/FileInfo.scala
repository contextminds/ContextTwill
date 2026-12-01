package org.rknown.backend.files.models

import spray.json._
import DefaultJsonProtocol._
import org.apache.pekko.http.scaladsl.model.{ContentType, DateTime}

import java.time.Instant

case class FileInfo(path: String, size: Long, lastModified: Instant, contentType: Option[String], etag: String) {
  lazy val name: String = path.split('/').last

  def contentTypeModel: Option[ContentType] = ContentType.parse(contentType.getOrElse("")).toOption

  def lastModifiedModel: DateTime = DateTime(lastModified.toEpochMilli)
}

object FileInfo {

  private implicit val instantFormat: RootJsonFormat[Instant] = new RootJsonFormat[Instant] {
    def write(obj: Instant): JsValue = JsNumber(obj.toEpochMilli)

    def read(json: JsValue): Instant = json match {
      case JsNumber(value) if value.isValidLong => Instant.ofEpochMilli(value.longValue)
      case _ => deserializationError("Instant must be represented as epoch milliseconds.")
    }
  }

  implicit val fileInfoFormat: RootJsonFormat[FileInfo] = jsonFormat(
    FileInfo.apply,
    "path",
    "size",
    "lastModified",
    "contentType",
    "etag"
  )

}
