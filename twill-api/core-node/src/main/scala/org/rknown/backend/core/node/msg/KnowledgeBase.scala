package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{TypedId, KnowledgeBase => CKnowledgeBase, User => CUser, Workspace => COrganization}
import org.rknown.backend.core.node.Msg

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object KnowledgeBase {

  case class Create(owner: Either[TypedId.Name[CUser], TypedId.Name[COrganization]], name: String, isPrivate: Boolean) extends Msg

  case class Delete(knowledgeBase: CKnowledgeBase) extends Msg

  case class Update(knowledgeBase: CKnowledgeBase, name: Option[String], isPrivate: Option[Boolean]) extends Msg

  case class GetAll(owner: Either[CUser, COrganization]) extends Msg

  case class GetOne(knowledgeBase: TypedId.Name[CKnowledgeBase], owner: Option[Either[TypedId.Name[CUser], TypedId.Name[COrganization]]]) extends Msg

}