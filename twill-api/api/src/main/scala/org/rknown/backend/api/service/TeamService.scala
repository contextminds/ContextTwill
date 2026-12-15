package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport.{sprayJsonMarshaller, sprayJsonUnmarshaller}
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.{TeamOps, WorkspaceOps}
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.WorkspaceService._
import org.rknown.backend.core.email.{Email => EmailSender}
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models.Workspace.WorkspaceWithRole
import org.rknown.backend.core.models.{Id, Role, Team, User, Workspace}
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.{CommonValidators, Validator}

import scala.concurrent.duration._
import scala.language.postfixOps

/**
 * Created by Vaclav Zeman on 14. 8. 2017.
 */
class TeamService(implicit workspaceToWorkspaceOps: Workspace => WorkspaceOps,
                  teamToTeamOps: Team => TeamOps) {

  val route: Route = namedPathPrefix("teams", "teams") {
    attributes[User, Workspace, WorkspaceWithRole].apply { (user, workspace, workspaceWithRole) =>
      pathEnd {
        get {
          complete(workspace.getTeams(user))
        } ~ post {
          workspaceWithRole.mustBeOwner {
            toStrictEntity(10 seconds) {
              formField("name".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { name =>
                complete(workspace.createTeam(name))
              }
            }
          }
        }
      } ~ pathPrefix(Segment.map(id => workspace.getTeam(Id.Name(id), user))) {
        exists { team =>
          pathEnd {
            get {
              complete(team)
            } ~ post {
              workspaceWithRole.mustBeOwner {
                validate(!team.isPrimary, "The primary team is immutable.") {
                  toStrictEntity(10 seconds) {
                    formField("name".vtrim.validate(CommonValidators.NonEmptyDefaultLength)) { name =>
                      complete(team.changeName(name))
                    }
                  }
                }
              }
            } ~ delete {
              workspaceWithRole.mustBeOwner {
                validate(!team.isPrimary, "The primary team is immutable.") {
                  complete(team.delete())
                }
              }
            }
          } ~ pathPrefix("members") {
            pathEnd {
              get {
                onSuccess(team.getMembers) { members =>
                  // A first-login code lets its holder log in as the invited user. With email enabled the code goes
                  // only to the invited address; without it, workspace owners and admins pass the link on.
                  val showCodes = !EmailSender.enabled && workspaceWithRole.role >= Role.Admin
                  complete(if (showCodes) members else members.map(_.copy(firstLoginCode = None)))
                }
              } ~ post {
                toStrictEntity(10 seconds) {
                  formFields(
                    "email".vtrim.validate(CommonValidators.EmailValidator),
                    "editor".as[Boolean]) { (email, editor) =>
                    complete(team.addMembers(user, workspace, List(Team.Member.Simple(User(email), editor))))
                  } ~ entity(as[Seq[String]]) { members =>
                    complete(team.addMembers(user, workspace, members.flatMap(email => Validator.validate(email.trim)(CommonValidators.EmailValidator).toOption).map(email => Team.Member.Simple(User(email), isEditor = false))))
                  }
                }
              }
            } ~ path(Segment.flatMap(x => Validator.validate(x.trim)(CommonValidators.EmailValidator).toOption)) { email =>
              delete {
                complete(team.removeMembers(List(User(email))))
              }
            }
          }
        }
      }
    }
  }

}
