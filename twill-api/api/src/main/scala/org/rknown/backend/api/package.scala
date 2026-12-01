package org.rknown.backend

import com.typesafe.config.ConfigMemorySize
import org.rknown.backend.api.models.GraphSourceFile
import org.rknown.backend.core.Conf
import org.rknown.backend.core.pekko.ExecutionContexts.ExecutionContextsType

import java.io.File
import scala.io.Source
import scala.util.matching.Regex

package object api {

  sealed trait S3Background extends ExecutionContextsType {
    def name: String = "s3-emulator-blocking-dispatcher"
  }

  object S3Background extends S3Background

  sealed trait HttpBackground extends ExecutionContextsType {
    def name: String = "http-blocking-dispatcher"
  }

  object HttpBackground extends HttpBackground

  lazy val maxMapContentLength: Long = Conf[ConfigMemorySize](s"cm.api.max-map-content-length").value.toBytes

  lazy val hostnames: collection.Set[String] = {
    val file = Conf[File](s"cm.api.hostnames").value
    val hostnamesSet = collection.mutable.LinkedHashSet.empty[String]
    if (file.exists()) {
      val source = Source.fromFile(file, "UTF-8")
      try {
        source.getLines().map(_.trim).filter(_.nonEmpty).foreach(hostnamesSet += _)
      } finally {
        source.close()
      }
    }
    hostnamesSet
  }

  lazy val rootHostnames: collection.Set[String] = {
    val regexp = "[^.]+".r
    val hostnamesSet = collection.mutable.LinkedHashSet.empty[String]
    hostnames.iterator.map(regexp.findAllMatchIn(_).map(_.matched).toList.takeRight(2).mkString(".").trim).filter(_.nonEmpty).foreach(hostnamesSet += _)
    hostnamesSet
  }

  lazy val uniPassword: Option[String] = Conf[String](s"cm.api.uni-password").toOption.filter(_.nonEmpty)

  val attachmentNameRegexp: Regex = GraphSourceFile.PublicPattern

}
