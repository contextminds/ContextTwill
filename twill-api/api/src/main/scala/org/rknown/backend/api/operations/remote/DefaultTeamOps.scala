package org.rknown.backend.api.operations.remote

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.TeamOps
import org.rknown.backend.api.operations.remote.DefaultUserOps.testInvitationCode
import org.rknown.backend.api.utils.EmailTemplates.{NewWorkspaceMember, NewWorkspaceNoExistingMember}
import org.rknown.backend.core.email.Email._
import org.rknown.backend.core.http.util.GlobalTimeout.timeout
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.pekko.isTest
import org.rknown.backend.core.util.BasicFunctions
import org.rknown.backend.core.util.FutureOps._

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 28. 3. 2019.
  */
class DefaultTeamOps(team: Team)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services) extends TeamOps {

  def changeName(name: String): Future[NoData] = {
    (services.userNode ? msg.Team.ChangeName(team, name)).mapMsg[NoData]
  }

  def delete(): Future[NoData] = {
    (services.userNode ? msg.Team.Delete(team)).mapMsg[NoData]
  }

  def getMembers: Future[IndexedSeq[Team.Member.Detailed]] = {
    (services.userNode ? msg.Team.GetAllMembers(team)).mapMsg[IndexedSeq[Team.Member.Detailed]]
  }

  def addMembers(user: User, workspace: Workspace, users: Seq[Team.Member]): Future[NoData] = {
    val invitationCodes = users.iterator
      .map(_.user.email)
      .filterNot(_.isWildcard)
      .map(email => email -> (if (isTest) testInvitationCode(email) else BasicFunctions.randomString(32)))
      .toMap
    val res = (services.userNode ? msg.Team.AddMembers(team, users, invitationCodes)).mapMsg[Seq[Team.Member.Resolved]]
    res.flatMap { members =>
      val newUsers = members.filter(x => !x.exists && !x.user.email.isWildcard)
      val newMembers = members.filter(x => x.exists && !x.isMemberOfTheWorkspace && !x.user.email.isWildcard)

      Source(newUsers.toList)
        .mapAsync(3) { newUser =>
          val code = invitationCodes(newUser.user.email)
          val sendInvitation = (createdUser: User) => Future {
            NewWorkspaceNoExistingMember(
              workspace,
              user.email.email,
              code,
              createdUser.email.email
            ).sendEmail(Address.default, createdUser.email.email)
          }
          val invitation = if (newUser.newlyCreated) {
            sendInvitation(newUser.user)
          } else {
            (services.userNode ? msg.User.Create(newUser.user.email, "", None, Locale.default[Locale.Localization], Some(code)))
              .mapMsg[User]
              .flatMap(sendInvitation)
          }
          invitation.logFailed().recover(_ => ())
        }
        .runWith(Sink.ignore)
        .flatMap { _ => Future {
          for (newMember <- newMembers) {
            NewWorkspaceMember(
              workspace,
              user.email.email,
              newMember.user.email.email
            ).sendEmail(Address.default, newMember.user.email.email)
          }
          NoData
        }.logFailed().recover(_ => NoData)
      }
  }
  }

  def removeMembers(users: Seq[User]): Future[NoData] = {
    (services.userNode ? msg.Team.RemoveMembers(team, users)).mapMsg[NoData]
  }

}
