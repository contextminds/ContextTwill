package org.rknown.backend.core.http.util

import org.apache.pekko.http.scaladsl.model.StatusCode
import org.apache.pekko.http.scaladsl.server.Rejection
import org.rknown.backend.core.util
import spray.json.{DeserializationException, SerializationException}

/**
  * Created by Vaclav Zeman on 13. 12. 2017.
  */
object BasicExceptions {

  object DeserializationIsNotSupported extends DeserializationException("Deserialization is not supported.")

  object SerializationIsNotSupported extends SerializationException("Serialization is not supported.")

  case class ValidationException(code: String, message: String) extends Exception(message) with Rejection

  case class StatusCodeException(statusCode: StatusCode) extends Exception(statusCode.defaultMessage())

  case class ExclusiveAccessException(env: String, key: String)
    extends Exception(s"Resource '$env/$key' is currently in use. Please retry the operation later.")

  object ServiceException {
    def apply(name: String, code: String, message: String, statusCode: StatusCode): util.BasicExceptions.ServiceException = util.BasicExceptions.ServiceException(name, code, message, statusCode.intValue())
  }

}
