package org.rknown.backend.data.operations

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 10. 9. 2018.
  */
trait UpdateOps {

  def update: Future[Boolean]

}
