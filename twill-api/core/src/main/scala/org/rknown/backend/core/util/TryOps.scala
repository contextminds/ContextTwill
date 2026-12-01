package org.rknown.backend.core.util

import com.typesafe.scalalogging.Logger

import scala.language.implicitConversions
import scala.util.{Failure, Success, Try}

/**
  * Created by Vaclav Zeman on 28. 8. 2018.
  */
object TryOps {

  object AutoTry {

    implicit def anyToTry[T](x: T): Try[T] = Success(x)

    implicit def throwableToTry[T](x: Throwable): Try[T] = Failure(x)

  }

  implicit class PimpedTry[T](val x: Try[T]) extends AnyVal {
    def tap(f: T => Unit): Try[T] = {
      x.foreach(f)
      x
    }

    def logFailed(logger: Logger = Logger(x.getClass)): Try[T] = {
      x.failed.foreach(x => logger.error(x.getMessage, x))
      x
    }
  }

  implicit class PimpedTryOption[T](val option: Option[Try[T]]) extends AnyVal {
    def toTry: Try[Option[T]] = option match {
      case Some(x) => x.map(Some(_))
      case None => Success(None)
    }
  }

  /*implicit class PimpedTryIterable[B](coll: Iterable[Try[B]]) {
    def toTry: Try[View[B]] = {
      coll.collectFirst {
        case Failure(x) => x
      } match {
        case Some(x) => Failure(x)
        case None => Success(coll.view.map(_.get))
      }
    }
  }*/

}
