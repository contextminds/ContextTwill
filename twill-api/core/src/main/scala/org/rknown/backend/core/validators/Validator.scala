package org.rknown.backend.core.validators

import org.rknown.backend.core.validators.Validator.{Comb, CombOr}

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
trait Validator[T] {
  self =>

  def validate(x: T): Try[T]

  def map[A](f: A => T): Validator[A] = (x: A) => self.validate(f(x)).map(_ => x)

  final def &(validator: Validator[T]): Validator[T] = Comb(this, validator)

  final def |(validator: Validator[T]): Validator[T] = CombOr(this, validator)
}

object Validator {

  case class Comb[T](v1: Validator[T], v2: Validator[T]) extends Validator[T] {
    def validate(x: T): Try[T] = v1.validate(x).flatMap(v2.validate)
  }

  case class CombOr[T](v1: Validator[T], v2: Validator[T]) extends Validator[T] {
    def validate(x: T): Try[T] = v1.validate(x).orElse(v2.validate(x))
  }

  def validate[T](x: T)(implicit validator: Validator[T]): Try[T] = validator.validate(x)

  implicit class PimpedFutureValidator[T](value: Future[T])(implicit ec: ExecutionContext) {
    def validate(implicit validator: Validator[T]): Future[T] = value.transform(_.flatMap(validator.validate))
  }

  /*implicit class PimpedTryAny[A[X] <: Iterable[X], B](x: Try[A[B]]) {
    def validateItems(implicit validator: Validator[B]): Try[A[B]] = {
      x.flatMap { coll =>
        coll.view.map(validator.validate).collectFirst {
          case Failure(th) => th
        }.map(Failure[A[B]]).getOrElse(Success(coll))
      }
    }
  }*/

  implicit class PimpedAnyColl[A[X] <: Iterable[X], B](coll: A[B]) {
    def validateItems(implicit validator: Validator[B]): Try[A[B]] = {
      coll.view.map(validator.validate).collectFirst {
        case Failure(th) => th
      }.map(Failure[A[B]]).getOrElse(Success(coll))
    }
  }

}