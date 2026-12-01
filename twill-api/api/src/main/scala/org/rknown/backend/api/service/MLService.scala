package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.maxMapContentLength
import org.rknown.backend.api.operations.{DataOps, StringOps}
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.utils.CustomMarshalling.{singleStatusFilterUnmarshaller, timestampFilterUnmarshaller}
import org.rknown.backend.core.http.util.BasicDirectives.{attributes, namedPath}
import org.rknown.backend.core.http.util.HttpValidation.nur2HttpValidation
import org.rknown.backend.core.http.util.Trimmed._string2TNR
import org.rknown.backend.core.models.data.StatusFilter.SingleStatusFilter
import org.rknown.backend.core.models.data.{StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.{Id, Scope, User}
import org.rknown.backend.core.proto.JsonFormats._
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.protobuf.services.MapResourcesReply
import org.rknown.backend.core.validators.CommonValidators
import spray.json.RootJsonFormat

import scala.concurrent.duration.DurationInt
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 14. 11. 2017.
  */
class MLService(implicit stringToStringOps: String => StringOps, userToDataOps: User => DataOps) {

  val route: Route = namedPath("graph-nlp", "ml") {
    post {
      withRequestTimeout(2 minutes) {
        withSizeLimit(maxMapContentLength) {
          toStrictEntity(2 minutes) {
            formFields(
              "graph".vtrim,
              "graphId".vtrim.?,
              "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
              "compact".as[Boolean].?,
              "options".?
            ) { (graph, graphId, scopes, compact, options) =>
              attributes[User].apply { user =>
                user.mustBeLogged {
                  implicit val formatter: RootJsonFormat[MapResourcesReply] = if (compact.contains(true)) MapResourcesReplyCompactFormat else MapResourcesReplyJsonLdFormat
                  complete(graph.alternativeGraphs(user, graphId.map(Id.Name), scopes.iterator.flatMap(Scope(_)).toSet, options.getOrElse("")))
                }
              }
            }
          }
        }
      }
    }
  } ~ namedPath("create-graph-from-text", "ml") {
    post {
      withRequestTimeout(5 minutes) {
        toStrictEntity(2 minutes) {
          formFields(
            "text".vtrim.validate(CommonValidators.NonEmpty()),
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "mapping".as[Boolean].?,
            "options".?
          ) { (text, scopes, mapping, options) =>
            attributes[User].apply { user =>
              user.mustBeLogged {
                complete(text.createGraph(user, scopes.iterator.flatMap(Scope(_)).toSet, mapping.getOrElse(true), options.getOrElse("")))
              }
            }
          }
        }
      }
    }
  } ~ namedPath("create-graph-status", "ml") {
    get {
      parameter("taskId".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { taskId =>
        complete(taskId.createGraphStatus)
      }
    }
  } ~ namedPath("similar-resources-from-text", "ml") {
    post {
      attributes[User].apply { user =>
        user.mustBeLogged {
          formFields(
            "text".vtrim.validate(CommonValidators.NonEmpty()),
            "limit".as[Int],
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "tag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "timestamp".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[TimestampFilter].*,
            "status".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[SingleStatusFilter].*
          ) { (text, limit, scopes, tags, stags, timestampFilter, statusFilter) =>
            complete(user.relatedResourcesFromText(
              text,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSet,
              (tags.iterator.take(50).map(Tag.Simple) ++ stags.iterator.map(Tag.Semantic(_))).toSet,
              timestampFilter.iterator.take(2).toSet,
              StatusFilter(statusFilter.iterator.take(50).toSeq: _*)
            ))
          }
        }
      }
    }
  }

}