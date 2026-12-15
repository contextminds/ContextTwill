package org.rknown.backend.api.service

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.{Directive0, Route}
import org.rknown.backend.api.operations.{UserOps, WorkspaceOps}
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.service.WorkspaceService._
import org.rknown.backend.api.utils.CustomDirectives.{completeWithFuture, ifMatchEtagHeader}
import org.rknown.backend.api.utils.{Files, ProtectedOperations}
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.Workspace.WorkspaceWithRole
import org.rknown.backend.core.models.{Id, Role, User, Workspace}
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.{CommonValidators, Validator}
import spray.json.JsValue

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
class WorkspaceService(teamService: TeamService, folderService: FolderService, pathsService: PathsService)(implicit ec: ExecutionContext,
                                                                               system: ActorSystem[_],
                                                                               userToUserOps: User => UserOps,
                                                                               userToFactoryOps: User.type => UserOps.Factory,
                                                                               workspaceToWorkspaceOps: Workspace => WorkspaceOps) {

  val route: Route = namedPathPrefix("workspace", "workspace") {
    attributes[User].apply { user =>
      user.mustBeLogged {
        pathEnd {
          post {
            toStrictEntity(10 seconds) {
              formFields("name".vtrim.validate(CommonValidators.NonEmptyDefaultLength), "masterKey".?) { (name, masterKey) =>
                authorize(ProtectedOperations.configured.allowsWorkspaceCreation(masterKey)) {
                  complete(user.createWorkspace(name))
                }
              }
            }
          } ~ get {
            complete(user.getWorkspaces)
          }
        } ~ pathPrefix(Segment.map(id => user.getWorkspace(Id.Name(id)))) {
          exists(_) { case wr@WorkspaceWithRole(workspace, _) =>
            withAttributes(workspace, wr).apply {
              pathEnd {
                get {
                  complete(wr)
                } ~ post {
                  wr.mustBePrimaryOwner() {
                    toStrictEntity(10 seconds) {
                      formField("name".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { name =>
                        complete(workspace.changeName(name))
                      }
                    }
                  }
                } ~ delete {
                  wr.mustBePrimaryOwner() {
                    withRequestTimeout(3 minutes) {
                      completeWithFuture(workspace.delete())
                    }
                  }
                }
              } ~ path("settings") {
                get {
                  Files.downloadRoute(_ => workspace.getSettings, None, withRanges = false)
                } ~ put {
                  wr.mustBeOwner {
                    ifMatchEtagHeader { etag =>
                      entity(as[JsValue]) { data =>
                        complete(workspace.putSettings(data, etag))
                      }
                    }
                  }
                }
              } ~ pathPrefix("graphs") {
                pathEnd {
                  get {
                    complete(workspace.getGraphs(Some(user)))
                  }
                } ~ path("copyHere") {
                  post {
                    withRequestTimeout(2 minutes) {
                      formField("source".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*) { sources =>
                        val sourcesIds = sources.iterator.map(Id.Name).toSet[Id]
                        validate(sourcesIds.nonEmpty, "Sources must not be empty.") {
                          onSuccess(user.copyGraphs(sourcesIds, Some(Left(workspace)))) { res =>
                            complete(res.iterator.flatMap(x => x._1.extract[Id.Name].map(_.name).zip(x._2.optId1.map(_.name))).toList)
                          }
                        }
                      }
                    }
                  }
                }
              } ~ path("transfer-ownership") {
                wr.mustBePrimaryOwner() {
                  post {
                    toStrictEntity(10 seconds) {
                      formField("user".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { user =>
                        exists(User.getUserById(Id.Email(user))) { user =>
                          complete(workspace.transferOwnership(user))
                        }
                      }
                    }
                  }
                }
              } ~ pathPrefix("secondary-owners") {
                wr.mustBeOwner {
                  pathEnd {
                    get {
                      complete(workspace.getSecondaryOwners)
                    } ~ post {
                      toStrictEntity(10 seconds) {
                        formField("user".vtrim.validate(CommonValidators.EmailValidator)) { email =>
                          complete(workspace.addSecondaryOwner(user, email))
                        }
                      }
                    }
                  } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.EmailValidator).toOption)) { email =>
                    delete {
                      complete(workspace.removeSecondaryOwner(email))
                    }
                  }
                }
              } ~ teamService.route ~ folderService.route ~ pathsService.mergeResources(Some(workspace))
            }
          }
        }
      }
    }
  }

}

object WorkspaceService {

  implicit class PimpedWorkspaceWithRole(val workspaceWithRole: WorkspaceWithRole) extends AnyVal {
    def mustBePrimaryOwner(): Directive0 = authorize(workspaceWithRole.role == Role.Owner)

    def mustBePrimaryOwner(user: User): Directive0 = authorize(workspaceWithRole.workspace.owner.hasSameIdAs(user.id))

    def mustBeOwner: Directive0 = authorize(workspaceWithRole.role >= Role.Admin)

    def mustBeMember: Directive0 = authorize(isMember)

    def isMember: Boolean = workspaceWithRole.role >= Role.Member
  }

}
