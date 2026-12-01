package org.rknown.backend.data.operations.persistent

import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.{Folder, Graph, Id}
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.util.FutureOps.{FutureOption, NoData}
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.FolderOps
import org.rknown.backend.data.repository.index.GraphIndex
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 5. 8. 2020.
  */
class DefaultFolderOps private[operations](folder: Folder)(implicit ecs: ExecutionContexts, fulltext: Fulltext) extends FolderOps {

  def delete(): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    val res = for {
      folderId <- folder.futureId1
      workspaceId <- folder.workspace.extractFuture[Id.Name]
    } yield {
      for {
        graphNumber <- PersistentGraphRepository.getFolderGraphs(workspaceId, folderId).flatMap(_.toNumber.map(_.number))
        graphItem <- GraphIndex.get(graphNumber).map(_.value)
      } {
        val updatedGraphItem = graphItem.withRemovedFolder(folderId)
        GraphIndex.put(graphNumber, updatedGraphItem)
        PersistentGraphRepository.saveGraph(updatedGraphItem, Some(graphItem))
      }
      PersistentGraphRepository.deleteFolder(workspaceId, folderId)
      fulltext.deleteFolder(folderId, workspaceId)
    }
    res.flatten
  }

  private def addRemoveGraph(graph: Graph, remove: Boolean): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    val res = for {
      folderId <- FutureOption.opt(folder.optId1)
      graphNumber <- FutureOption.opt(graph.optId1.flatMap(_.toNumber.map(_.number)))
      graphItem <- FutureOption.opt(GraphIndex.get(graphNumber).map(_.value))
    } yield {
      val updatedGraphItem = if (remove) graphItem.withRemovedFolder(folderId) else graphItem.withAddedFolder(folderId)
      GraphIndex.put(graphNumber, updatedGraphItem)
      PersistentGraphRepository.saveGraph(updatedGraphItem, Some(graphItem))
      FutureOption.some(fulltext.updateGraph(updatedGraphItem))
    }
    res.flatten
  }

  def addGraph(graph: Graph): Future[NoData] = addRemoveGraph(graph, remove = false)

  def removeGraph(graph: Graph): Future[NoData] = addRemoveGraph(graph, remove = true)

}