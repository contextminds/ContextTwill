package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.models.validators.GraphValidators
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.TryOps._
import org.rknown.backend.core.validators.Validator.validate
import org.rknown.backend.user.operations.KnowledgeBaseOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ValidationKnowledgeBaseOps(knowledgeBaseOps: KnowledgeBaseOps) extends KnowledgeBaseOps {

  def update(name: Option[String], isPrivate: Option[Boolean]): Future[FutureOps.NoData] = {
    val gn = name.map(validate(_)(GraphValidators.GraphName)).toTry
    for (name <- gn) yield {
      knowledgeBaseOps.update(name, isPrivate)
    }
  }

  def delete(): Future[FutureOps.NoData] = knowledgeBaseOps.delete()

}