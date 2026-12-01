package org.rknown.backend.user

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.ActorHub
import org.rknown.backend.core.http.client.ExclusiveConnectionPool
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.actor.ProxyService
import org.rknown.backend.core.node.{MemberType, Msg, TypedMember, msg}
import org.rknown.backend.core.util.FutureOps._
import org.rknown.backend.user.actor.UsersCache.UserCache
import org.rknown.backend.user.actor.UsersCache
import org.rknown.backend.user.operations.OpsBuilder._
import org.rknown.backend.user.operations.persistence.UserPersistenceProviderAccess

import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 22. 11. 2017.
  */
class MainService(val selfNode: TypedMember[MemberType.User.type],
                  usersCache: ActorHub[UsersCache.Key, User, UserCache.Request],
                  elasticSearchReader: ExclusiveConnectionPool[ElasticSearchReader],
                  persistenceProviders: UserPersistenceProviderAccess)
                 (implicit actorSystem: ActorSystem[_],
                  ec: ExecutionContext,
                  elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter]) extends ProxyService[MemberType.User.type] {

  private implicit val timeout: Timeout = 10 seconds

  private def updateUserPermissionsWithEmails[T](res: Future[T], emails: Email*): Future[T] = {
    res.foreach(_ => emails.foreach(email => usersCache.get(Left(email)).foreach(_.foreach(_ ! UsersCache.UserCache.Request.UpdatePermissions))))
    res
  }

  private def updateUserPermissionsWithIds[T](res: Future[T], ids: Id.Name*): Future[T] = {
    res.foreach(_ => ids.foreach(id => usersCache.get(Right(id)).foreach(_.foreach(_ ! UsersCache.UserCache.Request.UpdatePermissions))))
    res
  }

  val receiveNodeRequest: PartialFunction[Msg, Future[Any]] = {
    case msg.User.GetOne(id, password) =>
      persistenceProviders.use { implicit persistenceProvider =>
        User.getUser(id, password)
      }
    case msg.User.GetPermissions(user, fromCache) =>
      if (fromCache) {
        for {
          userCache <- usersCache.getOrCreate(user)
          permissions <- userCache ? UsersCache.UserCache.Request.GetPermissions
        } yield {
          permissions
        }
      } else {
        persistenceProviders.use(implicit persistenceProvider => user.getPermissions)
      }
    case msg.User.Create(email, nick, password, locale, firstLoginCode) =>
      persistenceProviders.use { implicit persistenceProvider =>
        User.register(email, nick, password, locale, firstLoginCode)
      }
    case msg.User.Update(user, nick, password, locale) =>
      persistenceProviders.use(implicit persistenceProvider =>
        Future.sequence(
          List(nick.zipAll(locale, user.nick, user.locale.getOrElse(Locale.default[Locale.Localization])).map(x => user.update(x._1, x._2)).headOption, password.map(user.changePassword(_))).flatten
        ).map(_ => NoData)
      )
    case msg.User.DeleteFirstLoginCode(user) =>
      persistenceProviders.use(implicit persistenceProvider => user.deleteFirstLoginCode())
    case msg.User.GetByFirstLoginCode(email, code) =>
      persistenceProviders.use { implicit persistenceProvider =>
        User.getUserByFirstLoginCode(email, code)
      }
    case msg.User.GetWorkspaceSecondaryOwners(workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getSecondaryOwners)
    case msg.User.Delete(user) =>
      persistenceProviders.use(implicit persistenceProvider => user.delete())
    case msg.User.PutSubUsers(user, emails) =>
      persistenceProviders.use(implicit persistenceProvider => user.putSubUsers(emails))
    case msg.User.GetSubUsers(user) =>
      persistenceProviders.use(implicit persistenceProvider => user.getSubUsers)
    case msg.Graph.GetOne(user, graph) =>
      persistenceProviders.use(implicit persistenceProvider => user.getGraph(graph))
    case msg.Graph.GetAllInFolder(user, folder) =>
      persistenceProviders.use(implicit persistenceProvider => folder.getGraphs(Some(user)))
    case msg.Graph.GetAll(user) =>
      persistenceProviders.use(implicit persistenceProvider => user.getGraphs)
    case msg.Graph.GetAllForWorkspace(user, workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getGraphs(user))
    case msg.Graph.GetViewers(graph) =>
      persistenceProviders.use(implicit persistenceProvider => graph.getViewers)
    case msg.Graph.Fulltext(text, _, limit, user, scopes, fromCache) =>
      elasticSearchReader.useExclusiveRequestor { implicit er1 =>
        user match {
          case Some(user) =>
            if (fromCache) {
              for {
                userCache <- usersCache.getOrCreate(user)
                permissions <- userCache ? UsersCache.UserCache.Request.GetPermissions
                result <- fulltextOps.searchAll(text, limit, user, permissions, scopes)
              } yield {
                result
              }
            } else {
              persistenceProviders.use(implicit persistenceProvider => user.getPermissions.flatMap(permissions => fulltextOps.searchAll(text, limit, user, permissions, scopes)))
            }
          case None => fulltextOps.searchPublic(text, limit)
        }
      }
    case msg.Graph.Create(user, workspace, name, isPrivate, linkSharing, comment, tags) =>
      persistenceProviders.use(implicit persistenceProvider => user.createGraph(workspace, name, isPrivate, linkSharing, comment, tags))
    case msg.Graph.Delete(graph) =>
      persistenceProviders.use(implicit persistenceProvider => graph.delete())
    case msg.Graph.Update(graph, name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes) =>
      persistenceProviders.use(implicit persistenceProvider => graph.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes))
    case msg.Graph.TransferOwnership(graph, user) =>
      persistenceProviders.use(implicit persistenceProvider => graph.transferOwnership(user))
    case msg.Graph.CopyTo(user, graphs, target) =>
      persistenceProviders.use(implicit persistenceProvider => user.copyGraphsTo(graphs, target))
    case msg.Workspace.GetOne(Some(user), id) =>
      persistenceProviders.use(implicit persistenceProvider => user.getWorkspace(id))
    case msg.Workspace.GetOne(None, id) =>
      persistenceProviders.use(implicit persistenceProvider => Workspace.getWorkspace(id))
    case msg.Workspace.GetFolderViewers(folder) =>
      persistenceProviders.use(implicit persistenceProvider => folder.getViewers)
    case msg.Workspace.AddSecondaryOwner(workspace, email, firstLoginCode) =>
      updateUserPermissionsWithEmails(
        persistenceProviders.use(implicit persistenceProvider => workspace.addSecondaryOwner(email, firstLoginCode)),
        email
      )
    case msg.Workspace.RemoveSecondaryOwner(workspace, email) =>
      persistenceProviders.use(implicit persistenceProvider => {
        val result: Future[NoData] = for {
          user <- FutureOption(User.getUser(Id.Email(email), None))
          x <- FutureOption.some(workspace.removeSecondaryOwner(user))
        } yield {
          updateUserPermissionsWithEmails(Future.successful(x), user.email)
          x
        }
        result
      })
    case msg.Workspace.Create(user, name) =>
      updateUserPermissionsWithEmails(persistenceProviders.use(implicit persistenceProvider => user.createWorkspace(name)), user.email)
    case msg.Workspace.Delete(workspace) =>
      val res = persistenceProviders.use(implicit persistenceProvider => workspace.delete())
      workspace.owner.extract[Id.Name].map(updateUserPermissionsWithIds(res, _)).getOrElse(res)
    case msg.Workspace.GetAllByUser(user) =>
      persistenceProviders.use(implicit persistenceProvider => user.getWorkspaces)
    case msg.Workspace.TransferOwnership(workspace, owner) =>
      val res = persistenceProviders.use(implicit persistenceProvider => workspace.transferOwnership(owner))
      val withPreviousOwnerInvalidation = workspace.owner.extract[Id.Name].map(updateUserPermissionsWithIds(res, _)).getOrElse(res)
      updateUserPermissionsWithEmails(withPreviousOwnerInvalidation, owner.email)
    case msg.Workspace.ChangeName(workspace, name) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.changeName(name))
    case msg.Workspace.GetTeamsFolders(workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getTeamsFolders)
    case msg.Team.GetOne(user, workspace, id) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getTeam(id, Some(user)))
    case msg.Team.GetTeamsOfFolder(user, folder) =>
      persistenceProviders.use(implicit persistenceProvider => folder.getTeams(Some(user)))
    case msg.Team.GetWorkspaceTeams(user, workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getTeams(Some(user)))
    case msg.Team.GetAllMembers(team) =>
      persistenceProviders.use(implicit persistenceProvider => team.getMembers)
    case msg.Team.AddMembers(team, users, invitationCodes) =>
      persistenceProviders.use(implicit persistenceProvider => updateUserPermissionsWithEmails(team.addMembers(users, invitationCodes), users.map(_.user.email): _*))
    case msg.Team.RemoveMembers(team, users) =>
      persistenceProviders.use(implicit persistenceProvider => updateUserPermissionsWithEmails(team.removeMembers(users), users.map(_.email): _*))
    case msg.Team.Create(workspace, name) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.createTeam(name, false))
    case msg.Team.Delete(team) =>
      persistenceProviders.use(implicit persistenceProvider => team.delete())
    case msg.Team.ChangeName(team, name) =>
      persistenceProviders.use(implicit persistenceProvider => team.changeName(name))
    case msg.Folder.GetOne(user, workspace, id) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getFolder(id, user))
    case msg.Folder.GetGraphFolders(user, graph) =>
      persistenceProviders.use(implicit persistenceProvider => graph.getFolders(Some(user)))
    case msg.Folder.GetWorkspaceFolders(user, workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getFolders(Some(user)))
    case msg.Folder.GetWorkspaceSharedFolders(workspace) =>
      persistenceProviders.use(implicit persistenceProvider => workspace.getSharedFolders)
    case msg.Folder.AddGraphToFolder(graph, tag) =>
      persistenceProviders.use(implicit persistenceProvider => tag.addGraph(graph))
    case msg.Folder.RemoveGraphFromFolder(graph, tag) =>
      persistenceProviders.use(implicit persistenceProvider => tag.removeGraph(graph))
    case msg.Folder.Delete(tag) =>
      persistenceProviders.use(implicit persistenceProvider => tag.delete())
    case msg.Folder.AddTeamToFolder(tag, team, rights) =>
      persistenceProviders.use(implicit persistenceProvider => tag.addTeam(team, rights))
    case msg.Folder.RemoveTeamFromFolder(tag, team) =>
      persistenceProviders.use(implicit persistenceProvider => tag.removeTeam(team))
    case msg.Folder.AddViewer(tag, organization) =>
      persistenceProviders.use(implicit persistenceProvider => tag.addViewer(organization))
    case msg.Folder.RemoveViewer(tag, organization) =>
      persistenceProviders.use(implicit persistenceProvider => tag.removeViewer(organization))
    case msg.Folder.Create(organization, name, parent) =>
      persistenceProviders.use(implicit persistenceProvider => organization.createFolder(name, parent))
    case msg.Folder.Update(tag, name, parent) =>
      persistenceProviders.use(implicit persistenceProvider =>
        Future.sequence(
          List(name.map(tag.changeName(_)), parent.map(tag.changeParent(_))).flatten
        ).map(_ => NoData)
      )
    case msg.KnowledgeBase.Create(owner, name, isPrivate) =>
      persistenceProviders.use(implicit persistenceProvider => KnowledgeBase.createKnowledgeBase(owner, name, isPrivate))
    case msg.KnowledgeBase.Update(kb, name, isPrivate) =>
      persistenceProviders.use(implicit persistenceProvider => kb.update(name, isPrivate))
    case msg.KnowledgeBase.Delete(kb) =>
      persistenceProviders.use(implicit persistenceProvider => kb.delete())
    case msg.KnowledgeBase.GetAll(ow) =>
      persistenceProviders.use(implicit persistenceProvider => ow.fold(_.getKnowledgeBases, _.getKnowledgeBases))
    case msg.KnowledgeBase.GetOne(kb, owner) =>
      persistenceProviders.use(implicit persistenceProvider => KnowledgeBase.getKnowledgeBase(kb, owner.flatMap(_.left.toOption), owner.flatMap(_.toOption)))
    case Msg.Update =>
      persistenceProviders.update
  }

}
