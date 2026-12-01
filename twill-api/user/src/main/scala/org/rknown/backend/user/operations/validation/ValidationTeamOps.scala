package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.CommonValidators.EmailValidator
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.validate
import org.rknown.backend.user.operations.TeamOps
import org.rknown.backend.user.operations.transitive.TransitiveTeamOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class ValidationTeamOps(team: Team, teamOps: TeamOps)(implicit ec: ExecutionContext) extends TransitiveTeamOps(teamOps) {

  override def changeName(name: String): Future[FutureOps.NoData] = {
    for {
      name <- validate(name)(CommonValidators.NonEmpty() & CommonValidators.DefaultMaxLength())
      _ <- validate(team.isPrimary)(CommonValidators.MustBeFalse())
    } yield {
      teamOps.changeName(name)
    }
  }

  override def addMembers(users: Seq[Team.Member], invitationCodes: Map[Email, String] = Map.empty): Future[Seq[Team.Member.Resolved]] = {
    for (users <- validate(users)(CommonValidators.ForAll()(EmailValidator.map(_.user.email.email)))) yield {
      teamOps.getMembersCount(users.iterator.map(_.user.email).toSet).flatMap { count =>
        validate(count + users.size)(CommonValidators.LowerThanOrEqualsTo(Constraints.maxMembersPerTeam)).map(_ => teamOps.addMembers(users, invitationCodes))
      }
    }
  }

}
