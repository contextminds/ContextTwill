package org.rknown.backend.core.http.marshaller

import org.apache.pekko.NotUsed
import org.apache.pekko.http.scaladsl.marshalling.Marshaller
import org.apache.pekko.http.scaladsl.model.{HttpCharsets, MediaType, MessageEntity}
import org.apache.pekko.stream.scaladsl.{Flow, JsonFraming}
import org.apache.pekko.util.ByteString
import spray.json._

/**
  * Created by Vaclav Zeman on 22. 9. 2020.
  */
object NDJsonMarshaller {

  private def stringifier(data: Iterable[JsObject]): String = {
    data.view.map(_.toString().replace("\n", " ").trim).mkString("\n") + "\n"
  }

  implicit val marshaller: Marshaller[Iterable[JsObject], MessageEntity] = Marshaller.StringMarshaller.wrap(MediaType.applicationWithFixedCharset("x-ndjson", HttpCharsets.`UTF-8`))(stringifier)

  def jsonFlowEncoder[T](implicit jsonWriter: JsonWriter[T]): Flow[T, ByteString, NotUsed] = Flow.fromFunction[T, ByteString](_.toJson match {
    case x: JsObject => ByteString(x.compactPrint, "UTF-8")
    case x => ByteString(JsObject("" -> x).compactPrint, "UTF-8")
  }).via(JsonFraming.objectScanner(Int.MaxValue)).intersperse(ByteString("\n"))

  def jsonFlowDecoder[T](implicit jsonReader: JsonReader[T]): Flow[ByteString, T, NotUsed] = JsonFraming.objectScanner(Int.MaxValue).map(x => JsonParser(x.toArrayUnsafe()) match {
    case x: JsObject => x.fields.get("") match {
      case Some(y) if x.fields.size == 1 => y.convertTo[T]
      case _ => x.convertTo[T]
    }
    case x => throw deserializationError(s"JsObject is expected intead of ${x.getClass.getSimpleName}")
  })

}
