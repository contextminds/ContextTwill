package org.rknown.backend.core.models

import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf3}
import org.rknown.backend.core.rdf.Prefix

import java.net.InetAddress
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
case class User(id: Id, email: Email, nick: String, locale: Option[Locale]) extends OneOf3[Id.Name, Id.Uri, Id.Email] with MustHave[Id.Uri] {
  def hasNick: Boolean = nick.nonEmpty

  def fixedId: Id.Uri = optId2.orElse(optId1.map(_.toUri(Prefix.cmu))).getOrElse(Id.anonymousIdUri)
}

object User {
  private val guestEmail = Email("guest@contextminds.com")

  val guest: User = User(Id.Empty, guestEmail, "Guest", None)

  def ip(ip: InetAddress): User = guest.copy(id = Id.Ip(ip))

  def isGuest(user: User): Boolean = user.email == guestEmail

  def apply(email: String): User = {
    val e = Email(email)
    new User(Id.Email(e), e, "", None)
  }
}
