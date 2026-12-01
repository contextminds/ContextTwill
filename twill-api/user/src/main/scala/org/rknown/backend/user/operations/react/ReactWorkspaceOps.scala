package org.rknown.backend.user.operations.react

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.Workspace
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.ElasticSearchWriter
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.WorkspaceOps
import org.rknown.backend.user.operations.transitive.TransitiveWorkspaceOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ReactWorkspaceOps(workspace: Workspace, protected val workspaceOps: WorkspaceOps)
                       (implicit ec: ExecutionContext,
                        system: ActorSystem[_],
                        requestor: ExclusiveRequestor[ElasticSearchWriter]) extends TransitiveWorkspaceOps(workspaceOps) {

  override def delete(): Future[FutureOps.NoData] = {
    workspace.optId1 match {
      case Some(workspaceId) => Fulltext.deleteAllGraphsFromWorkspace(workspaceId).flatMap(_ => workspaceOps.delete())
      case None => workspaceOps.delete()
    }
  }
}