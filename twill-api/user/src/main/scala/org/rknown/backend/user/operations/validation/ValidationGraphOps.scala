package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.validators.GraphValidators
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.TryOps._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.{PimpedAnyColl, validate}
import org.rknown.backend.user.operations.transitive.TransitiveGraphOps
import org.rknown.backend.user.operations.{GraphOps, UserOps}

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ValidationGraphOps(graph: Graph, graphOps: GraphOps)(implicit userToUserOps: User => UserOps, ec: ExecutionContext) extends TransitiveGraphOps(graphOps) {

  override def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]], invitationCodes: Map[Email, String] = Map.empty): Future[IndexedSeq[GraphViewer.Resolved]] = {
    val gn = name.map(validate(_)(GraphValidators.GraphName)).toTry
    val v = viewers.map(validate(_)(CommonValidators.MaxSize(Constraints.maxViewers)).flatMap(_.validateItems(CommonValidators.EmailValidator.map(_.email.email)))).toTry
    val cm = comment.map(validate(_)(CommonValidators.MaxLength(Constraints.maxDescriptionLength))).toTry
    val tg = tags.map(validate(_)(CommonValidators.MaxSize(Constraints.maxGraphTags)).flatMap(_.validateItems(CommonValidators.MaxLength(Constraints.maxNameLength)))).toTry
    for {
      name <- gn
      viewers <- v
      comment <- cm
      tags <- tg
    } yield {
      graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes)
    }
  }

  override def transferOwnership(user: User): Future[FutureOps.NoData] = {
    for (_ <- validate(graph.workspace)(CommonValidators.NonEmptyOption())) yield {
      val validated = if (Constraints.superAdmins(user.email.email)) {
        Future.successful(0)
      } else {
        user.getPersonalGraphsCount.flatMap {
          validate(_)(CommonValidators.LowerThan(Constraints.maxGraphsPerUser))
        }
      }
      validated.flatMap(_ => graphOps.transferOwnership(user))
    }
  }

}
