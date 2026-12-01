package org.rknown.backend.core.http.formats

import org.rknown.backend.core.http.util.BasicExceptions.DeserializationIsNotSupported
import spray.json.{JsValue, JsonReader}

/**
  * Created by Vaclav Zeman on 13. 12. 2017.
  */
trait NoReader[T] extends JsonReader[T] {
  def read(json: JsValue): T = throw DeserializationIsNotSupported
}