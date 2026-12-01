package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.validators.GraphValidators
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.{PimpedFutureValidator, validate}
import org.rknown.backend.user.operations.transitive.TransitiveFolderOps
import org.rknown.backend.user.operations.{FolderOps, GraphOps}

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class ValidationFolderOps(folder: Folder, protected val folderOps: FolderOps)
                         (implicit ec: ExecutionContext,
                          val graphToGraphOps: Graph => GraphOps) extends TransitiveFolderOps(folderOps) {

  override def changeParent(parent: Option[Folder]): Future[FutureOps.NoData] = {
    for {
      _ <- validate(parent.forall(_.workspace.hasSameIdAs(folder.workspace)))(CommonValidators.MustBeTrue("The parent tag does not belong to the organization."))
    } yield {
      folderOps.changeParent(parent)
    }
  }

  override def changeName(name: String): Future[FutureOps.NoData] = {
    for {
      name <- validate(name)(CommonValidators.DefaultMaxLength() & CommonValidators.NonEmpty())
    } yield {
      folderOps.changeName(name)
    }
  }

  override def addGraph(graph: Graph): Future[FutureOps.NoData] = {
    graph.getFoldersCount.flatMap { count =>
      for {
        _ <- validate(folder)(GraphValidators.FolderValidator)
        _ <- validate(count)(CommonValidators.LowerThan(Constraints.maxGraphFolders))
      } yield {
        folderOps.addGraph(graph)
      }
    }
  }

  override def addViewer(workspace: Workspace): Future[FutureOps.NoData] = {
    for {
      _ <- validate(!folder.workspace.hasSameIdAs(workspace.id))(CommonValidators.MustBeTrue("It is not valid to add the self viewer."))
    } yield {
      folderOps.addViewer(workspace)
    }
  }

  override def addTeam(team: Team, rights: Set[PermissionLevel]): Future[FutureOps.NoData] = {
    for {
      _ <- validate(folder.workspace.hasSameIdAs(team.workspace))(CommonValidators.MustBeTrue("The team is not in the same organization as the tag."))
    } yield {
      folderOps.addTeam(team, rights)
    }
  }

}
