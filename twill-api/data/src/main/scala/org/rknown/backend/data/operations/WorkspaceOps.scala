package org.rknown.backend.data.operations

import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 5. 8. 2020.
  */
trait WorkspaceOps {

  def delete(): Future[NoData]

}
