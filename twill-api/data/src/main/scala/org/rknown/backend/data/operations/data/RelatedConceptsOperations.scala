package org.rknown.backend.data.operations.data

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.ResourceRelation.GraphRelation
import org.rknown.backend.core.models.data.TripleOps.PimpedTripleItemPrefixedUri
import org.rknown.backend.core.models.data.{BoostingResource, ResourceRelation, Tag}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.operations.data.InternalGraphOps.Neighbour
import org.rknown.backend.data.repository.index.{GraphResourcesIndex, ResourceIndex}

import scala.concurrent.{ExecutionContext, Future}

object RelatedConceptsOperations {

  private implicit class PimpedNeighbourSource(val x: Source[Neighbour, NotUsed]) extends AnyVal {
    def toAggregatedNeighbours()(implicit mat: Materializer, graphOps: InternalGraphOps): Future[AggregatedNeighbours] = {
      x.runFold(new AggregatedNeighbours()) { (res, neighbour) =>
        neighbour.relation match {
          case GraphRelation(graph: TypedDataNode.Graph) =>
            //if neighbour is GraphRelation it means the graph G includes source R
            //we add this graph to the cache because in the second stage we want to search R -> G -> N (where G is transparent relation)
            //all neighbours N for graph node G
            res.addGraph(graph.uri, neighbour.sources)
            val graphNode = neighbour.copy(relation = ResourceRelation.DirectNonRelation(graph))
            //if graph G can be valid neighbour (stags filter is empty or has Map and G is not input resource),
            //we add it as neighbour result with direct relation
            if (graphOps.validateNeighbour(graphNode)) res += graphNode
          case _ =>
            //if neighbour is graph node R -> G (is node), then we add G as transparent node for following relations:
            //R -> G -> N where N is in G - this will be found in the second stage
            res.addGraphNodeIfGraph(neighbour)
            res.addGraphSourceChildIfChild(neighbour)
            //if the neighbour is valid we add it into the result map
            if (graphOps.validateNeighbour(neighbour)) res += neighbour
        }
        res
      }
    }


    def toAggregatedNeighbours(zero: collection.mutable.Map[TypedDataNode, Neighbour])(implicit mat: Materializer, graphOps: InternalGraphOps): Future[AggregatedNeighbours] = {
      x.runFold(new AggregatedNeighbours(zero)) { (res, neighbour) =>
        if (graphOps.validateNeighbour(neighbour)) res += neighbour
        res
      }
    }
  }

  private class AggregatedNeighbours(val main: collection.mutable.Map[TypedDataNode, Neighbour] = collection.mutable.Map.empty) {
    private lazy val graphs: collection.mutable.Map[TripleItem.PrefixedUri, Set[TripleItem.PrefixedUri]] = collection.mutable.Map.empty
    private lazy val graphNodes: collection.mutable.Map[Long, Neighbour] = collection.mutable.Map.empty
    private lazy val graphSourceChildren: collection.mutable.Map[TripleItem.PrefixedUri, Neighbour] = collection.mutable.Map.empty

    /**
      * add graph G as the transparent node R -> G (parent) -> N to the cache with maximum 1000 records
      *
      * @param id      graph G id
      * @param sources sources uris R
      */
    def addGraph(id: TripleItem.PrefixedUri, sources: Set[TripleItem.PrefixedUri]): Unit = graphs.updateWith(id)(_.map(_ ++ sources).orElse(if (graphs.size >= 1000) None else Some(sources)))

    /**
      * add graph node G as the transparent node R -> G (neighbour) -> N to the cache with maximum 1000 records
      *
      * @param graphNode graph node
      */
    def addGraphNodeIfGraph(graphNode: Neighbour): Unit = graphNode.relation.target match {
      case graph: TypedDataNode.Graph => graphNodes.updateWith(graph.id)(_.map(_ + graphNode).orElse(if (graphNodes.size >= 1000) None else Some(graphNode)))
      case _ =>
    }

    /**
      * add resource child R of source parent graph G as the transparent node G1 (source graph) -> R -> G2 (related graph) to the cache with maximum 1000 records
      *
      * @param neighbour resource child R of graph source G
      * @param graphOps  graphOps
      */
    def addGraphSourceChildIfChild(neighbour: Neighbour)(implicit graphOps: InternalGraphOps): Unit = if (graphOps.shouldSearchForRelatedMaps && neighbour.sources.exists(_.isObjectGraph)) {
      graphSourceChildren.updateWith(neighbour.relation.target.uri)(_.map(_ + neighbour).orElse(if (graphSourceChildren.size >= 1000) None else Some(neighbour)))
    }

    /**
      * Get transparent neighbours source: G1 (source is graph) -> R (child resource) -> G2 (related graph)
      *
      * @param graphOps graphOps
      * @return
      */
    def graphSourceChildrenToGraphsSource(implicit graphOps: InternalGraphOps): Source[Neighbour, NotUsed] =
      Source.fromIterator(() => graphSourceChildren.iterator).flatMapMerge(16, { case (uri, child) =>
        graphOps.resourceGraphs(uri).map(graph => Neighbour(child.relation.mapTarget(_ => graph.id), graph.accessibleScopes, Map(Tag.Semantic.Map -> 1), math.max(child.maxMatch, graph.score), child.freq, child.sources, Some(graph.createdAt), Some(graph.lastModified)))
      })

    /**
      * Get transparent neighbours source: R -> G (parent) -> N (neighbour of G)
      *
      * @param graphOps graphOps
      * @return
      */
    def graphsToNeighboursSource(implicit graphOps: InternalGraphOps): Source[Neighbour, NotUsed] = Source.fromIterator(() => graphs.iterator).flatMapMerge(16, { case (graphId, sources) =>
      graphOps.resourceNeighbours(graphId).map(_.copy(sources = sources))
    })

    /**
      * Get transparent neighbours source: R -> G (graph node neighbour) -> N (child of G)
      *
      * @param graphOps graphOps
      * @return
      */
    def graphNodesToResourceChildrenSource(implicit graphOps: InternalGraphOps): Source[Neighbour, NotUsed] = Source.fromIterator(() => graphNodes.iterator).flatMapMerge(16, { case (graphId, aggregatedNeighbour) =>
      graphOps.graphResources(graphId, aggregatedNeighbour.sources, aggregatedNeighbour.freq, resource => aggregatedNeighbour.relation.mapTarget(_ => resource))
    })

    /**
      * merge two neighbours to one and save it into the main cache with maximum 10000 recors
      *
      * @param neighbour neighbour
      */
    def +=(neighbour: Neighbour): Unit = main.updateWith(neighbour.relation.target)(_.map(_ + neighbour).orElse(if (main.size >= 10000) None else Some(neighbour)))
  }

  def searchRelatedConcepts(resources: Seq[Boosted[TripleItem.PrefixedUri]], boostingResources: Seq[BoostingResource[TripleItem.PrefixedUri]], types: Set[Tag.User], notTypes: Set[Tag.User], stags: Set[Tag.Semantic], notStags: Set[Tag.Semantic], user: User, permissions: Permissions, scopes: Set[Scope], options: Options.RelatedConcepts)(implicit ec: ExecutionContext, mat: Materializer, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex): Future[Iterable[Neighbour]] = {
    implicit val graphOps: InternalGraphOps = new InternalGraphOps(user, permissions, scopes, resources, boostingResources, types, notTypes, stags, notStags, options, true)
    //for each resource do in parallel: find resource neighbours
    Source(resources).map(x => TypedDataNode(x.value)).flatMapMerge(16, resource => {
      //all neighbours of resource R in all graphs where the resource occurs: direct, two hops, weak, graph
      //we add graph resource for each graph where R occurs (R in G => G in Neighbours)
      val relatedNeighbours = graphOps.resourceNeighbours(resource.uri)
      resource match {
        //if resource is Graph resource, then neighbours of the graph G are also all resources in G
        case graphResource: TypedDataNode.Graph => relatedNeighbours.concat(
          graphOps.graphResources(graphResource.id, Set(graphResource.uri), 1, ResourceRelation.DirectNonRelation(_))
        )
        case _ => relatedNeighbours
      }
    }).toAggregatedNeighbours().flatMap { aggregatedNeighbours =>
      //we aggregate all neighbours to neighbours Map (two same neighbours are merged together and score is increased)
      //now we start stage 2 where transparent resources are resolved:
      //R -> G (parent) -> N (neighbour of G) => R -> N
      //R -> G (neighbour node graph) -> N (child of G) => R -> N
      //G1 (source is graph) -> R (child resource) -> G2 (related graph) => G1 -> G2
      aggregatedNeighbours.graphsToNeighboursSource
        .concat(aggregatedNeighbours.graphNodesToResourceChildrenSource)
        .concat(aggregatedNeighbours.graphSourceChildrenToGraphsSource)
        //finally we aggregate all found resources in stage 2 to main HashMap
        .toAggregatedNeighbours(aggregatedNeighbours.main).map(_.main.values)
    }
  }

}
