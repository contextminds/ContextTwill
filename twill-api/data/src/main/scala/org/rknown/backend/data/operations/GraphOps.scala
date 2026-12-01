package org.rknown.backend.data.operations

import com.typesafe.scalalogging.Logger
import org.apache.jena.rdf.model.Model
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.{Email, Folder, Id, User, Workspace}
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 15. 11. 2017.
  */
trait GraphOps {

  def transferOwnership(newOwner: User): Future[NoData]

  def update(isPrivate: Option[Boolean], viewers: Option[Set[Email]], name: Option[String]): Future[NoData]

  def delete(waitForDeleted: Boolean): Future[NoData]

  def saveData(data: Model, waitForIndexing: Boolean): Future[NoData]

  def getData: Future[ImmutableModel]

}

object GraphOps {

  trait Factory {
    def copy(user: User, ids: Iterable[(Id, Id)], target: Option[Either[Workspace, Folder]]): Future[NoData]
  }

  val logger: Logger = Logger("GraphOps")

}