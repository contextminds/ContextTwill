package org.rknown.backend.core.http.util

import org.apache.pekko.http.scaladsl.model.AttributeKey

case class Namespace(path: List[String]) {
  def +(name: String): Namespace = Namespace(name :: path)

  override def toString: String = s"/${path.mkString("/")}"
}

object Namespace {
  def empty: Namespace = Namespace(Nil)

  val key: AttributeKey[Namespace] = AttributeKey[Namespace]("urlNamespace")
}
