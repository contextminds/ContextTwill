package org.rknown.backend

import org.rknown.backend.core.http.client.TypedHost

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
package object data {

  val confPrefix = "cm.data"

  sealed trait ElasticSearchWriter extends TypedHost

  sealed trait ElasticSearchReader extends TypedHost

}
