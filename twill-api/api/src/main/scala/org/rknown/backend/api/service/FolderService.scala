package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport.sprayJsonMarshaller
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations._
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.WorkspaceService._
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.Workspace.WorkspaceWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.{CommonValidators, Validator}
import spray.json.JsString

import scala.concurrent.duration._
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
class FolderService(implicit workspaceToWorkspaceOps: Workspace => WorkspaceOps,
                    userToUserOps: User => UserOps,
                    workspaceToFactoryOps: Workspace.type => WorkspaceOps.Factory,
                    folderToFolderOps: Folder => FolderOps) {

  val route: Route = namedPathPrefix("folders", "folders") {
    attributes[User, Workspace, WorkspaceWithRole].apply { (user, workspace, workspaceWithRole) =>
      pathEnd {
        get {
          complete(workspace.getFolders(user))
        } ~ post {
          workspaceWithRole.mustBeOwner {
            toStrictEntity(10 seconds) {
              formFields(
                "name".vtrim.validate(CommonValidators.NonEmptyDefaultLength),
                "parent".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?
              ) { (name, parent) =>
                parent match {
                  case Some(parent) => exists(workspace.getFolder(Id.Name(parent), user)) { case (parent, _) =>
                    complete(workspace.createFolder(name, Some(parent)))
                  }
                  case None => complete(workspace.createFolder(name, None))
                }
              }
            }
          }
        }
      } ~ pathPrefix(Segment.map(id => workspace.getFolder(Id.Name(id), user))) {
        exists(_) { case (folder, permissionLevels) =>
          authorize(permissionLevels(PermissionLevel.CanRead)) {
            pathEnd {
              get {
                complete(folder -> permissionLevels)
              } ~ workspaceWithRole.mustBeOwner {
                post {
                  toStrictEntity(10 seconds) {
                    formFields(
                      "name".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?,
                      "parent".vtrim.?
                    ) { (name, parent) =>
                      parent.map(x => if (x.nonEmpty) Some(Id.Name(x)) else None) match {
                        case Some(Some(parent)) => exists(workspace.getFolder(parent, user)) { case (parent, _) =>
                          complete(folder.update(name, Some(Some(parent))))
                        }
                        case Some(None) => complete(folder.update(name, Some(None)))
                        case None => complete(folder.update(name, None))
                      }
                    }
                  }
                } ~ delete {
                  complete(folder.delete())
                }
              }
            } ~ pathPrefix("graphs") {
              pathEnd {
                get {
                  complete(folder.getGraphs(user))
                } ~ post {
                  authorize(permissionLevels(PermissionLevel.CanAdd)) {
                    toStrictEntity(10 seconds) {
                      formField("graph".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { graph =>
                        exists(user.getGraph(Id.Name(graph))) { graphWithRole =>
                          val graph = graphWithRole.graph
                          validate(graph.workspace.exists(_.hasSameIdAs(workspace.id)), "The graph does not belong to the workspace.") {
                            complete(folder.addGraph(graph))
                          }
                        }
                      }
                    }
                  }
                }
              } ~ path("copyHere") {
                post {
                  authorize(permissionLevels(PermissionLevel.CanAdd)) {
                    withRequestTimeout(2 minutes) {
                      formField("source".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*) { sources =>
                        val sourcesIds = sources.iterator.map(Id.Name).toSet[Id]
                        validate(sourcesIds.nonEmpty, "Sources must not be empty.") {
                          onSuccess(user.copyGraphs(sourcesIds, Some(Right(folder)))) { res =>
                            complete(res.iterator.flatMap(x => x._1.extract[Id.Name].map(_.name).zip(x._2.optId1.map(_.name))).toList)
                          }
                        }
                      }
                    }
                  }
                }
              } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.NonEmptyDefaultLength).toOption)) { graph =>
                delete {
                  exists(user.getGraph(Id.Name(graph))) { graphWithRole =>
                    val graph = graphWithRole.graph
                    authorize(permissionLevels(PermissionLevel.CanRemove) || user.id.hasSameIdAs(graph.user)) {
                      complete(folder.removeGraph(graph))
                    }
                  }
                }
              }
            } ~ pathPrefix("viewers") {
              workspaceWithRole.mustBeOwner {
                pathEnd {
                  get {
                    complete(folder.getViewers)
                  } ~ post {
                    toStrictEntity(10 seconds) {
                      formField("workspace".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { org2 =>
                        exists(Workspace.getWorkspace(Id.Name(org2))) { workspace =>
                          complete(folder.addViewer(workspace))
                        }
                      }
                    }
                  }
                } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.NonEmptyDefaultLength).toOption)) { org2 =>
                  delete {
                    exists(Workspace.getWorkspace(Id.Name(org2))) { workspace =>
                      complete(folder.removeViewer(workspace))
                    }
                  }
                }
              }
            } ~ pathPrefix("teams") {
              pathEnd {
                get {
                  complete(folder.getTeams(user))
                } ~ post {
                  workspaceWithRole.mustBeOwner {
                    toStrictEntity(10 seconds) {
                      formFields(
                        "team".vtrim.validate(CommonValidators.NonEmptyDefaultLength),
                        "permissionLevel".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*
                      ) { (team, permissionLevels) =>
                        exists(workspace.getTeam(Id.Name(team), user)) { team =>
                          complete(folder.addTeam(team, permissionLevels.map(JsString(_).convertTo[PermissionLevel]).toSet))
                        }
                      }
                    }
                  }
                }
              } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.NonEmptyDefaultLength).toOption)) { team =>
                workspaceWithRole.mustBeOwner {
                  delete {
                    exists(workspace.getTeam(Id.Name(team), user)) { team =>
                      complete(folder.removeTeam(team))
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  } ~ namedPathPrefix("shared-folders", "folders") {
    attributes[Workspace, WorkspaceWithRole].apply { (workspace, workspaceWithRole) =>
      workspaceWithRole.mustBeOwner {
        pathEnd {
          get {
            complete(workspace.getSharedFolders)
          }
        }
      }
    }
  }


}