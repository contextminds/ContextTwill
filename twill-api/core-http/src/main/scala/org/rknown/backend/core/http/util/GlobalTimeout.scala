package org.rknown.backend.core.http.util

import org.apache.pekko.util.Timeout
import org.rknown.backend.core.Conf

import scala.concurrent.duration.FiniteDuration
import scala.language.postfixOps

trait GlobalTimeout {

  implicit val timeout: Timeout = Conf[FiniteDuration]("pekko.http.server.request-timeout").value

}

object GlobalTimeout extends GlobalTimeout