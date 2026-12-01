package org.rknown.backend.data.repository.index

import org.apache.pekko.stream.Materializer
import org.rknown.backend.core.pekko.StreamPersistentIndexAsync
import org.rknown.backend.core.models.data.ResourceRelation
import org.rknown.backend.core.models.data.TripleOps.ResourceFeature.Relation
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.PersistentIndex
import org.rknown.backend.core.util.PersistentIndex.Value
import org.rknown.backend.data.models.Options.RelatedConcepts.RelationType
import org.rknown.backend.data.repository.persistent.GraphResourcesRepository

import scala.concurrent.duration.Duration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 30. 7. 2020.
  */
class GraphResourcesIndex(graphResourcesRepository: GraphResourcesRepository, directRelationIndex: DirectRelationIndex, lookup: TripleItem.PrefixedUri => TripleItem.PrefixedUri)(implicit _ec: ExecutionContext, _mat: Materializer) {
  private type IndexValue = Value[Map[TripleItem.PrefixedUri, Set[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]]]]

  private def putRelation(relation: TripleItem.PrefixedUri, label: String): TripleItem.PrefixedUri = {
    directRelationIndex.putIfAbsent(relation, label) match {
      case Some(x) => x._1
      case None => lookup(relation)
    }
  }

  private def resolvedRelations(v: Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]]): Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]] = {
    v.view.map(_.map(lookup, lookup))
  }

  private def resolvedRelations(v: Iterable[ResourceRelation[(TripleItem.PrefixedUri, String), TripleItem.PrefixedUri]], mapping: Boolean): Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]] = {
    if (mapping) {
      v.view.map(_.map(x => putRelation(x._1, x._2), lookup))
    } else {
      v.view.map(_.mapRelation(_._1))
    }
  }

  private object Index extends StreamPersistentIndexAsync[Long, IndexValue] {
    protected def isValuePersisted(v: IndexValue): Boolean = false

    protected def isMissingKeyPersisted(k: Long): Boolean = true

    protected def valueLastAccess(v: IndexValue): Long = v.lastAccess

    protected def deletedValue: IndexValue = Value.deleted

    protected def ec: ExecutionContext = implicitly

    protected def mat: Materializer = implicitly

    protected def loadFromDisk(k: Long): Future[Option[PersistentIndex.FetchedValue[IndexValue]]] = {
      val x = graphResourcesRepository.getGraphData(k).map(_.map(_.map {
        case (key, relations) => lookup(key) -> resolvedRelations(relations).toSet
      }.toMap))
      x.map(x => x)
    }

    protected def saveToDisk(k: Long, v: IndexValue): Future[Option[IndexValue]] = {
      val res = if (v == Value.deleted) {
        graphResourcesRepository.delete(k)
      } else {
        graphResourcesRepository.putGraphData(k, v)
      }
      res.map(_ => None)
    }
  }

  def removeResource(graph: Long, resource: TripleItem.PrefixedUri): Future[_] = {
    Index.getAndProcess(graph)(_.map(_ - resource))
  }

  def removeRelations(graph: Long, resource: TripleItem.PrefixedUri, relations: Iterable[Relation]): Future[_] = {
    Index.getAndProcess(graph)(_.map(_.updatedWith(resource)(_.map(_ -- resolvedRelations(relations.map(_.resourceRelation), false)))))
  }

  def addResource(graph: Long, resource: TripleItem.PrefixedUri): Future[_] = {
    addRelations(graph, resource, Nil)
  }

  def addRelations(graph: Long, resource: TripleItem.PrefixedUri, relations: Iterable[Relation]): Future[_] = {
    Index.getAndProcess(graph)(_.orElse(Some(Value(Map.empty): IndexValue)).map(_.updatedWith(resource)(_.orElse(Some(Set.empty)).map(_ ++ resolvedRelations(relations.map(_.resourceRelation), true)))))
  }

  def removeGraph(graph: Long): Unit = {
    Index.remove(graph)
  }

  def resources(graph: Long): Future[Iterable[(TripleItem.PrefixedUri, Int)]] = {
    Index.get(graph).map(_.view.flatMap { hmap =>
      hmap.view.map(x => x._1 -> x._2.size)
    })
  }

  def contains(graph: Long, resource: TripleItem.PrefixedUri): Future[Boolean] = {
    Index.get(graph).map(_.exists(_.contains(resource)))
  }

  def relations(graph: Long, resource: TripleItem.PrefixedUri, relationType: RelationType): Future[Set[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]]] = {
    Index.get(graph).map(_.map { hmap =>
      hmap.get(resource) match {
        case Some(res) => relationType match {
          case RelationType.All => res ++ hmap.keysIterator.filter(_ != resource).map(ResourceRelation.WeakRelation(_)).toSet
          case RelationType.Direct => res.filter(_.isDirect)
          case RelationType.WithoutWeak => res
        }
        case None => Set.empty[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]]
      }
    }.getOrElse(Set.empty))
  }

  def checkLifetime(lifetime: Duration): Future[_] = {
    Index.checkLifetime(lifetime)
  }

}