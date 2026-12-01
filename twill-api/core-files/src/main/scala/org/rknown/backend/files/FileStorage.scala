package org.rknown.backend.files

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.files.storage.s3.S3Storage
import org.rknown.backend.files.storage.{Storage, ValidatedStorage}

import scala.concurrent.ExecutionContext

object FileStorage {

  def apply()(implicit ec: ExecutionContext, system: ActorSystem[_]): Storage = new ValidatedStorage(S3Storage(bucketName))

}
