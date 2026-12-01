package org.rknown.backend.core.http.util

import org.apache.pekko.http.scaladsl.common.ToNameReceptacleEnhancements._
import org.apache.pekko.http.scaladsl.common.{NameReceptacle, NameUnmarshallerReceptacle}
import org.apache.pekko.http.scaladsl.unmarshalling.{Unmarshaller, FromStringUnmarshaller => FSU}
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.Validator

import scala.language.implicitConversions

class HttpValidation[T] private(nameUnmarshaller: Either[NameReceptacle[T], NameUnmarshallerReceptacle[T]])(implicit fsu: FSU[T]) {

  /**
    * Validate value of this parameter
    *
    * @param validator validator for the value
    * @return
    */
  def validate(implicit validator: Validator[T]): NameUnmarshallerReceptacle[T] = nameUnmarshaller match {
    case Left(nr) => nr.as[T](Unmarshaller { implicit ec =>
      x: T => validator.validate(x)
    })
    case Right(nr) => nr.as[T](Unmarshaller { implicit ec =>
      x: T => validator.validate(x)
    })
  }

}

/**
  * Created by Vaclav Zeman on 11. 3. 2019.
  */
object HttpValidation {

  implicit def _symbol2VNR(symbol: Symbol): HttpValidation[String] = new HttpValidation[String](Left(symbol))

  implicit def _string2VNR(string: String): HttpValidation[String] = new HttpValidation[String](Left(string))

  implicit def nr2HttpValidation[T](nr: NameReceptacle[T])(implicit fsu: FSU[T]): HttpValidation[T] = new HttpValidation[T](Left(nr))

  implicit def nur2HttpValidation[T](nur: NameUnmarshallerReceptacle[T])(implicit fsu: FSU[T]): HttpValidation[T] = new HttpValidation[T](Right(nur))

}