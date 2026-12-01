package org.rknown.backend.api.utils

import com.google.protobuf.empty.Empty
import org.apache.pekko.grpc.scaladsl.MetadataBuilder
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.{Done, NotUsed}
import org.rknown.backend.core.protobuf.models.data.DirectPath
import org.rknown.backend.core.protobuf.models.rdf.Model
import org.rknown.backend.core.protobuf.models.{Folder, Graph, Workspace}
import org.rknown.backend.core.protobuf.services._

import scala.concurrent.{ExecutionContext, Future}

class DataServiceLocal(service: DataServicePowerApi)(implicit ec: ExecutionContext) extends DataServiceClient {

  def graphUpdate(in: GraphUpdateRequest): Future[Empty] = Future(service.graphUpdate(in, MetadataBuilder.empty)).flatten

  def graphDelete(in: Graph): Future[Empty] = Future(service.graphDelete(in, MetadataBuilder.empty)).flatten

  def graphTransferOwnership(in: GraphTransferOwnershipRequest): Future[Empty] = Future(service.graphTransferOwnership(in, MetadataBuilder.empty)).flatten

  def dataCopyTo(in: DataCopyToRequest): Future[Empty] = Future(service.dataCopyTo(in, MetadataBuilder.empty)).flatten

  def dataInsertGraphData(in: DataInsertGraphDataRequest): Future[Empty] = Future(service.dataInsertGraphData(in, MetadataBuilder.empty)).flatten

  def dataGet(in: Graph): Future[Model] = Future(service.dataGet(in, MetadataBuilder.empty)).flatten

  def dataDescribeResource(in: DataDescribeResourceRequest): Future[DataDescribeResourceReply] = Future(service.dataDescribeResource(in, MetadataBuilder.empty)).flatten

  def dataRelatedNodes(in: DataRelatedNodesRequest): Future[DataRelatedNodesReply] = Future(service.dataRelatedNodes(in, MetadataBuilder.empty)).flatten

  def dataRelatedTypes(in: DataRelatedTypesRequest): Future[DataRelatedTypesReply] = Future(service.dataRelatedTypes(in, MetadataBuilder.empty)).flatten

  def dataPaths(in: DataPathsRequest): Source[DirectPath, NotUsed] = Source.lazyFutureSource(() => Future(service.dataPaths(in, MetadataBuilder.empty))).mapMaterializedValue(_ => NotUsed)

  def dataFulltext(in: DataFulltextRequest): Future[DataFulltextReply] = Future(service.dataFulltext(in, MetadataBuilder.empty)).flatten

  def workspaceDelete(in: Workspace): Future[Empty] = Future(service.workspaceDelete(in, MetadataBuilder.empty)).flatten

  def folderAddGraph(in: FolderAddGraphRequest): Future[Empty] = Future(service.folderAddGraph(in, MetadataBuilder.empty)).flatten

  def folderRemoveGraph(in: FolderRemoveGraphRequest): Future[Empty] = Future(service.folderRemoveGraph(in, MetadataBuilder.empty)).flatten

  def folderDelete(in: Folder): Future[Empty] = Future(service.folderDelete(in, MetadataBuilder.empty)).flatten

  def update(in: Empty): Future[UpdateReply] = Future(service.update(in, MetadataBuilder.empty)).flatten

  def resolveSameAsResources(in: ResolveSameAsResourcesRequest): Future[Empty] = Future(service.resolveSameAsResources(in, MetadataBuilder.empty)).flatten

  def close(): Future[Done] = Future.successful(Done)

  def closed: Future[Done] = Future.successful(Done)
}