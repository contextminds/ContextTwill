package org.rknown.backend.core.http.util

import org.apache.pekko.http.scaladsl.server.Rejection

/**
  * Created by Vaclav Zeman on 29. 11. 2018.
  */
object BasicRejections {

  case object NotFoundRejection extends Exception("Not found.") with Rejection

}
