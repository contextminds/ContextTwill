package org.rknown.backend.api.actor

/**
  * Created by Vaclav Zeman on 9. 4. 2019.
  */
object TestCache {

  lazy val cache: collection.mutable.Map[String, Any] = collection.mutable.Map.empty[String, Any]

}