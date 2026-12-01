package org.rknown.backend.data.operations.data

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Flow, Keep, Sink, Source}
import org.rknown.backend.core.models.data.{BoostingResource, Description, Metadata, RelatedNodesSortBy, ResourceRelation, Tag}
import org.rknown.backend.core.models.{Path, Permissions, Scope, User}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.core.util.MapOps.PimpedMap
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.operations.data.InternalGraphOps.{Neighbour, PimpedDescriptionsSource, ScoredGraph}
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.index.{GraphIndex, GraphResourcesIndex, ResourceIndex}

import java.time.Instant
import scala.collection.concurrent.TrieMap
import scala.ref.SoftReference
import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions

class InternalGraphOps(user: User, permissions: Permissions, scopes: Set[Scope], resources: Iterable[Boosted[TripleItem.PrefixedUri]], boostingResources: Iterable[BoostingResource[TripleItem.PrefixedUri]], types: Set[Tag.User], notTypes: Set[Tag.User], stags: Set[Tag.Semantic], notStags: Set[Tag.Semantic], options: Options.RelatedConcepts, scoring: Boolean)(implicit mat: Materializer, ec: ExecutionContext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex) {

  private val exclude: Set[TripleItem.PrefixedUri] = (resources.iterator.map(_.value) ++ boostingResources.iterator.filter(_.exclude).map(_.resource.value)).toSet

  private val prefixedUriCache = TrieMap.empty[Long, SoftReference[Future[Option[ScoredGraph]]]]

  val shouldSearchForRelatedMaps: Boolean = (stags.isEmpty || stags(Tag.Semantic.Map)) && !notStags(Tag.Semantic.Map)

  private def graphToScoredGraph(graphItem: GraphItem): Future[Option[ScoredGraph]] = {
    val accessibleScopes = graphItem.accessibleScopes(user, permissions, scopes)
    if (accessibleScopes.isEmpty) {
      //graph is not accessible we return None (this graph will be saved into the cache as None)
      Future.successful(None)
    } else {
      if (scoring) {
      //graph is accessible, we compute max match (context) score
      Source.fromIterator(() => resources.iterator ++ boostingResources.iterator.map(_.resource))
        //we don't need to do it in parallel because for first resource graph resources are saved into memory and any other calls will be on memorized data
        //parallel computing may be very inefficient in this place because graph resources will be loading many times
        .mapAsyncUnordered(1)(resource => graphResourcesIndex.contains(graphItem.idNumber, resource.value).map(x => if (x) resource.boost else 0.0))
        .runFold(0.0)(_ + _)
        .map(score => Some(ScoredGraph(TypedDataNode(graphItem), accessibleScopes, score, graphItem.createdAt, graphItem.lastModified)))
      } else {
        Future.successful(Some(ScoredGraph(TypedDataNode(graphItem), accessibleScopes, 0.0, graphItem.createdAt, graphItem.lastModified)))
      }
    }
  }

  private def getScoredGraph(graphItem: GraphItem): Future[Option[ScoredGraph]] = {
    // 1. Zkusíme vytáhnout z cache a rozbalit SoftReference
    prefixedUriCache.get(graphItem.idNumber).flatMap(_.get) match {
      case Some(future) => future
      case None =>
        val future = graphToScoredGraph(graphItem)
        prefixedUriCache.put(graphItem.idNumber, new SoftReference(future))
        future
    }
  }

  def resourceGraphs(resource: TripleItem.PrefixedUri): Source[ScoredGraph, _] = Source.lazyFutureSource(() => resourceIndex.graphs(resource).map(graphs => Source.fromIterator(() => graphs.iterator)))
    //for each graph create scored graph in parallel and save it into the weak cache
    //scored graphs has URI, accessible scopes, max match (context) score = how many input resources (main and boosting) are in the graph
    .mapAsyncUnordered(32)(getScoredGraph)
    .collect {
      case Some(x) => x
    }

  //private def resourceGraphs(resource: TripleItem.PrefixedUri): Source[GraphItem, NotUsed] = ???

  private def resourceNeighboursForGraph(resource: TripleItem.PrefixedUri, graph: ScoredGraph): Source[ResourceRelation[TripleItem.PrefixedUri, TypedDataNode], _] = {
    //for the graph G we search all neighbours for resource R
    //result is a source with direct, two hops or weak relations
    Source.lazyFutureSource(() => graphResourcesIndex.relations(graph.id.id, resource, options.relationType).map(Source(_)))
      .map(_.mapTarget(TypedDataNode(_)))
  }

  private def resourceDescriptions(resource: TripleItem.PrefixedUri, graph: Long): Source[Description, _] = {
    Source.lazyFutureSource(() => resourceIndex.descriptions(resource, graph).map(x => Source.fromIterator(() => x.iterator)))
  }

  def validateNeighbour(neighbour: Neighbour): Boolean = {
    !exclude(neighbour.relation.target.uri) && (stags.isEmpty || stags.exists(neighbour.tags.contains(_))) && (types.isEmpty || types.exists(neighbour.tags.contains(_))) && notTypes.forall(!neighbour.tags.contains(_)) && notStags.forall(!neighbour.tags.contains(_))
  }

  def graphResources(graph: Long, sources: Set[TripleItem.PrefixedUri], freq: Int, mapper: TypedDataNode => ResourceRelation[TripleItem.PrefixedUri, TypedDataNode]): Source[Neighbour, NotUsed] = {
    //for the graph G we first compute the score and whether we have access to G.
    Source.fromIterator(() => GraphIndex.get(graph).iterator.map(_.value))
      .mapAsyncUnordered(1)(getScoredGraph)
      .collect {
        case Some(value) => value
      }.flatMapConcat { scoredGraph =>
        //if G is accessed we return all resources in the graph as neighbours
        Source.lazyFutureSource(() => graphResourcesIndex.resources(graph).map(x => Source.fromIterator(() => x.iterator)))
          .map(x => TypedDataNode(x._1))
          .mapAsyncUnordered(8)(resource => resourceDescriptions(resource.uri, graph).toDescMap.map { case (tags, createdAt, lastModified) =>
            Neighbour(mapper(resource), scoredGraph.accessibleScopes, tags, scoredGraph.score, freq, sources, createdAt, lastModified)
          })
      }
  }

  def fastResourceNeighbours(resource: TripleItem.PrefixedUri): Source[Neighbour, _] = {
    Source.lazyFutureSource(() => resourceIndex.graphs(resource).map(graphs => Source.fromIterator(() => graphs.iterator)))
      .mapAsyncUnordered(1)(getScoredGraph)
      .collect {
        case Some(x) => x
      }
      .flatMapMerge(32, graph => {
        resourceNeighboursForGraph(resource, graph).map(x => Neighbour(x, graph.accessibleScopes, Map.empty, graph.score, 1, Set(resource), None, None))
      })
  }

  def resourceNeighbours(resource: TripleItem.PrefixedUri): Source[Neighbour, _] = {
    //get all graphs where resource R occurs.
    //we use flatMapConcat (non-parallel flat map), because graph resource are already loaded (during scoring computing)
    //so the flatMap should be fast because it is loading from memory
    resourceGraphs(resource).flatMapConcat(graph => {
      //if R is in graph G, then G is neighbour of R
      resourceNeighboursForGraph(resource, graph)
        .map(_ -> graph)
        .concat(Source.single(ResourceRelation.GraphRelation[TypedDataNode](graph.id) -> graph))
    }).mapAsyncUnordered(8) { case (resourceRelation, graph) =>
      //we create neighbour object from relation and graph
      //we do it in parallel because we need to resolve resource tags which are saved in cassandra
      if (resourceRelation.isInstanceOf[ResourceRelation.GraphRelation[_]]) {
        Future.successful(Neighbour(resourceRelation, graph.accessibleScopes, Map(Tag.Semantic.Map -> 1), graph.score, 1, Set(resource), Some(graph.createdAt), Some(graph.lastModified)))
      } else {
        resourceDescriptions(resourceRelation.target.uri, graph.id.id).toDescMap.map { case (tags, createdAt, lastModified) =>
          Neighbour(resourceRelation, graph.accessibleScopes, tags, graph.score, 1, Set(resource), createdAt, lastModified)
        }
      }
    }
  }

}

object InternalGraphOps {

  private val instantOrdering: Ordering[Instant] = Ordering.fromLessThan[Instant](_.isBefore(_))
  private val optionalInstantOrdering: Ordering[Option[Instant]] = Ordering.Option(instantOrdering)

  case class Neighbour(relation: ResourceRelation[TripleItem.PrefixedUri, TypedDataNode], scopes: Set[Scope], tags: Map[Tag, Int], maxMatch: Double, freq: Int, sources: Set[TripleItem.PrefixedUri], createdAt: Option[Instant], lastModified: Option[Instant]) {
    private def toStags: Seq[Tag.Semantic] = tags.view.collect {
      case (x: Tag.Semantic, c) => x -> c
    }.toSeq.sortBy(-_._2).map(_._1)

    def score: Double = maxMatch * relation.weight + freq

    def toRelatedNode(implicit resourceIndex: ResourceIndex, ec: ExecutionContext): Future[Option[Path.RelatedNodeTo]] = {
      val (labels, meta) = relation.target match {
        case TypedDataNode.Resource(uri) => resourceIndex.labels(uri) -> Some(Path.SemanticTypesAdditionalData(toStags))
        case graph: TypedDataNode.Graph => GraphIndex.get(graph.id).map(_.value) match {
          case Some(graph) => Future.successful(List(TripleItem.Text(graph.name))) -> Some(Path.GraphAdditionalData(graph.owner, graph.workspace))
          case None => Future.successful(Nil) -> None
        }
      }
      labels.map { labels =>
        if (labels.nonEmpty) {
          Some(Path.RelatedNodeTo(relation.target.uri, sources, labels, scopes, meta.map(_ :+ Path.RelationTypeAdditionalData(relation.relationType))))
        } else {
          None
        }
      }
    }

    def +(x: Neighbour): Neighbour = Neighbour(if (x.relation.weight > relation.weight) x.relation else relation, scopes ++ x.scopes, tags.merge(x.tags)(_ + _), math.max(maxMatch, x.maxMatch), freq + x.freq, sources ++ x.sources, (createdAt.iterator ++ x.createdAt.iterator).minOption(instantOrdering), (lastModified.iterator ++ x.lastModified.iterator).maxOption(instantOrdering))
  }

  def neighbourOrderingFor(sort: Iterable[RelatedNodesSortBy]): Ordering[Neighbour] = {
    val sortBy = if (sort.isEmpty) Seq(RelatedNodesSortBy(RelatedNodesSortBy.Type.SCORE, desc = true)) else sort.toSeq
    sortBy.map { x =>
      val ord = x.`type` match {
        case RelatedNodesSortBy.Type.SCORE => Ordering.by[Neighbour, Double](x => x.score)
        case RelatedNodesSortBy.Type.CREATED => Ordering.by[Neighbour, Option[Instant]](_.createdAt)(optionalInstantOrdering)
        case RelatedNodesSortBy.Type.MODIFIED => Ordering.by[Neighbour, Option[Instant]](_.lastModified)(optionalInstantOrdering)
      }
      if (x.desc) ord.reverse else ord
    }.reduceLeft(_.orElse(_))
  }

  implicit class PimpedDescriptionsSource(val x: Source[Description, _]) extends AnyVal {
    def toDescMap(implicit materializer: Materializer, ec: ExecutionContext): Future[(Map[Tag, Int], Option[Instant], Option[Instant])] = {
      val ((tags, createdAt), lastModified) = x.divertToMat(
          Flow[Description].collectType[Tag].toMat(Sink.fold(Map.empty[Tag, Int])(_.updatedWith(_)(_.map(_ + 1).orElse(Some(1)))))(Keep.right),
          _.isInstanceOf[Tag]
        )(Keep.right)
        .divertToMat(
          Flow[Description].collectType[Metadata.CreatedAt].toMat(Sink.fold(Option.empty[Instant])((current, value) => Some(current.fold(value.timestamp)(timestamp => if (value.timestamp.isBefore(timestamp)) value.timestamp else timestamp))))(Keep.right),
          _.isInstanceOf[Metadata.CreatedAt]
        )(Keep.both)
        .divertToMat(
          Flow[Description].collectType[Metadata.LastModified].toMat(Sink.fold(Option.empty[Instant])((current, value) => Some(current.fold(value.timestamp)(timestamp => if (value.timestamp.isAfter(timestamp)) value.timestamp else timestamp))))(Keep.right),
          _.isInstanceOf[Metadata.LastModified]
        )(Keep.both)
        .toMat(Sink.ignore)(Keep.left)
        .run()
      tags.flatMap(tags => createdAt.flatMap(createdAt => lastModified.map(lastModified => (tags, createdAt, lastModified))))
    }
  }

  case class ScoredGraph(id: TypedDataNode.Graph, accessibleScopes: Set[Scope], score: Double, createdAt: Instant, lastModified: Instant)

}
