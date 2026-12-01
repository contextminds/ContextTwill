package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.StatusCodes
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.{GraphOps, UserOps}
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.service.WorkspaceService._
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.BasicExceptions.StatusCodeException
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.validators.GraphValidators
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.util.Functor
import org.rknown.backend.core.validators.CommonValidators

import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
class GraphService(dataService: DataService,
                   filesService: FilesService,
                   graphChatService: GraphChatService)
                  (implicit ec: ExecutionContext,
                   userToUserOps: User => UserOps,
                   graphToGraphOps: Graph => GraphOps,
                   graphToFactoryOps: Graph.type => GraphOps.Factory) {

  val route: Route = namedPathPrefix("graphs", "graphs") {
    attributes[User].apply { user =>
      pathEnd {
        user.mustBeLogged {
          get {
            complete(user.getGraphs)
          } ~ post {
            toStrictEntity(10 seconds) {
              formFields(
                "name".vtrim.validate(CommonValidators.NonEmptyDefaultLength),
                "workspace".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?,
                "isPrivate".as[Boolean],
                "comment".vtrim.validate(CommonValidators.MaxLength(Constraints.maxDescriptionLength)),
                "tags".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
              ) { (name, workspace, isPrivate, comment, tags) =>
                val res = workspace match {
                  case Some(workspace) => user.getWorkspace(Id.Name(workspace)).flatMap {
                    case Some(wr) if wr.isMember => user.createGraph(Some(wr.workspace.id), name, isPrivate, linkSharing = false, comment, tags.toSet)
                    case _ => Future.failed(StatusCodeException(StatusCodes.Forbidden))
                  }
                  case None => user.createGraph(None, name, isPrivate, linkSharing = false, comment, tags.toSet)
                }
                complete(res)
              }
            }
          }
        }
      } ~ user.mustBeLogged {
        pathPrefix(Segment.map(id => if (id.length >= 32) Id.SharedName(id) else Id.Name(id))) { id =>
          user.mustBeLogged {
            exists[GraphWithRole](user.getGraph(id)) { graphWithRole: GraphWithRole =>
              val graph = graphWithRole.graph
              withAttributes(graph, graphWithRole.role).apply {
                pathEnd {
                  get {
                    complete(graphWithRole)
                  } ~ post {
                    user.mustBeMetadataEditor(graph) {
                      toStrictEntity(10 seconds) {
                        formFields(
                          "name".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?,
                          "isPrivate".as[Boolean].?,
                          "linkSharing".as[Boolean].?,
                          "newLinkSharingId".as[Boolean].?,
                          "viewers".as[GraphViewer].validate(GraphValidators.GraphViewerValidator).*,
                          "comment".vtrim.validate(CommonValidators.MaxLength(Constraints.maxDescriptionLength)).?,
                          "tags".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
                        ) { (name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags) =>
                          complete(graph.update(
                            name,
                            isPrivate,
                            linkSharing,
                            newLinkSharingId.getOrElse(false),
                            if (viewers.isEmpty) None else if (viewers.iterator.map(_.email.email).mkString.isEmpty) Some(IndexedSeq.empty) else Some(viewers.iterator.filter(_.email.email.nonEmpty).distinctBy(_.email.email).toIndexedSeq),
                            comment,
                            if (tags.isEmpty) None else if (tags.mkString.isEmpty) Some(Set.empty) else Some(tags.iterator.filter(_.nonEmpty).toSet)
                          ))
                        }
                      }
                    }
                  } ~ delete {
                    user.mustBeMetadataEditor(graph) {
                      withRequestTimeout(2 minutes) {
                        complete(graph.delete())
                      }
                    }
                  }
                } ~ path("viewers") {
                  user.mustBeMetadataEditor(graph) {
                    get {
                      complete(graph.getViewers)
                    }
                  }
                } ~ pathPrefix("folders") {
                  pathEnd {
                    get {
                      user.mustBeLogged {
                        complete(graph.getFolders(user))
                      }
                    }
                  }
                } ~ filesService.route ~ dataService.route ~ graphChatService.route
              }
            }
          }
        }
      } ~ path("copyHere") {
        post {
          user.mustBeLogged {
            withRequestTimeout(2 minutes) {
              formField("source".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*) { sources =>
                val sourcesIds = sources.iterator.map(Id.Name).toSet[Id]
                validate(sourcesIds.nonEmpty, "Sources must not be empty.") {
                  onSuccess(user.copyGraphs(sourcesIds, None)) { res =>
                    complete(res.iterator.flatMap(x => x._1.extract[Id.Name].map(_.name).zip(x._2.optId1.map(_.name))).toList)
                  }
                }
              }
            }
          }
        }
      }
    }
  } ~ namedPathPrefix("search-graphs", "graphs") {
    pathEnd {
      parameters("text".vtrim.validate(CommonValidators.NonEmptyDefaultLength), "limit".as[Int], "locale".vtrim.validate(CommonValidators.NonEmptyMaxLength(2)), "scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*) { (text, limit, locale, scopes) =>
        attributes[User].apply { user =>
          user.mustBeLogged {
            val fscopes = Functor(scopes.iterator.flatMap(Scope(_)).toSet).orElse(_.nonEmpty, Set[Scope](Scope.User))()
            val res = Graph.fulltext(user, text, Locale[Locale.Localization](locale), limit, fscopes)
            complete(res)
          }
        }
      }
    }
  }

  /**
    * ~ post {
    * user.mustBeOwner(graph) {
    * toStrictEntity(10 seconds) {
    * formField('tag.vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { tag =>
    * complete(ops[FolderOps].addGraphToFolder(user, graph, tag))
    * }
    * }
    * }
    * }
    * } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.NonEmptyDefaultLength).toOption)) { tag =>
    * delete {
    * complete(ops[FolderOps].removeFolderFromGraph(user, graph, tag))
    * }
    * }
    */

}
