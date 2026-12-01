package org.rknown.backend.core.http.formats

import org.rknown.backend.core.http.util.BasicExceptions.SerializationIsNotSupported
import spray.json.{JsValue, JsonWriter}

/**
  * Created by Vaclav Zeman on 13. 12. 2017.
  */
trait NoWriter[T] extends JsonWriter[T] {
  def write(obj: T): JsValue = throw SerializationIsNotSupported
}