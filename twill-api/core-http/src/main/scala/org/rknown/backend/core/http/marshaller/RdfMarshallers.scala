package org.rknown.backend.core.http.marshaller

import org.apache.jena.rdf.model.Model
import org.apache.jena.riot.{RDFDataMgr, RDFFormat}
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport
import org.apache.pekko.http.scaladsl.marshalling.{Marshaller, ToEntityMarshaller}
import org.apache.pekko.http.scaladsl.model.MediaType
import org.rknown.backend.core.http.formats.RdfMediaTypes
import spray.json.{CompactPrinter, JsValue, JsonPrinter}

import java.io.ByteArrayOutputStream

object RdfMarshallers {

  implicit def fromJenaModelToEntityMarshaller(implicit mediaTypeToJenaFormat: MediaType => RDFFormat = RdfMediaTypes.mediaTypeToJenaFormat, additionalMediaTypes: List[MediaType.WithFixedCharset] = Nil): ToEntityMarshaller[Model] = {
    Marshaller.oneOf(RdfMediaTypes.defaultFormats ::: additionalMediaTypes: _*) { mediaType =>
      Marshaller.byteArrayMarshaller(mediaType).compose[Model] { model =>
        val bos = new ByteArrayOutputStream()
        RDFDataMgr.write(bos, model, mediaType)
        bos.toByteArray
      }
    }
  }

  implicit def fromJsonToEntityMarshaller(implicit printer: JsonPrinter = CompactPrinter): ToEntityMarshaller[JsValue] = {
    SprayJsonSupport.sprayJsValueMarshaller.wrap(RdfMediaTypes.`application/ld+json`)(x => x)
  }

}
