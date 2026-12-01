package org.rknown.backend.data.repository.persistent

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.models.data.ResourceRelation
import org.rknown.backend.core.models.serialization.ResourceRelationSerialization._
import org.rknown.backend.core.pekko.actor.AsyncActorBuilder
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.serialization.TripleSerialization._
import org.rknown.backend.core.{KVStore, WrappedKVStore}
import org.rknown.backend.data.Main
import org.rknown.backend.data.repository.persistent.GraphResourcesRepository.V
import org.rknown.backend.sql.BufferedKVStore
import org.rknown.backend.sql.postgresql.{PgDatabase, PgKVStore}

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 7. 2020.
  */
class GraphResourcesRepository(protected val kvStore: KVStore[Long, V]) extends WrappedKVStore[Long, V] {
  def putGraphData(graph: Long, data: Iterable[(TripleItem.PrefixedUri, Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]])]): Future[_] = kvStore.put(graph, data)

  def getGraphData(graph: Long): Future[Option[Iterable[(TripleItem.PrefixedUri, Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]])]]] = kvStore.get(graph)
}

object GraphResourcesRepository {
  private type V = Iterable[(TripleItem.PrefixedUri, Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]])]

  def apply(bufferSize: Int, flushTimeout: FiniteDuration)(implicit db: PgDatabase, system: ActorSystem[_], ec: ExecutionContext, actorBuilder: AsyncActorBuilder): Future[GraphResourcesRepository] = {
    PgKVStore[Long, V]("data", "graph_resources", Main.cacheReindex).flatMap(x =>
      BufferedKVStore(x._1, bufferSize, flushTimeout)
    ).map(new GraphResourcesRepository(_))
  }
}
