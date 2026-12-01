package org.rknown.backend.files.storage

import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

trait Deleter {
  def delete(key: String): Future[NoData]

  def deleteFolder(key: String): Future[NoData]
}
