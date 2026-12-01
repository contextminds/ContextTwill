package org.rknown.backend.core.http.formats

import org.rknown.backend.core.rdf.{Prefix, TripleItem}
import spray.json.{DefaultJsonProtocol, JsValue, RootJsonFormat, deserializationError, enrichAny}

/**
  * Created by Vaclav Zeman on 13. 11. 2018.
  */
trait TripleItemJsonFormat extends DefaultJsonProtocol with AdditionalJsonOps {

  implicit val tiTextJsonFormat: RootJsonFormat[TripleItem.Text] = jsonFormat2(TripleItem.Text)

  implicit val tiLongUriJsonFormat: RootJsonFormat[TripleItem.LongUri] = byJsonWriter[TripleItem.LongUri, String](_.label)

  implicit val tiPrefixedUriJsonFormat: RootJsonFormat[TripleItem.PrefixedUri] = new RootJsonFormat[TripleItem.PrefixedUri] {
    def write(obj: TripleItem.PrefixedUri): JsValue = obj.label.toJson

    def read(json: JsValue): TripleItem.PrefixedUri = TripleItem.LongUri(json.convertTo[String]).toPrefixed(Prefix.mainPrefixes)
  }

  implicit val tiBlankNodeJsonFormat: RootJsonFormat[TripleItem.BlankNode] = byJsonWriter[TripleItem.BlankNode, String](_.toString)

  implicit val tiIdentifierJsonFormat: RootJsonFormat[TripleItem.Identifier] = new RootJsonFormat[TripleItem.Identifier] {
    def write(obj: TripleItem.Identifier): JsValue = obj match {
      case x: TripleItem.Uri => x.toJson
      case x: TripleItem.BlankNode => x.toJson
    }

    def read(json: JsValue): TripleItem.Identifier = {
      val x = json.convertTo[String]
      (if (x.startsWith("_")) TripleItem(x) else json.convertTo[TripleItem.PrefixedUri]) match {
        case x: TripleItem.Identifier => x
        case _ => deserializationError("The triple item is not an Identifier.")
      }
    }
  }

  implicit val tiUriJsonFormat: RootJsonFormat[TripleItem.Uri] = new RootJsonFormat[TripleItem.Uri] {
    def write(obj: TripleItem.Uri): JsValue = obj match {
      case x: TripleItem.LongUri => x.toJson
      case x: TripleItem.PrefixedUri => x.toJson
    }

    def read(json: JsValue): TripleItem.Uri = {
      json.convertTo[TripleItem.PrefixedUri] match {
        case x: TripleItem.Uri => x
        case _ => deserializationError("The triple item is not a URI.")
      }
    }
  }

}

object TripleItemJsonFormat extends TripleItemJsonFormat