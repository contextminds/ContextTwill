package org.rknown.backend.core.pekko.actor

import org.rknown.backend.core.pekko.actor.GlobalCache.CacheType

import scala.collection.concurrent.TrieMap

trait GlobalCache {

  private val caches = TrieMap.empty[String, Any]

  def apply[T](cache: CacheType[T]): T = {
    caches.get(cache.id) match {
      case Some(x) => x.asInstanceOf[T]
      case None =>
        val x = cache.build
        caches.putIfAbsent(cache.id, x).getOrElse {
          cache.postBuildAndAdding(x)
          x
        }.asInstanceOf[T]
    }
  }

}

object GlobalCache {

  trait CacheType[T] {
    val id: String = this.getClass.getSimpleName

    def build: T

    def postBuildAndAdding(cache: T): Unit = {}
  }

}