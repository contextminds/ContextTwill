package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.models.{Email, Folder, Team, User, Workspace}
import org.rknown.backend.core.validators.Validator.validate
import org.rknown.backend.user.operations.transitive.TransitiveWorkspaceOps
import org.rknown.backend.user.operations.{UserOps, WorkspaceOps}

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ValidationWorkspaceOps(workspace: Workspace, workspaceOps: WorkspaceOps)(implicit userToUserOps: User => UserOps, ec: ExecutionContext) extends TransitiveWorkspaceOps(workspaceOps) {

  override def changeName(name: String): Future[NoData] = {
    validate(name)(CommonValidators.MaxLength(50) & CommonValidators.NonEmpty()).map(workspaceOps.changeName)
  }

  override def transferOwnership(owner: User): Future[NoData] = {
    owner.getWorkspacesCount.flatMap {
      validate(_)(CommonValidators.LowerThan(Constraints.maxWorkspacesPerUser)).map(_ => workspaceOps.transferOwnership(owner))
    }
  }

  override def addSecondaryOwner(email: Email, firstLoginCode: Option[String]): Future[Workspace.SecondaryOwner.Resolved] = {
    workspaceOps.getSecondaryOwnersCount.flatMap {
      validate(_)(CommonValidators.LowerThan(Constraints.maxWorkspaceOwners)).map(_ => workspaceOps.addSecondaryOwner(email, firstLoginCode))
    }
  }

  override def createTeam(name: String, isPrimary: Boolean): Future[Team] = {
    for {
      name <- validate(name)(CommonValidators.NonEmpty() & CommonValidators.DefaultMaxLength())
    } yield {
      workspaceOps.getTeamsCount.flatMap {
        validate(_)(CommonValidators.LowerThan(Constraints.maxTeamsPerWorkspace)).map(_ => workspaceOps.createTeam(name, isPrimary))
      }
    }
  }

  override def createFolder(name: String, parent: Option[Folder]): Future[Folder] = {
    for {
      name <- validate(name)(CommonValidators.DefaultMaxLength() & CommonValidators.NonEmpty())
      _ <- validate(parent.forall(_.workspace.hasSameIdAs(workspace.id)))(CommonValidators.MustBeTrue("The parent tag does not belong to the organization."))
    } yield {
      workspaceOps.getFoldersCount.flatMap {
        validate(_)(CommonValidators.LowerThan(Constraints.maxFoldersPerWorkspace)).map(_ => workspaceOps.createFolder(name, parent))
      }
    }
  }

}
