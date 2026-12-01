package org.rknown.backend.api.operations

import org.apache.pekko.http.scaladsl.model.{ContentType, DateTime}
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.files.models.FileInfo

object FileInfoOps {

  implicit class PimpedFileInfo(val fileInfo: FileInfo) extends AnyVal {
//    def contentTypeModel: ContentType = ContentType.parse(fileInfo.contentType.getOrElse("")).fold(
//      x => throw ValidationException("InvalidContentType", x.headOption.map(_.detail).getOrElse("Unspecified error")),
//      contentType => contentType
//    )
//
//    def lastModifiedModel: DateTime = DateTime(fileInfo.lastModified)
  }

}