package org.rknown.backend.user.operations.react

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.models.{Folder, Graph}
import org.rknown.backend.user.ElasticSearchWriter
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.FolderOps
import org.rknown.backend.user.operations.transitive.TransitiveFolderOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class ReactFolderOps(folder: Folder, folderOps: FolderOps)
                    (implicit ec: ExecutionContext,
                     system: ActorSystem[_],
                     requestor: ExclusiveRequestor[ElasticSearchWriter]) extends TransitiveFolderOps(folderOps) {

  override def addGraph(graph: Graph): Future[FutureOps.NoData] = {
    val r = folderOps.addGraph(graph)
    for {
      _ <- r
      graphName <- graph.futureId1
    } {
      folder.optId1.foreach(Fulltext.addGraphToFolder(graphName, _).logFailed())
    }
    r
  }

  override def removeGraph(graph: Graph): Future[FutureOps.NoData] = {
    val r = folderOps.removeGraph(graph)
    for {
      _ <- r
      graphName <- graph.futureId1
    } {
      folder.optId1.foreach(Fulltext.removeGraphFromFolder(graphName, _).logFailed())
    }
    r
  }

  override def delete(): Future[FutureOps.NoData] = {
    val r = folderOps.delete()
    for {
      _ <- r
      folderName <- folder.futureId1
    } {
      Fulltext.removeAllGraphsFromFolder(folderName).logFailed()
    }
    r
  }

}
