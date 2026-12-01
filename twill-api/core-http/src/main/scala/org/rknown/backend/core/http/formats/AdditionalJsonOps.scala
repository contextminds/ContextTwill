package org.rknown.backend.core.http.formats

import spray.json._

/**
  * Created by Vaclav Zeman on 19. 12. 2018.
  */
trait AdditionalJsonOps {

  def byJsonWriter[A, B](f: A => B)(implicit format: JsonWriter[B]): RootJsonFormat[A] = new RootJsonFormat[A] with NoReader[A] {
    def write(obj: A): JsValue = f(obj).toJson
  }

  def byJsonReader[A, B](f: B => A)(implicit format: JsonReader[B]): RootJsonFormat[A] = new RootJsonFormat[A] with NoWriter[A] {
    def read(json: JsValue): A = f(json.convertTo[B])
  }

  def byJson[A, B](f1: A => B, f2: B => A)(implicit format: JsonFormat[B]): RootJsonFormat[A] = new RootJsonFormat[A] {
    def write(obj: A): JsValue = f1(obj).toJson

    def read(json: JsValue): A = f2(json.convertTo[B])
  }

}

object AdditionalJsonOps extends AdditionalJsonOps