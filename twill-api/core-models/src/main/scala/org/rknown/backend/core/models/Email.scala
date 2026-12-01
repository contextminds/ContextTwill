package org.rknown.backend.core.models

import scala.language.implicitConversions

class Email private(val email: String) extends AnyVal {
  def wildcard: Email = new Email(email.replaceFirst(".*@", "*@"))

  def isWildcard: Boolean = email.startsWith("*@")

  override def toString: String = email
}

object Email {
  implicit def apply(email: String): Email = new Email(email.toLowerCase)

  def unapply(arg: Email): Option[String] = Some(arg.email)
}