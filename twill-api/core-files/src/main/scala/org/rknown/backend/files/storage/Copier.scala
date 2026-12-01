package org.rknown.backend.files.storage

import org.apache.pekko.http.scaladsl.model.ContentType
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

trait Copier {
  def copy(source: String, target: String, contentType: ContentType): Future[NoData]

  def copy(source: String, target: String): Future[NoData]
}