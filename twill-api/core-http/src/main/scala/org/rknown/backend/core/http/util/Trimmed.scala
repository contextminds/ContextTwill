package org.rknown.backend.core.http.util

import org.apache.pekko.http.scaladsl.common.{NameReceptacle, NameUnmarshallerReceptacle}
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshaller
import org.apache.pekko.http.scaladsl.common.ToNameReceptacleEnhancements._

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 28. 8. 2018.
  */
class Trimmed private(nr: NameReceptacle[String]) {

  /**
    * Trim value of this parameter
    *
    * @return
    */
  def vtrim: NameUnmarshallerReceptacle[String] = nr.as(Unmarshaller.strict(_.trim))

}

object Trimmed {

  implicit def _symbol2TNR(symbol: Symbol): Trimmed = new Trimmed(symbol)

  implicit def _string2TNR(string: String): Trimmed = new Trimmed(string)

}