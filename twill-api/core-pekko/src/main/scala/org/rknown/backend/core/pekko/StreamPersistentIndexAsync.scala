package org.rknown.backend.core.pekko

import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.core.util.PersistentIndexAsync

import scala.concurrent.Future

trait StreamPersistentIndexAsync[K, V] extends PersistentIndexAsync[K, V] {
  implicit protected def mat: Materializer

  protected def traverseIt(it: Iterable[(K, V)])(f: ((K, V)) => Future[_]): Future[_] = {
    Source.fromIterator(() => it.iterator).mapAsyncUnordered(128)(x => f(x._1, x._2).logFailed().recover(_ => NoData)).run()
  }
}
