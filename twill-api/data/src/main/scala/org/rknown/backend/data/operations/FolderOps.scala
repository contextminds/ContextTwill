package org.rknown.backend.data.operations

import org.rknown.backend.core.models.Graph
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 5. 8. 2020.
  */
trait FolderOps {

  def addGraph(graph: Graph): Future[NoData]

  def removeGraph(graph: Graph): Future[NoData]

  def delete(): Future[NoData]

}