//package org.rknown.backend.data.operations.data
//
//import org.apache.pekko.stream.Materializer
//import org.apache.pekko.stream.scaladsl.Source
//import org.rknown.backend.core.models._
//import org.rknown.backend.core.models.data.ResourceRelation
//import org.rknown.backend.core.rdf.TripleItem
//import org.rknown.backend.core.util.Boosted
//import org.rknown.backend.core.util.IterableOps.PimpedIterableOnce
//import org.rknown.backend.data.models.Options
//import org.rknown.backend.data.repository.index.{GraphResourcesIndex, ResourceIndex}
//
//import scala.annotation.tailrec
//import scala.collection.concurrent.TrieMap
//import scala.concurrent.{ExecutionContext, Future}
//
//object ExistingPathsOperations {
//
//  def searchExistingPaths(resources: Set[TripleItem.PrefixedUri], user: User, permissions: Permissions, scopes: Set[Scope], options: Options.ExistingPaths)(implicit ec: ExecutionContext, mat: Materializer, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex): Future[Set[Path.ExistingPath]] = {
//    val graphOps = new InternalGraphOps(user, permissions, scopes, resources.view.map(Boosted(_)), Nil, Set.empty, Set.empty, Set.empty, Set.empty, Options.RelatedConcepts(Iterator(if (options.directOnly) "-d" else "", if (options.includeWeakRelations) "-w" else "").filter(_.nonEmpty).toList), false)
//
//    val res1 = TrieMap.empty[TripleItem.PrefixedUri, Set[TripleItem.PrefixedUri]]
//    val res2 = TrieMap.empty[Set[TripleItem.PrefixedUri], Int]
//
//    @tailrec
//    def putNeighbour(source: TripleItem.PrefixedUri, neighbour: TripleItem.PrefixedUri): Unit = {
//      res1.get(neighbour) match {
//        case Some(value) =>
//          val newValue = value + source
//          if (!res1.replace(neighbour, value, newValue)) putNeighbour(source, neighbour)
//        case None => if (res1.putIfAbsent(neighbour, Set(source)).nonEmpty) putNeighbour(source, neighbour)
//      }
//    }
//
//    @tailrec
//    def putCouple(couple: Set[TripleItem.PrefixedUri], length: Int): Unit = {
//      res2.get(couple) match {
//        case Some(currentLength) =>
//          if (length < currentLength) {
//            if (!res2.replace(couple, currentLength, length)) putCouple(couple, length)
//          }
//        case None => if (res2.putIfAbsent(couple, length).nonEmpty) putCouple(couple, length)
//      }
//    }
//
//    Source(resources).flatMapMerge(8, resource => {
//      graphOps.fastResourceNeighbours(resource)
//    }).filter(if (options.directOnly) x => x.relation.isDirect /*&& resources(x.relation.target.uri)*/ else _ => true/*resources(x.relation.target.uri)*/).runForeach { neighbour =>
//      if (!options.directOnly && neighbour.relation.isDirect) neighbour.sources.foreach(source => putNeighbour(source, neighbour.relation.target.uri))
//      if (resources(neighbour.relation.target.uri)) {
//        val length = if (neighbour.relation.isDirect) 1 else if (neighbour.relation.isInstanceOf[ResourceRelation.TwoHopsRelation[_]]) 2 else 3
//        neighbour.sources.foreach(source => putCouple(Set(source, neighbour.relation.target.uri), length))
//      }
//    }.map { _ =>
//      for {
//        sources <- res1.valuesIterator
//        couple <- sources.couples
//      } {
//        putCouple(couple, 2)
//      }
//      res2.view.flatMap(x => Path.ExistingPath(x._1, x._2)).toSet
//    }
//  }
//
//}