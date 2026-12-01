package org.rknown.backend.api.models

import org.rknown.backend.api.utils._
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.node.TypedMember.UserNode
import org.rknown.backend.core.protobuf.services.DataServiceClient

class Services(val userNode: UserNode,
               val data: DataServiceClient,
               val metaStorage: MetaStorage,
               val files: Files,
               val ml: ML,
               val sla: Sla,
               val doc2pdf: Doc2pdfService,
               val graphsRevisions: Revisioning[Id.Name])
