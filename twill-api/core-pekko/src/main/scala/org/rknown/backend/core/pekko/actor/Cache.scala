package org.rknown.backend.core.pekko.actor

import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.util.FutureOps.PimpedFuture

import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.collection.mutable
import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 8. 3. 2020.
  */
class Cache[R, D] {

  val defaultLifetime: FiniteDuration = 20 minutes
  val capacity: Int = Int.MaxValue

  private val hmap = TrieMap.empty[R, DataWithLifetime]
  private val queue = mutable.PriorityQueue.empty[(Long, R)](Ordering.by[(Long, R), Long](_._1).reverse)

  //protected def onClean(key: R, data: D): Unit = {}

  private class DataWithLifetime(data: D, val lifetime: FiniteDuration) {
    @volatile private var start = System.currentTimeMillis()

    def isValid: Boolean = expiration >= System.currentTimeMillis()

    def expiration: Long = start + lifetime.toMillis

    def getData(refreshLifetime: Boolean): D = {
      if (refreshLifetime) start = System.currentTimeMillis()
      data
    }
  }

  final def size: Int = hmap.size

  final def updateWith(key: R)(remappingFunction: D => D): Option[D] = hmap.updateWith(key) {
    case Some(oldValue) => Some(new DataWithLifetime(remappingFunction(oldValue.getData(false)), oldValue.lifetime))
    case None => None
  }.map(_.getData(false))

  final def replace(key: R, oldData: D, newData: D): Boolean = {
    hmap.get(key) match {
      case Some(cur) if cur.getData(false) == oldData => hmap.replace(key, cur, new DataWithLifetime(newData, cur.lifetime))
      case _ => false
    }
  }

  @tailrec
  final def putIfAbsent(key: R, data: D, lifetime: Option[FiniteDuration] = None): Option[D] = {
    if (hmap.size >= capacity) {
      removeOldest()
      putIfAbsent(key, data, lifetime)
    } else {
      val ndata = new DataWithLifetime(data, lifetime.getOrElse(defaultLifetime))
      val res = hmap.putIfAbsent(key, ndata)
      if (res.isEmpty) queue.synchronized(queue += (ndata.expiration -> key))
      res.map(_.getData(false))
    }
  }

  @tailrec
  final def put(key: R, data: D, lifetime: Option[FiniteDuration] = None): Option[D] = {
    if (hmap.size >= capacity) {
      removeOldest()
      put(key, data, lifetime)
    } else {
      val ndata = new DataWithLifetime(data, lifetime.getOrElse(defaultLifetime))
      queue.synchronized(queue += (ndata.expiration -> key))
      hmap.put(key, ndata).map(_.getData(false))
    }
  }

  final def get(key: R, refreshLifetime: Boolean = false): Option[D] = {
    hmap.get(key).map(_.getData(refreshLifetime))
  }

  final def cleanAll(): Unit = {
    queue.synchronized(queue.clear())
    hmap.clear()
  }

  final def cleanMore(keys: Seq[R]): Unit = {
    keys.foreach(hmap -= _)
  }

  final def remove(key: R): Option[D] = hmap.remove(key).map(_.getData(false))

  final def remove(key: R, oldData: D): Boolean = hmap.get(key) match {
    case Some(cur) if cur.getData(false) == oldData => hmap.remove(key, cur)
    case _ => false
  }

  @tailrec
  final def removeOldest(): Option[D] = {
    val last = queue.synchronized {
      if (queue.isEmpty) {
        None
      } else {
        val (_, key) = queue.dequeue()
        Some(key)
      }
    }
    last match {
      case Some(key) => remove(key) match {
        case None => removeOldest()
        case x => x
      }
      case None => None
    }
  }

  private def clean(): Unit = queue.synchronized {
    while (queue.nonEmpty && System.currentTimeMillis() > queue.head._1) {
      val (_, key) = queue.dequeue()
      hmap.get(key) match {
        case Some(x) if x.isValid => queue += (x.expiration -> key)
        case _ => hmap -= key //hmap.remove(key).foreach(x => onClean(key, x.getData(false)))
      }
    }
  }

  final def startCleaner(cleanDelay: FiniteDuration = 5 minutes)(implicit system: ActorSystem[_]): Unit = {
    implicit val ec: ExecutionContext = system.executionContext
    pekko.pattern.after(cleanDelay)(Future.successful(clean())).logFailed().onComplete(_ => startCleaner(cleanDelay))
  }

}