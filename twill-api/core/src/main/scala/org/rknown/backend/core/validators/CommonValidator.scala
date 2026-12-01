package org.rknown.backend.core.validators

import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.TryOps.AutoTry._

import scala.util.Try

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
trait CommonValidator[T] extends Validator[T] {
  val code: String
  val msg: String
  protected val defaultMsg: String = ""

  protected def isValid(x: T): Boolean

  final def validate(x: T): Try[T] = if (isValid(x)) {
    x
  } else {
    ValidationException(code, if (msg.isEmpty) defaultMsg else msg)
  }
}
