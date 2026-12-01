package org.rknown.backend.api.utils

//import org.apache.pekko.http.scaladsl.common.StrictForm.Field.FieldUnmarshaller
//import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._

import org.apache.pekko.http.scaladsl.common.{EntityStreamingSupport, JsonEntityStreamingSupport}
import org.apache.pekko.http.scaladsl.marshalling.{Marshaller, ToResponseMarshaller}
import org.apache.pekko.http.scaladsl.model.HttpResponse
import org.apache.pekko.http.scaladsl.model.headers.RawHeader
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshaller
import org.rknown.backend.core.models.data.{FulltextSortBy, RelatedNodesSortBy, StatusFilter, TimestampFilter}
import org.rknown.backend.core.models.data.StatusFilter.SingleStatusFilter
import org.rknown.backend.core.util.BasicExceptions.ValidationException
//import org.rknown.backend.core.models.GraphViewer
import org.rknown.backend.core.models.dataversions.Revisioned
//import org.rknown.backend.core.node.formats.JsonFormats._

object CustomMarshalling {

  private val SingleStatusFilterPattern = "(!?)(\\w+):(\\w*)".r
  private val FulltextSortByPattern = "([+-]?)(\\w+)".r
  private val RelatedNodesSortByPattern = "([+-]?)(\\w+)".r

  implicit val jsonStreamingSupport: JsonEntityStreamingSupport = EntityStreamingSupport.json(8 * 1000 * 1000)

  implicit def revisionedToResponseMarshaller[T](implicit m: ToResponseMarshaller[T]): ToResponseMarshaller[Revisioned[T]] = Marshaller[Revisioned[T], HttpResponse](implicit ec => x => m(x.data).map(_.map(_.map(_.addHeader(RawHeader("Revision", x.revision.toString))))))

  implicit def timestampFilterUnmarshaller: Unmarshaller[String, TimestampFilter] = Unmarshaller.strict(TimestampFilter(_).getOrElse(throw ValidationException("InvalidTimestampCondition", "Invalid timestamp condition value.")))

  implicit def singleStatusFilterUnmarshaller: Unmarshaller[String, SingleStatusFilter] = Unmarshaller.strict {
    case SingleStatusFilterPattern(neg, group, value) =>
      val include = neg.isEmpty
      val cond = if (value.isEmpty) StatusFilter.HasGroup(include) else StatusFilter.HasValue(value, include)
      group -> cond
    case _ => throw ValidationException("InvalidStatusFilter", "Invalid status filter value.")
  }

  implicit def fulltextSortByUnmarshaller: Unmarshaller[String, FulltextSortBy] = Unmarshaller.strict {
    case FulltextSortByPattern(ord, field) =>
      val desc = ord.isEmpty || ord == "-"
      val fieldType = field match {
        case "score" => FulltextSortBy.Type.SCORE
        case "relevance" => FulltextSortBy.Type.RELEVANCE
        case "created" => FulltextSortBy.Type.CREATED
        case "modified" => FulltextSortBy.Type.MODIFIED
        case _ => throw ValidationException("InvalidFulltextSortByType", "Invalid fulltext sort by type value")
      }
      FulltextSortBy(fieldType, desc)
    case _ => throw ValidationException("InvalidFulltextSortBy", "Invalid fulltext sort by value.")
  }

  implicit def relatedNodesSortByUnmarshaller: Unmarshaller[String, RelatedNodesSortBy] = Unmarshaller.strict {
    case RelatedNodesSortByPattern(ord, field) =>
      val desc = ord.isEmpty || ord == "-"
      val fieldType = field match {
        case "score" => RelatedNodesSortBy.Type.SCORE
        case "created" => RelatedNodesSortBy.Type.CREATED
        case "modified" => RelatedNodesSortBy.Type.MODIFIED
        case _ => throw ValidationException("InvalidRelatedNodesSortByType", "Invalid related nodes sort by type value")
      }
      RelatedNodesSortBy(fieldType, desc)
    case _ => throw ValidationException("InvalidRelatedNodesSortBy", "Invalid related nodes sort by value.")
  }

  //implicit def graphViewerFormFieldUnmarshaller: FieldUnmarshaller[GraphViewer] = FieldUnmarshaller.fromFEU

}
