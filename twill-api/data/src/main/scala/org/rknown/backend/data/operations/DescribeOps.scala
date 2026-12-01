package org.rknown.backend.data.operations

import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.DescribedConcept
import org.rknown.backend.core.models.{Permissions, User}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 14. 11. 2017.
  */
trait DescribeOps {

  def describeLocalResource(resources: Seq[String], user: User, permissions: Permissions, scopes: Set[LocalScope]): Future[Seq[DescribedConcept]]

}
