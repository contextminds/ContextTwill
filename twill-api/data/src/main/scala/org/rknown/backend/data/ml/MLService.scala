package org.rknown.backend.data.ml

import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.{Done, NotUsed}
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.proto.ProtoConversions.PimpedResponseWithStatus
import org.rknown.backend.core.protobuf.services._

import scala.concurrent.{ExecutionContext, Future}

trait MLService {
  def updateResources(resources: Source[UpdateResourceRequest, NotUsed]): Future[Unit]

  def deleteFolder(workspaceId: Id.Name, folderId: Id.Name): Future[Unit]

  def deleteWorkspace(workspaceId: Id.Name): Future[Unit]
}

object MLService {

  class Grpc(client: MlServiceClient)(implicit ec: ExecutionContext) extends MLService {
    def updateResources(resources: Source[UpdateResourceRequest, NotUsed]): Future[Unit] = client.updateResource(resources).flatResponse.map(_ => ())

    def deleteFolder(workspaceId: Id.Name, folderId: Id.Name): Future[Unit] = client.deleteFolder(DeleteFolderRequest(workspaceId.name, folderId.name)).map(_ => ())

    def deleteWorkspace(workspaceId: Id.Name): Future[Unit] = client.deleteWorkspace(DeleteWorkspaceRequest(workspaceId.name)).map(_ => ())
  }

  class Empty()(implicit mat: Materializer, ec: ExecutionContext) extends MLService {
    def updateResources(resources: Source[UpdateResourceRequest, NotUsed]): Future[Unit] = resources.run().map(_ => ())

    def deleteFolder(workspaceId: Id.Name, folderId: Id.Name): Future[Unit] = Future.successful(())

    def deleteWorkspace(workspaceId: Id.Name): Future[Unit] = Future.successful(())
  }

}
