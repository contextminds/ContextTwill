package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.DataOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.utils.CustomMarshalling.{fulltextSortByUnmarshaller, singleStatusFilterUnmarshaller, timestampFilterUnmarshaller}
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.http.util.BasicDirectives.{attributes, namedPathPrefix}
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.data.StatusFilter.SingleStatusFilter
import org.rknown.backend.core.models.data.{FulltextSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.{Locale, Scope, User}
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.CommonValidators

import scala.concurrent.duration.DurationInt
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 17. 11. 2017.
  */
class ResourceService(implicit userToDataOps: User => DataOps) {

  private def describeResources(user: User, resources: Iterable[String], scopes: Iterable[String]) = {
    complete(user.describeResource(resources.toSeq, scopes.iterator.flatMap(Scope(_)).toSet))
  }

  val route: Route = namedPathPrefix("resources", "resources") {
    attributes[User].apply { user =>
      pathEnd {
        get {
          parameters(
            "uri".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 100)).*,
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
          ) { (resources, scopes) =>
            describeResources(user, resources, scopes)
          }
        } ~ post {
          toStrictEntity(10 seconds) {
            formFields(
              "uri".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 100)).*,
              "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
            ) { (resources, scopes) =>
              describeResources(user, resources, scopes)
            }
          }
        }
      } ~ namedPathPrefix("fulltext", "fulltext") {
        pathEnd {
          parameters(
            "text".vtrim.validate(CommonValidators.DefaultMaxLength()),
            "limit".as[Int],
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "tag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "ntag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "timestamp".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[TimestampFilter].*,
            "status".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[SingleStatusFilter].*,
            "sort".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[FulltextSortBy].*
          ) { (text, limit, scopes, tags, notTags, stags, timestampFilter, statusFilter, sort) =>
            complete(user.fulltext(
              text,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSet,
              (tags.iterator.take(50).map(Tag.Simple) ++ stags.iterator.map(Tag.Semantic(_))).toSet,
              notTags.iterator.take(50).map(Tag.Simple).toSet,
              timestampFilter.iterator.take(2).toSet,
              StatusFilter(statusFilter.iterator.take(50).toSeq: _*),
              sort.iterator.distinctBy(_.`type`).toSeq
            ))
          }
        } ~ path("related-types") {
          parameters(
            "text".vtrim.validate(CommonValidators.DefaultMaxLength()),
            "limit".as[Int],
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
          ) { (text, limit, scopes, stags) =>
            complete(user.fulltextRelatedTags(text, limit, scopes.iterator.flatMap(Scope(_)).toSet, stags.iterator.take(50).map(Tag.Semantic(_)).toSet))
          }
        }
      }
    }
  }

}