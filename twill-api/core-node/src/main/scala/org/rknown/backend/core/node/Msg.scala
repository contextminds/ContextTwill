package org.rknown.backend.core.node

import scala.concurrent.duration.FiniteDuration

/**
  * Created by Vaclav Zeman on 19. 11. 2017.
  */
trait Msg

object Msg {

  case object NoAction extends Msg

  case object Update extends Msg

  case class Cached(msg: Msg, key: Option[String] = None, lifetime: Option[FiniteDuration] = None, refreshLifetime: Boolean = false) extends Msg

  case class Revalidated(msg: Msg, keys: List[String]) extends Msg

  case class CacheKey(key: String) extends Msg

  case class Cron(key: String) extends Msg

}