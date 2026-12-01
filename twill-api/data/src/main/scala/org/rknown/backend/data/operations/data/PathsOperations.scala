package org.rknown.backend.data.operations.data

import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.ResourceRelation
import org.rknown.backend.core.models._
import org.rknown.backend.core.rdf.{Ontology, Triple, TripleItem}
import org.rknown.backend.core.util.TopKQueue
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.repository.index.{DirectRelationIndex, GraphResourcesIndex, ResourceIndex}

import scala.concurrent.{ExecutionContext, Future}

object PathsOperations {

  private type UriTriple = Triple[TripleItem.PrefixedUri, TripleItem.PrefixedUri, TripleItem.PrefixedUri]

  def findTopKPaths(resources: Set[TripleItem.PrefixedUri], exclude: Set[Set[TripleItem.PrefixedUri]], limit: Int, user: User, permissions: Permissions, scopes: Set[LocalScope])(implicit ec: ExecutionContext, mat: Materializer, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, directRelationIndex: DirectRelationIndex): Future[List[DirectPath]] = {
    implicit val graphOps: InternalGraphOps = new InternalGraphOps(user, permissions, scopes.asInstanceOf[Set[Scope]], Nil, Nil, Set.empty, Set.empty, Set.empty, Set.empty, Options.RelatedConcepts(List("-d")), false)
    Source(resources).flatMapMerge(8, graphOps.fastResourceNeighbours)
      .filter(x => resources(x.relation.target.uri))
      .mapConcat { neighbour =>
        val edge: Option[TripleItem.PrefixedUri] = neighbour.relation match {
          case ResourceRelation.DirectNonRelation(_) => Some(Ontology.`cm:relatedTo`)
          case ResourceRelation.Direct(relation, _) => Some(relation)
          case _ => None
        }
        edge.iterator.flatMap(edge => neighbour.sources.iterator.map { source =>
          val target = neighbour.relation.target.uri
          Set(source, target) -> Triple(source, edge, target)
        })
      }
      .filter(x => !exclude(x._1))
      .runFold(Map.empty[Set[TripleItem.PrefixedUri], Map[UriTriple, Int]]) { case (hmap, (couple, triple)) =>
        hmap.updatedWith(couple) {
          case Some(hmap) => Some(hmap.updated(triple, hmap.getOrElse(triple, 0) + 1))
          case None => Some(Map(triple -> 1))
        }
      }.flatMap { result =>
        val queue = new TopKQueue[(UriTriple, Int)](limit, false)(Ordering.by(-_._2))
        for ((_, x) <- result.view.mapValues(_.maxBy(_._2))) {
          queue.enqueue(x)
        }
        val resultSorted = queue.dequeueAll.foldLeft(List.empty[(UriTriple, Int)])((res, x) => x :: res)
        Source(resultSorted).flatMapMerge(32, { case (triple, _) =>
          Source.future(directRelationIndex.get(triple.predicate)).mapOption(x => x).map(triple.predicate -> _)
        }).runFold(Map.empty[TripleItem.PrefixedUri, String])(_ + _).map { predicateLabels =>
          resultSorted.map { case (triple, score) =>
            Path(
              triple.subject,
              triple.`object`,
              Vector(Path.Edge(
                Path.UriWithLabels(triple.predicate, predicateLabels.get(triple.predicate).map(TripleItem.Text(_)).toList),
                triple.subject,
                triple.`object`
              )),
              Score.MaxScore(score)
            )
          }
        }
      }
  }

}
