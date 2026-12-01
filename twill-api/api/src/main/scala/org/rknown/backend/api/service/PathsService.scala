package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.DataOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.utils.CustomMarshalling.relatedNodesSortByUnmarshaller
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.http.util.BasicDirectives.{attributes, namedPath}
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.data.{BoostingResource, RelatedNodesSortBy, Tag}
import org.rknown.backend.core.models.{Scope, User, Workspace}
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.rdf.Triple.StringTriple

import scala.collection.View
import scala.concurrent.duration._
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 12. 12. 2017.
  */
class PathsService(implicit userToDataOps: User => DataOps) {

  private def boostIt(x: Iterable[String], boost: Iterable[Double], defaultBoost: Double = 1.0): View[Boosted[String]] = x.view.zipAll(boost, "", defaultBoost).filter(_._1.nonEmpty).map(x => Boosted(x._1, x._2))

  private def filterObsoleteOptions(options: Iterable[String]): (Seq[String], Seq[Tag.Semantic]) = {
    val (validOptions, stags, _) = options.foldLeft((Vector.empty[String], List.empty[Tag.Semantic], Option.empty[String])) { case ((res, stags, lastOption), option) =>
      option match {
        case "-s" | "-c" | "-o" | "-r" => (res, stags, Some(option))
        case x if lastOption.contains("-r") && !x.startsWith("-") => x match {
          case "maps" | "mixed" => (res, Tag.Semantic.Map :: stags, None)
          case _ => (res, stags, None)
        }
        case x => (res :+ x, stags, Some(x))
      }
    }
    validOptions -> stags
  }

  val route: Route = namedPath("related-resources", "related-resources") {
    post {
      attributes[User].apply { user =>
        toStrictEntity(10 seconds) {
          formFields(
            "resource".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "limit".as[Int],
            "gr".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "or".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "boostResource".as[Double].*,
            "boostGr".as[Double].*,
            "boostOr".as[Double].*,
            "tag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "ntag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "options".vtrim.validate(CommonValidators.NonEmptyMaxLength(10)).*,
            "sort".vtrim.validate(CommonValidators.NonEmptyDefaultLength).as[RelatedNodesSortBy].*
          ) { (resource, limit, graphResources, otherResources, boostResource, boostGr, boostOr, types, notTypes, stypes, scopes, options, sort) =>
            val (validOptions, extractedStagsFromOptions) = filterObsoleteOptions(options)
            complete(user.relatedResources(
              boostIt(resource, boostResource).toList,
              (boostIt(graphResources, boostGr).map(BoostingResource(_, true)) ++ boostIt(otherResources, boostOr, 0.5).map(BoostingResource(_, !options.exists(_ == "-s")))).toList,
              (types.iterator.map(Tag.Simple) ++ stypes.iterator.map(Tag.Semantic(_)).concat(extractedStagsFromOptions)).toSet,
              notTypes.iterator.map(Tag.Simple).toSet,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSet,
              validOptions,
              sort.iterator.distinctBy(_.`type`).toSeq
            ))
          }
        }
      }
    }
  } ~ namedPath("graph-related-resources", "related-resources") {
    post {
      attributes[User].apply { user =>
        toStrictEntity(10 seconds) {
          formFields(
            "limit".as[Int],
            "gr".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "or".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "boostGr".as[Double].*,
            "boostOr".as[Double].*,
            "tag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "ntag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "options".vtrim.validate(CommonValidators.NonEmptyMaxLength(10)).*
          ) { (limit, graphResources, otherResources, boostGr, boostOr, types, notTypes, stypes, scopes, options) =>
            val (validOptions, extractedStagsFromOptions) = filterObsoleteOptions(options)
            complete(user.relatedResources(
              boostIt(graphResources, boostGr).toList,
              boostIt(otherResources, boostOr, 0.5).map(BoostingResource(_, !options.exists(_ == "-s"))).toList,
              (types.iterator.map(Tag.Simple) ++ stypes.iterator.map(Tag.Semantic(_)).concat(extractedStagsFromOptions)).toSet,
              notTypes.iterator.map(Tag.Simple).toSet,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSet,
              validOptions,
              Nil
            ))
          }
        }
      }
    }
  } ~ namedPath("related-types", "related-resources") {
    post {
      attributes[User].apply { user =>
        toStrictEntity(10 seconds) {
          formFields(
            "resource".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "gr".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "or".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "boostResource".as[Double].*,
            "boostGr".as[Double].*,
            "boostOr".as[Double].*,
            "limit".as[Int],
            "stag".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*,
            "options".vtrim.validate(CommonValidators.NonEmptyMaxLength(10)).*
          ) { (resources, graphResources, otherResources, boostResources, boostGr, boostOr, limit, stypes, scopes, options) =>
            val (validOptions, extractedStagsFromOptions) = filterObsoleteOptions(options)
            complete(user.relatedTags(
              boostIt(resources, boostResources).toList,
              (boostIt(graphResources, boostGr).map(BoostingResource(_, true)) ++ boostIt(otherResources, boostOr, 0.5).map(BoostingResource(_, !options.exists(_ == "-s")))).toList,
              stypes.iterator.map(Tag.Semantic(_)).concat(extractedStagsFromOptions).toSet,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSet,
              validOptions
            ))
          }
        }
      }
    }
  } ~ namedPath("direct-paths", "related-resources") {
    post {
      attributes[User].apply { user =>
        toStrictEntity(10 seconds) {
          formFields(
            "resource".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "exclude".as[StringTriple].*,
            "limit".as[Int],
            "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
          ) { (resources, exclude, limit, scopes) =>
            complete(user.directPaths(
              resources.toSeq,
              exclude.toSeq,
              limit,
              scopes.iterator.flatMap(Scope(_)).toSeq
            ))
          }
        }
      }
    }
  }

  def mergeResources(workspace: Option[Workspace]): Route = namedPath("merge-resources", "related-resources") {
    post {
      attributes[User].apply { user =>
        toStrictEntity(10 seconds) {
          formFields(
            "source".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)).*,
            "target".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNameLength + 400)),
            "newLabel".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?
          ) { (sources, target, newLabel) =>
            complete(user.mergeResources(workspace, sources.toSeq, target, newLabel))
          }
        }
      }
    }
  }

}
