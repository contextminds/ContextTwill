package org.rknown.backend.user.operations

import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.models._

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait KnowledgeBaseOps {
  def update(name: Option[String], isPrivate: Option[Boolean]): Future[NoData]

  def delete(): Future[NoData]
}

object KnowledgeBaseOps {

  trait Factory {
    def createKnowledgeBase(owner: Either[TypedId.Name[User], TypedId.Name[Workspace]], name: String, isPrivate: Boolean): Future[KnowledgeBase]

    def getKnowledgeBase(id: TypedId.Name[KnowledgeBase], user: Option[TypedId.Name[User]] = None, workspace: Option[TypedId.Name[Workspace]] = None): Future[Option[KnowledgeBase]]
  }

  trait IdFactory {
    def getMaxId: Future[Long]
  }

}