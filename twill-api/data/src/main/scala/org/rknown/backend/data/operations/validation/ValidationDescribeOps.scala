package org.rknown.backend.data.operations.validation

import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.DescribedConcept
import org.rknown.backend.core.models.{Permissions, User}
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.{PimpedAnyColl, validate}
import org.rknown.backend.data.operations.DescribeOps

import scala.concurrent.Future

class ValidationDescribeOps private[operations](describeOps: DescribeOps) extends DescribeOps {

  def describeLocalResource(resources: Seq[String], user: User, permissions: Permissions, scopes: Set[LocalScope]): Future[Seq[DescribedConcept]] = {
    for {
      resources <- validate(resources)(CommonValidators.NonEmptyCollection() & CommonValidators.MaxSize(100)).flatMap(_.validateItems(CommonValidators.NonEmpty()))
      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
    } yield {
      describeOps.describeLocalResource(resources, user, permissions, scopes)
    }
  }

}