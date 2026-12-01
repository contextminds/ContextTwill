package org.rknown.backend.core.http.marshaller

import org.apache.jena.rdf.model.Model
import org.apache.jena.riot.RDFFormat
import org.apache.pekko.http.scaladsl.model.{ContentTypeRange, MediaType}
import org.apache.pekko.http.scaladsl.unmarshalling.{FromEntityUnmarshaller, FromResponseUnmarshaller, Unmarshaller}
import org.rknown.backend.core.http.formats.RdfMediaTypes
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.http.util.ImmutableModel.Cached

import scala.language.implicitConversions

object RdfUnmarshallers {

  private type FromResponseWithAcceptUnmarshaller[T] = (Option[MediaType], FromResponseUnmarshaller[T])

  implicit def fromResponseWithAcceptUnmarshallerToResponseUnmarshaller[T](un: FromResponseWithAcceptUnmarshaller[T]): FromResponseUnmarshaller[T] = un._2

  implicit def fromEntityToImmutableModelUnmarshaller(implicit additionalMediaTypes: List[ContentTypeRange] = Nil): FromEntityUnmarshaller[ImmutableModel] = {
    Unmarshaller.byteArrayUnmarshaller.forContentTypes(RdfMediaTypes.defaultFormats.map(x => x: ContentTypeRange) ::: additionalMediaTypes: _*).mapWithInput { (entity, byteArray) =>
      ImmutableModel(entity.contentType, byteArray)
    }
  }

  implicit def fromEntityToCachedUnmarshaller(implicit un: FromEntityUnmarshaller[ImmutableModel], mediaTypeToJenaFormat: MediaType => RDFFormat = RdfMediaTypes.mediaTypeToJenaFormat, mode: ImmutableModel.Mode = ImmutableModel.Mode.Default): FromEntityUnmarshaller[Cached] = {
    un.map(_.cached.getOrElse(throw Unmarshaller.NoContentException))
  }

  implicit def fromEntityToJenaModelUnmarshaller(implicit un: FromEntityUnmarshaller[ImmutableModel], mediaTypeToJenaFormat: MediaType => RDFFormat = RdfMediaTypes.mediaTypeToJenaFormat, mode: ImmutableModel.Mode = ImmutableModel.Mode.Default): FromEntityUnmarshaller[Model] = {
    un.map(_.model.getOrElse(throw Unmarshaller.NoContentException))
  }

  implicit def fromResponseWithAcceptToAnyUnmarshaller[T](implicit mediaType: MediaType.WithFixedCharset, un: FromEntityUnmarshaller[T]): FromResponseWithAcceptUnmarshaller[T] = {
    Some(mediaType) -> implicitly[FromResponseUnmarshaller[T]]
  }

}
