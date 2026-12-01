package org.rknown.backend.data.repository.persistent

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.pekko.actor.AsyncActorBuilder
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.serialization.TripleSerialization._
import org.rknown.backend.core.{KVStore, WrappedKVStore}
import org.rknown.backend.data.Main
import org.rknown.backend.sql.BufferedKVStore
import org.rknown.backend.sql.postgresql.{PgDatabase, PgKVStore}

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 7. 2020.
  */
class ResourceGraphsRepository(protected val kvStore: KVStore[TripleItem.PrefixedUri, Iterable[Long]]) extends WrappedKVStore[TripleItem.PrefixedUri, Iterable[Long]]

object ResourceGraphsRepository {
  def apply(bufferSize: Int, flushTimeout: FiniteDuration)(implicit db: PgDatabase, system: ActorSystem[_], ec: ExecutionContext, actorBuilder: AsyncActorBuilder): Future[ResourceGraphsRepository] = {
    PgKVStore[TripleItem.PrefixedUri, Iterable[Long]]("data", "resource_graphs", Main.cacheReindex).flatMap(x =>
      BufferedKVStore(x._1, bufferSize, flushTimeout)
    ).map(new ResourceGraphsRepository(_))
  }
}
