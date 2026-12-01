package org.rknown.backend.data.operations

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.Materializer
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.{Folder, Graph, Workspace}
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.data.ElasticSearchReader
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.persistent._
import org.rknown.backend.data.operations.validation.{ValidationDescribeOps, ValidationFulltextOps, ValidationGraphOps, ValidationPathsOps}
import org.rknown.backend.data.repository.index.{DirectRelationIndex, GraphResourcesIndex, ResourceIndex}

import scala.concurrent.ExecutionContext
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
object OpsBuilder {

  implicit def graphOps(graph: Graph)(implicit ecs: ExecutionContexts, fulltext: Fulltext, resourceIndex: ResourceIndex): GraphOps = {
    new ValidationGraphOps(graph, new DefaultGraphOps(graph))
  }

  implicit def workspaceOps(workspace: Workspace)(implicit ecs: ExecutionContexts, fulltext: Fulltext, system: ActorSystem[_]): WorkspaceOps = {
    new DefaultWorkspaceOps(workspace)
  }

  implicit def folderOps(folder: Folder)(implicit ecs: ExecutionContexts, fulltext: Fulltext): FolderOps = {
    new DefaultFolderOps(folder)
  }

  implicit def graphToFactoryOps(graph: Graph.type)(implicit ecs: ExecutionContexts, fulltext: Fulltext, resourceIndex: ResourceIndex): GraphOps.Factory = {
    new DefaultGraphOps.Factory
  }

  def describeOps(implicit ec: ExecutionContext, resourceIndex: ResourceIndex, materializer: Materializer): DescribeOps = {
    new ValidationDescribeOps(new DefaultDescribeOps)
  }

  def fulltextOps(implicit ec: ExecutionContext, fulltext: Fulltext, er: ExclusiveRequestor[ElasticSearchReader]): FulltextOps = {
    new ValidationFulltextOps(new DefaultFulltextOps)
  }

  def pathsOps(implicit ec: ExecutionContext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, directRelationIndex: DirectRelationIndex, fulltext: Fulltext, materializer: Materializer): PathsOps = {
    new ValidationPathsOps(new DefaultPathsOps)
  }

  def updateOps(implicit ec: ExecutionContext, system: ActorSystem[_], ecs: ExecutionContexts, fulltext: Fulltext): UpdateOps = {
    new DefaultUpdateOps()
  }

}