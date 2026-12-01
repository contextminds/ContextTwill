package org.rknown.backend.data.operations.persistent

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.Workspace
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.WorkspaceOps
import org.rknown.backend.data.repository.index.GraphIndex
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 5. 8. 2020.
  */
class DefaultWorkspaceOps private[operations](workspace: Workspace)(implicit ecs: ExecutionContexts, fulltext: Fulltext, system: ActorSystem[_]) extends WorkspaceOps {

  def delete(): Future[FutureOps.NoData] = {
    val workspaceName = workspace.fixedId.toName
    for {
      graphNumber <- PersistentGraphRepository.getWorkspaceGraphs(workspaceName).flatMap(_.toNumber.map(_.number))
      graphItem <- GraphIndex.get(graphNumber).map(_.value)
    } {
      val updatedGraphItem = graphItem.withoutWorkspace
      GraphIndex.put(graphNumber, updatedGraphItem)
      PersistentGraphRepository.saveGraph(updatedGraphItem, Some(graphItem))
    }
    val folders = PersistentGraphRepository.getWorkspaceFolders(workspaceName).toList
    PersistentGraphRepository.deleteWorkspace(workspaceName)
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    Source(folders)
      .mapAsync(1)(folder => fulltext.deleteFolder(folder, workspaceName))
      .run()
      .flatMap(_ => fulltext.deleteWorkspace(workspaceName))
  }

}