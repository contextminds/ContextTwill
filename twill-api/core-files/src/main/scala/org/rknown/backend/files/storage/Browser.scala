package org.rknown.backend.files.storage

import org.rknown.backend.files.models.FileInfo

import scala.concurrent.Future

trait Browser {
  def listFiles(key: String): Future[IndexedSeq[FileInfo]]

  def fileInfo(key: String): Future[Option[FileInfo]]
}