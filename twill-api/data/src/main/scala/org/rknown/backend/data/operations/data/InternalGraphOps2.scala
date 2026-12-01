//package org.rknown.backend.data.operations.data
//
//import org.apache.pekko.NotUsed
//import org.apache.pekko.stream.Materializer
//import org.apache.pekko.stream.scaladsl.Source
//import org.rknown.backend.core.models._
//import org.rknown.backend.core.models.data.{ResourceRelation, Tag}
//import org.rknown.backend.core.rdf.TripleItem
//import org.rknown.backend.core.util.Boosted
//import org.rknown.backend.data.models.Options.RelatedConcepts.{RelationType, ResultType}
//import org.rknown.backend.data.models.Scores.InternalPathScore
//import org.rknown.backend.data.operations.data.InternalGraphOps.{GraphNeighbour, Neighbour, PimpedScoredGraphs, ResourceOrderedScoredGraphs, ScoredGraphs, ScoredNode}
//import org.rknown.backend.data.repository.GraphItem
//import org.rknown.backend.data.repository.index.{GraphIndex, GraphResourcesIndex, ResourceIndex}
//
//import scala.concurrent.{ExecutionContext, Future}
//
//class InternalGraphOps private(user: User, permissions: Permissions, scopes: Set[Scope])(implicit ec: ExecutionContext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, materializer: Materializer) {
//
//  def scoredGraphs(mainResources: Iterable[Boosted[TypedDataNode]], otherResources: Iterable[Boosted[TypedDataNode]]): Future[ScoredGraphs] = {
//    def graphsSource(resources: Iterable[Boosted[TypedDataNode]], filter: GraphItem => Boolean): Source[Boosted[Long], NotUsed] = Source.fromIterator(() => resources.iterator).flatMapMerge(128, { x =>
//        val graphForGraphResource = List(x.value).collect {
//          case TypedDataNode.Graph(graph) => GraphIndex.get(graph)
//        }.flatten.map(x ~> _.value)
//        Source.futureSource(resourceIndex.graphs(x.value.uri).map(graphs => Source.fromIterator(() => graphs.view.map(x ~> _).iterator)))
//          .concat(Source(graphForGraphResource))
//      }).filter(x => filter(x.value))
//      .map(_.map(_.idNumber))
//    //main phase
//    graphsSource(mainResources, _.accessibleScopes(user, permissions, scopes).nonEmpty)
//      .runFold(Map.empty[Long, Double])((hmap, x) => hmap.updatedWith(x.value)(_.orElse(Some(0.0)).map(_ + x.boost)))
//      .flatMap { hmap =>
//        //boosting phase
//        if (otherResources.isEmpty) {
//          Future.successful(hmap)
//        } else {
//          graphsSource(otherResources, x => hmap.contains(x.idNumber))
//            .runFold(hmap)((hmap, x) => hmap.updatedWith(x.value)(_.orElse(Some(0.0)).map(_ + x.boost)))
//        }
//      }
//  }
//
//  def resourceGraphs(resource: TypedDataNode): Future[Iterable[(Long, Set[Scope])]] = {
//    (resource match {
//      case TypedDataNode.Resource(resource) => resourceIndex.graphs(resource)
//      case TypedDataNode.Graph(graph) => Future.successful(GraphIndex.get(graph).map(_.value).view)
//    }).map(x => for {
//      graphItem <- x
//      accessibleScopes = graphItem.accessibleScopes(user, permissions, scopes) if accessibleScopes.nonEmpty
//    } yield {
//      graphItem.idNumber -> accessibleScopes
//    })
//  }
//
//  def graphScopes(graph: Long): Set[Scope] = GraphIndex.get(graph).map(_.value.accessibleScopes(user, permissions, scopes)).getOrElse(Set.empty)
//
//  def resourceScopes(resource: TypedDataNode): Future[Set[Scope]] = {
//    resourceGraphs(resource).map(_.map(_._2).reduceOption(_ ++ _).getOrElse(Set.empty))
//  }
//
//  def getNeighbours(orderedResourceGraphs: ResourceOrderedScoredGraphs, exclude: collection.Set[TripleItem.PrefixedUri], types: Set[Tag.User], stags: Set[Tag.Semantic], relationType: RelationType): Source[Neighbour, _] = {
//    val resource = orderedResourceGraphs._1
//    val getNodes = resource match {
//      case TypedDataNode.Resource(resource) => g: Long => graphResourcesIndex.relations(g, resource, relationType).map(_.view.map(x => x -> 0))
//      case TypedDataNode.Graph(graph) => g: Long => if (g == graph) graphResourcesIndex.resources(g).map(_.view.map(x => ResourceRelation.DirectNonRelation(x._1) -> x._2)) else Future.successful(Iterable.empty)
//    }
//
//    def hasTypes(node: TripleItem.PrefixedUri, graph: Long): Future[(Boolean, Set[Tag.Semantic])] = {
//      resourceIndex.descriptions(node, graph).map(x => x.foldLeft(Set.empty[Tag.Semantic] -> Set.empty[Tag.User]) { case ((stags, utags), tag) =>
//        tag match {
//          case stag: Tag.Semantic => (stags + stag) -> utags
//          case utag: Tag.User => stags -> (utags + utag)
//          case _ => stags -> utags
//        }
//      }).map { case (nodeStags, nodeUtags) =>
//        val isValid = (stags.isEmpty || nodeStags.exists(stags)) && (types.isEmpty || nodeUtags.exists(types))
//        isValid -> nodeStags
//      }
//  }
//
//  Source.lazyFutureSource(() => orderedResourceGraphs._2().map(x => Source.fromIterator(() => x.iterator))).flatMapConcat { case ((graph, scopes), maxMatch) =>
//    Source.futureSource(getNodes(graph).map(nodes => Source.fromIterator(() => nodes.iterator).flatMapConcat { case (node, freq) =>
//      Source.futureSource(
//        (if (node.target != resource.uri && !exclude(node.target)) {
//          hasTypes(node.target, graph)
//        } else {
//          Future.successful(false -> Set.empty[Tag.Semantic])
//        }).map(x => if (x._1) Source.single((node, if (freq > 0) Score.MaxScore(freq) else Score.MaxScore(math.floor(maxMatch.value).toInt), scopes, x._2)) else Source.empty)
//      )
//    }))
//  }
//}
//
//private def getGraphNeighbours(orderedResourceGraphs: ResourceOrderedScoredGraphs, scoredGraphs: ScoredGraphs, exclude: collection.Set[TripleItem.PrefixedUri]): Source[GraphNeighbour, _] = {
//  val resource = orderedResourceGraphs._1
//  Source.lazyFutureSource(() => resource match {
//    case _: TypedDataNode.Resource => orderedResourceGraphs._2().map(x => Source.fromIterator(() => x.iterator))
//    case TypedDataNode.Graph(graph) =>
//      graphResourcesIndex.resources(graph)
//        .flatMap(x => this.scoredGraphs(x.view.map(x => Boosted(TypedDataNode.Resource(x._1))), Nil))
//        .flatMap(_.orderedGraphs(true)(this, ec)())
//        .map(x => Source.fromIterator(() => x.iterator.map(x => x._1 -> Score.MaxScore(x._2.value + scoredGraphs.getOrElse(x._1._1, 0.0)))))
//  }).filter { case ((graph, _), _) =>
//    val idUri = TypedDataNode.Graph(graph).uri
//    idUri != resource.uri && !exclude(idUri)
//  }.map { case ((graph, scopes), maxMatch) =>
//    (graph, Score.MaxScore(math.floor(maxMatch.value).toInt), scopes)
//  }
//}
//
//private def resourceRelationFrequencyScore(resourceRelation: ResourceRelation[_, _]): Int = resourceRelation.weight
//
//def getTopKNeighbours(resource: TypedDataNode, exclude: collection.Set[TripleItem.PrefixedUri], types: Set[Tag.User], stags: Set[Tag.Semantic], scoredGraphs: ScoredGraphs, limit: Int, relationType: RelationType, resultType: ResultType): Future[collection.Map[TypedDataNode, ScoredNode]] = {
//  val orderedScoredGraphs = scoredGraphs.orderedResourceGraphs(resource, true)(this, ec)
//  val it1 = if (resultType == ResultType.RelatedConcepts || resultType == ResultType.Mixed) {
//    getNeighbours(orderedScoredGraphs, exclude, types, stags, relationType).map(Left(_))
//  } else Source.empty
//  val it2 = if (resultType == ResultType.RelatedMaps || resultType == ResultType.Mixed) {
//    getGraphNeighbours(orderedScoredGraphs, scoredGraphs, exclude).map(Right(_))
//  } else Source.empty
//  it1.interleave(it2, 1).take(limit).runFold(Map.empty[TypedDataNode, ScoredNode]) { (nodesMap, neighbour) =>
//    val (resource, maxMatch, scopes, stags) = neighbour.fold(x => (Left(x._1), x._2, x._3, x._4), x => (Right(x._1), x._2, x._3, Set.empty[Tag.Semantic]))
//    resource match {
//      case Left(resource) =>
//        val resourceNodeType = TypedDataNode.Resource(resource.target)
//        nodesMap.updatedWith(resourceNodeType) {
//          case Some(x) =>
//            val newScopes = x.value._2 ++ scopes
//            val newStags = stags.foldLeft(x.value._3)((res, stag) => res.updatedWith(stag)(_.map(_ + 1).orElse(Some(1))))
//            Some(Path.Node((resourceNodeType, newScopes, newStags), InternalPathScore(x.score.maxMatch, Score.MaxScope(newScopes), x.score.frequency.value + resourceRelationFrequencyScore(resource))))
//          case None =>
//            Some(Path.Node((resourceNodeType, scopes, stags.iterator.map(_ -> 1).toMap), InternalPathScore(maxMatch, Score.MaxScope(scopes), resourceRelationFrequencyScore(resource))))
//        }
//      case Right(graph) =>
//        val graphNodeType = TypedDataNode.Graph(graph)
//        nodesMap.updated(graphNodeType, Path.Node((graphNodeType, scopes, Map.empty[Tag.Semantic, Int]), InternalPathScore(maxMatch, Score.MaxScope(scopes), 1)))
//    }
//  }
//}
//
////  def enhanceResources(resources: IndexedSeq[ScoredNode], exclude: Set[TripleItem.PrefixedUri], types: Set[Tag.User], stags: Set[Tag.Semantic], scoredGraphs: ScoredGraphs, limit: Int, strongOnly: Boolean, resultType: ResultType): Future[collection.Map[TypedDataNode, (ScoredNode, Set[TripleItem.PrefixedUri])]] = {
////    if (resources.size < limit) {
////      val enhancedExclude = exclude ++ resources.iterator.map(_.value._1).collect {
////        case TypedDataNode.Resource(resource) => resource
////        case x: TypedDataNode.Graph => x.uri
////      }
////      val atomicSize = new AtomicInteger(0)
////      Source.fromIterator(() => resources.sorted.iterator.map(_.value._1).collect {
////          case x: TypedDataNode.Resource => x
////        }).flatMapConcat { resource =>
////          Source.futureSource(getTopKNeighbours(resource, enhancedExclude, types, stags, scoredGraphs, 1000, strongOnly, resultType).map(x => Source.fromIterator(() => x.iterator.map(resource -> _))))
////        }.statefulMap(() => collection.mutable.Map.empty[TypedDataNode, (ScoredNode, Set[TripleItem.PrefixedUri])])({ case (res, (resource, (k, v))) =>
////          res.get(k) match {
////            case Some((x, relatedResources)) => res.put(k, Path.Node(x.value._1 -> (x.value._2 ++ v.value._2), x.score :+ v.score) -> (relatedResources + resource.uri))
////            case None => res.put(k, v -> Set(resource.uri))
////          }
////          atomicSize.set(res.size)
////          res -> res
////        }, _ => None)
////        .takeWhile(x => x.size + resources.size < limit)
////        .runWith(Sink.lastOption[collection.Map[TypedDataNode, (ScoredNode, Set[TripleItem.PrefixedUri])]])
////        .map(_.getOrElse(Map.empty))
////    } else {
////      Future.successful(Map.empty)
////    }
////  }
//
////  private def resourceRelationToTriple(source: TripleItem.PrefixedUri, relation: ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]): (TripleItem.PrefixedUri, TripleItem.PrefixedUri, TripleItem.PrefixedUri) = {
////    relation match {
////      case ResourceRelation.Direct(p, o) => (source, p, o)
////      case ResourceRelation.Inversed(p, o) => (o, p, source)
////      case ResourceRelation.DirectNonRelation(o) => (source, Ontology.`cm:relatedTo`, o)
////      case ResourceRelation.InversedNonRelation(o) => (o, Ontology.`cm:relatedTo`, source)
////    }
////  }
//
////  private def neighbourToPath(source: TripleItem.PrefixedUri)(x: Neighbour): ScoredPath = {
////    val triple = resourceRelationToTriple(source, x._1)
////    Path(source, x._1.target, Vector(Path.Edge(triple._2, triple._1, triple._3)), InternalPathScore(x._2, Score.MaxScope(x._3), 1)) -> x._3
////  }
//
////  def getNeighboursPaths(resource: TripleItem.PrefixedUri, exclude: Set[TripleItem.PrefixedUri], types: Set[Tag.User], stags: Set[Tag.Semantic], scoredGraphs: ScoredGraphs, filter: ScoredPath => Boolean = _ => true): Iterator[ScoredPath] = {
////    getNeighbours(scoredGraphs.orderedResourceGraphs(TypedDataNode.Resource(resource), false)(this), exclude, types, stags, true)
////      .map(neighbourToPath(resource))
////      .filter(filter)
////      .groupBy(_._1.edges.head)
////      .valuesIterator
////      .map(_.reduce((path1, path2) => path1._1.copy(score = path1._1.score :+ path2._1.score) -> (path1._2 ++ path2._2)))
////  }
//
//}
//
//object InternalGraphOps {
//
//  type ScoredGraphs = Map[Long, Double]
//  private type OrderedScoredGraphs = () => Future[Iterable[((Long, Set[Scope]), Score.MaxScore[Double])]]
//  type ResourceOrderedScoredGraphs = (TypedDataNode, OrderedScoredGraphs)
//  type ScoredNode = Path.Node[(TypedDataNode, Set[Scope], Map[Tag.Semantic, Int]), InternalPathScore]
//  type Neighbour = (ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri], Score.MaxScore[Int], Set[Scope], Set[Tag.Semantic])
//  type GraphNeighbour = (Long, Score.MaxScore[Int], Set[Scope])
//  //type ScoredPath = (Path[TripleItem.PrefixedUri, InternalPathScore], Set[Scope])
//
//  def apply(user: User, permissions: Permissions, scopes: Set[Scope])(implicit ec: ExecutionContext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, materializer: Materializer): InternalGraphOps = new InternalGraphOps(user, permissions, scopes)
//
//  //  implicit class PimpedScoredPath(val scoredPath: ScoredPath) extends AnyVal {
//  //    def toEdgeTriple: Option[EdgeTriple] = {
//  //      for {
//  //        edge <- scoredPath._1.edges.headOption
//  //        predicateLabel <- DirectRelationIndex.get(edge.value)
//  //      } yield {
//  //        Triple(edge.source, predicateLabel, edge.target)
//  //      }
//  //    }
//  //  }
//
//  implicit class PimpedScoredGraphs(val scoredGraphs: ScoredGraphs) extends AnyVal {
//    private def orderedScoredGraphs(sort: Boolean, f: () => Future[Iterable[((Long, Set[Scope]), Score.MaxScore[Double])]])(implicit ec: ExecutionContext) = {
//      if (sort) {
//        val cached = f().map(_.toSeq.sortBy(_._2))
//        () => cached
//      } else {
//        () => f()
//      }
//    }
//
//    def orderedGraphs(sort: Boolean)(implicit igo: InternalGraphOps, ec: ExecutionContext): OrderedScoredGraphs = {
//      def mapped(): Future[Iterable[((Long, Set[Scope]), Score.MaxScore[Double])]] = Future.successful(scoredGraphs.view.map { case (id, score) =>
//        (id -> igo.graphScopes(id)) -> Score.MaxScore(score)
//      })
//
//      orderedScoredGraphs(sort, mapped)
//    }
//
//    def orderedResourceGraphs(resource: TypedDataNode, sort: Boolean)(implicit igo: InternalGraphOps, ec: ExecutionContext): ResourceOrderedScoredGraphs = {
//      def mapped(): Future[Iterable[((Long, Set[Scope]), Score.MaxScore[Double])]] = igo.resourceGraphs(resource).map(_.map(x => x -> Score.MaxScore(scoredGraphs.getOrElse(x._1, 0.0))))
//
//      resource -> orderedScoredGraphs(sort, mapped)
//    }
//  }
//
//}