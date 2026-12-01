package org.rknown.backend.core.http.formats

import org.rknown.backend.core._
import org.rknown.backend.core.http.util.BasicExceptions.ValidationException
import org.rknown.backend.core.rdf.Triple
import spray.json._

import java.time.Instant
import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
trait CommonJsonFormats extends DefaultJsonProtocol {

  implicit def tripleFormat[S, P, O](implicit sFormat: JsonFormat[S], pFormat: JsonFormat[P], oFormat: JsonFormat[O]): RootJsonFormat[rdf.Triple[S, P, O]] = new RootJsonFormat[rdf.Triple[S, P, O]] {
    def write(obj: rdf.Triple[S, P, O]): JsValue = JsObject("s" -> obj.subject.toJson, "p" -> obj.predicate.toJson, "o" -> obj.`object`.toJson)

    def read(json: JsValue): rdf.Triple[S, P, O] = {
      val fields = json.asJsObject.fields
      (fields.get("s"), fields.get("p"), fields.get("o")) match {
        case (Some(s), Some(p), Some(o)) => Triple(s.convertTo[S], p.convertTo[P], o.convertTo[O])
        case _ => deserializationError("Missing triple item (s, p or o).")
      }
    }
  }

  implicit val finiteDurationFormat: RootJsonFormat[FiniteDuration] = new RootJsonFormat[FiniteDuration] {
    def read(json: JsValue): FiniteDuration = json match {
      case JsNumber(x) => Duration.fromNanos(x.toLongExact)
      case JsString(x) => Option(Duration(x)).filter(_.isFinite).map(_.asInstanceOf[FiniteDuration]).getOrElse(deserializationError("Parsed duration is not finite."))
      case _ => deserializationError("Finite duration is not parsable (it must be a number).")
    }

    def write(obj: FiniteDuration): JsValue = obj.toNanos.toJson
  }

  implicit val instantFormat: RootJsonFormat[Instant] = new RootJsonFormat[Instant] {
    def write(obj: Instant): JsValue = JsNumber(obj.toEpochMilli)

    def read(json: JsValue): Instant = Instant.ofEpochMilli(json.convertTo[Long])
  }

  implicit val errorFormat: RootJsonFormat[ValidationException] = jsonFormat2(ValidationException)

}

object CommonJsonFormats extends CommonJsonFormats
