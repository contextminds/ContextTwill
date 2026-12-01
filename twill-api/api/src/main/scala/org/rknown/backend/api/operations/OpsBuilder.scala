package org.rknown.backend.api.operations

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.api.models.{Actors, Services}
import org.rknown.backend.api.operations.remote._
import org.rknown.backend.api.operations.sla._
import org.rknown.backend.core.models._

import scala.concurrent.ExecutionContext
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 21. 11. 2017.
  */
object OpsBuilder {

  //Basic ops

  implicit def userToUserOps(user: User)(implicit system: ActorSystem[_], ec: ExecutionContext, actors: Actors, services: Services): UserOps = {
    new SlaUserOps(user, new DefaultUserOps(user))
  }

  implicit def graphToGraphOps(graph: Graph)(implicit system: ActorSystem[_], ec: ExecutionContext, actors: Actors, services: Services): GraphOps = {
    new SlaGraphOps(graph, new DefaultGraphOps(graph))
  }

  implicit def graphChatSessionToGraphChatSessionOps(graphChatSession: GraphChatSession)(implicit ec: ExecutionContext, services: Services): GraphChatSessionOps = {
    new SlaGraphChatSessionsOps(graphChatSession, new DefaultGraphChatSessionOps(graphChatSession))
  }

  implicit def userToDataOps(user: User)(implicit system: ActorSystem[_], ec: ExecutionContext, actors: Actors, services: Services): DataOps = {
    new SlaDataOps(user, new DefaultDataOps(user))
  }

  implicit def workspaceToWorkspaceOps(workspace: Workspace)(implicit system: ActorSystem[_], ec: ExecutionContext, actors: Actors, services: Services): WorkspaceOps = {
    new SlaWorkspaceOps(workspace, new DefaultWorkspaceOps(workspace))
  }

  implicit def teamToTeamOps(team: Team)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services): TeamOps = {
    new SlaTeamOps(new DefaultTeamOps(team))
  }

  implicit def folderToFolderOps(folder: Folder)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services): FolderOps = {
    new DefaultFolderOps(folder)
  }

  implicit def stringToStringOps(text: String)(implicit ec: ExecutionContext, system: ActorSystem[_], actors: Actors, services: Services): StringOps = {
    new SlaStringOps(new DefaultStringOps(text))
  }

  //Factory ops

  implicit def userToFactoryOps(user: User.type)(implicit system: ActorSystem[_], ec: ExecutionContext, actors: Actors, services: Services): UserOps.Factory = {
    new SlaUserOps.Factory(new DefaultUserOps.Factory)
  }

  implicit def graphToFactoryOps(graph: Graph.type)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services): GraphOps.Factory = {
    new DefaultGraphOps.Factory
  }

  implicit def workspaceToFactoryOps(workspace: Workspace.type)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services): WorkspaceOps.Factory = {
    new DefaultWorkspaceOps.Factory
  }
}