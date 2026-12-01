package org.rknown.backend.core.models

import org.rknown.backend.core.util.BasicFunctions

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
sealed trait AccessToken {
  val id: String
}

object AccessToken {

  private val googlePrefix = "google-"
  private val internalPrefix = "cm-"
  private val internalExclusivePrefix = "ie-"

  case class Google(token: String) extends AccessToken {
    val id: String = googlePrefix + token
  }

  case class Internal(token: String) extends AccessToken {
    val id: String = internalPrefix + token
  }

  case class InternalExclusive(token: String) extends AccessToken {
    val id: String = internalExclusivePrefix + token
  }

  def apply(x: String): AccessToken = if (x.startsWith(internalExclusivePrefix)) {
    InternalExclusive(x.stripPrefix(internalExclusivePrefix))
  } else if (x.startsWith(internalPrefix)) {
    Internal(x.stripPrefix(internalPrefix))
  } else {
    Google(x.stripPrefix(googlePrefix))
  }

  /*@deprecated(message = "access token is now unique for each login and controlled by user session actor.")
  def apply(email: String, password: String): AccessToken = {
    val days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis())
    AccessToken.Internal(BasicFunctions.md5(email + password + days))
  }*/

  def create(): AccessToken = AccessToken.Internal(BasicFunctions.randomString(32))

  def createExclusive(): InternalExclusive = InternalExclusive(BasicFunctions.randomString(32))

}
