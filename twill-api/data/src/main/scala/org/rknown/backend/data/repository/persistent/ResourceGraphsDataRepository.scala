package org.rknown.backend.data.repository.persistent

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.KVStore
import org.rknown.backend.core.models.data.Description
import org.rknown.backend.core.models.serialization.DescriptionSerialization._
import org.rknown.backend.core.pekko.actor.AsyncActorBuilder
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.serialization.TripleSerialization._
import org.rknown.backend.data.Main
import org.rknown.backend.sql.BufferedKVStore
import org.rknown.backend.sql.postgresql.{PgDatabase, PgKVStore}

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 7. 2020.
  */
class ResourceGraphsDataRepository(kvStore: KVStore[(Long, TripleItem.PrefixedUri), Iterable[Description]])(implicit ec: ExecutionContext) {
  def putDescriptions(resource: TripleItem.PrefixedUri, graph: Long, data: Iterable[Description]): Future[_] = {
    kvStore.put((graph, resource), data)
  }

  def deleteDescriptions(resource: TripleItem.PrefixedUri, graph: Long): Future[_] = {
    kvStore.delete((graph, resource))
  }

  def getDescriptions(resource: TripleItem.PrefixedUri, graph: Long): Future[Iterable[Description]] = kvStore.get((graph, resource)).map(_.getOrElse(Iterable.empty))
}

object ResourceGraphsDataRepository {
  def apply(bufferSize: Int, flushTimeout: FiniteDuration)(implicit db: PgDatabase, system: ActorSystem[_], ec: ExecutionContext, actorBuilder: AsyncActorBuilder): Future[ResourceGraphsDataRepository] = {
    PgKVStore[(Long, TripleItem.PrefixedUri), Iterable[Description]]("data", "resource_graphs_data", Main.cacheReindex).flatMap(x =>
      BufferedKVStore(x._1, bufferSize, flushTimeout)
    ).map(new ResourceGraphsDataRepository(_))
  }
}
