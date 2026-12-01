package org.rknown.backend

import configs.ConfigMemorySize
import org.rknown.backend.core.Conf

package object files {
  lazy val maxKeyLength: Int = Conf[Int](s"cm.files.max-key-length").value
  lazy val maxFileSize: Long = Conf[ConfigMemorySize](s"cm.files.max-file-size").value.toBytes
  lazy val bucketName: String = Conf[String](s"cm.files.s3.bucket").value
}