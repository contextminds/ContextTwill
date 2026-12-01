package org.rknown.backend.core.util

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object BasicExceptions {

  case class ValidationException(code: String, message: String) extends Exception(message)

  object ValidationException {

    val InvalidInputData: ValidationException = ValidationException("InvalidInputData", "Invalid input data.")

  }

  class QuotaExceeded(msg: String) extends Exception(msg)

  class ServiceUnavailable(msg: String) extends Exception(msg)

  case class NotImplementedException(message: String) extends Exception(message)

  case class ServiceException(name: String, code: String, message: String, statusCode: Int) extends Exception(s"[$name] [$code] [$message]")

  object ServiceException {
    def apply(name: String, code: String, message: String): ServiceException = ServiceException(name, code, message, 500)
  }

  case class Conflict(name: String, userRevision: String, actualRevision: String) extends Exception(s"Version conflict of '$name'. The used revision value is $userRevision, but actual revision is $actualRevision.")

}
