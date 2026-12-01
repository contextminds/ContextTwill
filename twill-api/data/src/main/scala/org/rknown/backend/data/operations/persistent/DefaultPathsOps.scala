package org.rknown.backend.data.operations.persistent

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.core.models.Path.{DirectPath, RelatedTag}
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{BoostingResource, RelatedNodesSortBy, Tag}
import org.rknown.backend.core.rdf.Triple.{PimpedModel, RdfTriple, StringTriple}
import org.rknown.backend.core.rdf.{Ontology, Prefix, Triple, TripleItem}
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.util.{Boosted, TopKQueue}
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.fulltext.Fulltext.NoFulltext
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.operations.PathsOps
import org.rknown.backend.data.operations.data.InternalGraphOps.{Neighbour, neighbourOrderingFor}
import org.rknown.backend.data.operations.data._
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.index.{DirectRelationIndex, GraphIndex, GraphResourcesIndex, ResourceIndex}
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository

import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 27. 11. 2017.
  */
class DefaultPathsOps private[operations](implicit ec: ExecutionContext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, directRelationIndex: DirectRelationIndex, materializer: Materializer, fulltext: Fulltext) extends PathsOps {

  private def resourceToUri(resource: String): TripleItem.PrefixedUri = TripleItem.LongUri(resource).toPrefixed(Prefix.mainPrefixes)

  private def resourcesToUris(resources: Iterable[String]): Set[TripleItem.PrefixedUri] = resources.iterator.map(resourceToUri).toSet

  /*def resourcesBetween(user: User, graphResources: Set[String], permissions: Permissions, scopes: Set[Scope]): Future[Seq[Path.RelatedNode]] = {
    val resourcesUris = resourcesToUris(graphResources)
    val graphOps = InternalGraphOps(user, permissions, scopes)
    val internal = new ResourcesBetweenOperations.Internal(resourcesUris, graphOps)
    val dbpedia = if (scopes(Scope.Dbpedia)) {
      new ResourcesBetweenOperations.Dbpedia(resourcesUris)
    } else {
      DataOperation[ResourcesBetweenOperations.Result, DataSource.Dbpedia](Nil, DataSource.Dbpedia)
    }
    (internal + dbpedia).perform(new ResourcesBetweenOperations.Merger)
  }*/

  def resolveSameAsResources(user: User, permissions: Permissions, scope: Scope, sources: Iterable[String], target: String, newLabel: Option[String]): Future[NoData] = {
    val targetUri = resourceToUri(target)
    val sourcesUris = resourcesToUris(sources) + targetUri
    val sourceIdentifiers = sourcesUris.asInstanceOf[Set[TripleItem.Identifier]]
    //if scope is workspace, then the user must be admin of the workspace
    //if scope is user, then we change sources only within the user workspace
    //otherwise, we can not replace any sources
    val (granted, graphItemFilter) = scope match {
      case Scope.User => (true, (g: GraphItem) => g.workspace.isEmpty && user.id.hasSameIdAs(g.owner))
      case Scope.Workspace(workspace) =>
        (permissions.workspaces.get(workspace).exists(_.role >= Role.Admin), (g: GraphItem) => g.workspace.contains(workspace))
      case _ => false -> ((_: GraphItem) => false)
    }
    //if new label is defined then we delete all sources triples with old label
    val tripleFilter = (triple: RdfTriple) => triple.predicate != Ontology.`rdfs:label` || !sourceIdentifiers(triple.subject)
    if (granted) {
      //permissions granted, we do replacing in stream.
      //first we need to get target resource label
      (newLabel match {
        case Some(value) => Future.successful(Option(value))
        case None => resourceIndex.labels(targetUri).map(_.headOption.map(_.value))
      }).flatMap {
        case Some(newLabel) =>
          //triple of new label
          val newLabelTriple = Triple(targetUri, Ontology.`rdfs:label`, TripleItem.Text(newLabel))
          Source(sourcesUris).mapAsyncUnordered(16) { source =>
              //first we load all graphs where sources occur
              resourceIndex.graphs(source)
            }.statefulMapConcat(() => {
              //we do not want any duplicates in graphs
              val cache = collection.mutable.Set.empty[Long]
              graphs => graphs.view.filter(x => !cache(x.idNumber)).tapEach(x => cache.add(x.idNumber))
            }).filter(graphItemFilter) //we filter only valid graphs which are accessible based on scope and permissions.
            .mapAsyncUnordered(2) { graphItem =>
              //load whole model of a graph to memory
              Future {
                PersistentGraphRepository.getModel(graphItem).flatMap(_.model).map(x => graphItem -> x.triples)
              }
            }.collect {
              case Some(x) => x
            }.map { case (graphItem, model) =>
              //create a new model with replaced sources and the new label
              val newModel = model.iterator.filter(tripleFilter).map { triple =>
                val replaceSubject = sourceIdentifiers(triple.subject)
                val replaceObject = triple.`object` match {
                  case identifier: TripleItem.Identifier => sourceIdentifiers(identifier)
                  case _ => false
                }
                if (replaceSubject && replaceObject) {
                  triple.copy(subject = targetUri, `object` = targetUri)
                } else if (replaceSubject) {
                  triple.copy(subject = targetUri)
                } else if (replaceObject) {
                  triple.copy(`object` = targetUri)
                } else {
                  triple
                }
              }.concat(Iterator(newLabelTriple)).distinct.toSeq
              (graphItem, model, newModel)
            }.mapAsyncUnordered(4) { case (graphItem, model, newModel) =>
              //save the new model and reindex new/old triples
              Future {
                //save new model to disk
                val updatedGraphItem = PersistentGraphRepository.saveModel(graphItem, newModel)
                GraphIndex.put(updatedGraphItem.idNumber, updatedGraphItem)
                //add changes to the index but no updates in fulltext
                //- it is due to performace, we do not want to update same resource many times within fulltext
                resourceIndex.addModel(graphItem.id, newModel, Some(model), waitForFulltextIndexing = false)(NoFulltext)
              }.flatten
            }.run().flatMap { _ =>
              //finally we need to change labels in index for target resource (labels are not automaticaly changing in the index if it is updated within map changing)
              resourceIndex.updateLabels(targetUri, List(newLabelTriple.`object`))
              //now we update all sources in fulltext
              //in this place we use fulltext.delete, because if a resource is not deleted, the fulltext.save is used directly in the delete function
              fulltext.delete(sourcesUris, forced = false)
            }.map(_ => NoData)
        case None => Future.successful(NoData)
      }
    } else {
      //we have no permissions to replace sources
      Future.successful(NoData)
    }
  }

  private def relatedNeighbours(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts): Future[Iterable[Neighbour]] = {
    val mainResourcesUris = resources.view.map(_.map(resourceToUri)).distinctBy(_.value).toList
    val boostingResourcesUris = boostingResources.view.map(_.map(resourceToUri)).distinctBy(_.resource.value).toList
    val (userTypes, stags) = types.splitTags
    val (notUserTypes, notStags) = notTypes.splitTags
    RelatedConceptsOperations.searchRelatedConcepts(mainResourcesUris, boostingResourcesUris, userTypes, notUserTypes, stags, notStags, user, permissions, scopes.asInstanceOf[Set[Scope]], options)
  }

  def relatedNodes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts, sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]] = {
    relatedNeighbours(user, resources, boostingResources, types, notTypes, permissions, scopes, options).map { res =>
      //we take N best scored neighbours from all found neighbours
      //      println(s"total ${aggregatedNeighbours.main.size}")
      //      aggregatedNeighbours.main.values.foreach(println)
      val result = new TopKQueue[Neighbour](limit, false)(neighbourOrderingFor(sort))
      res.foreach(result.enqueue)
      result.dequeueAll.foldLeft(List.empty[Neighbour])((res, x) => x :: res)
    }.flatMap { res =>
      Source(res).mapAsync(16)(_.toRelatedNode).collect {
        case Some(x) => x
      }.runWith(Sink.collection[Path.RelatedNodeTo, List[Path.RelatedNodeTo]])
    }
  }

  def relatedTypes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts): Future[Seq[Path.RelatedTag]] = {
    relatedNeighbours(user, resources, boostingResources, types, notTypes, permissions, scopes, options).map { res =>
      val hmap = collection.mutable.Map.empty[Tag, (Int, Double)]
      for (neighbour <- res.iterator) {
        for (tag <- neighbour.tags.keys) {
          hmap.updateWith(tag)(_.orElse(Some(0 -> 0.0)).map { case (freq, score) =>
            (freq + 1) -> math.max(score, neighbour.relation.weight * neighbour.maxMatch + neighbour.freq)
          })
        }
      }
      val result = new TopKQueue[(Tag, (Int, Double))](limit, false)(Ordering.by(x => -x._2._1 -> -x._2._2))
      hmap.foreach(result.enqueue)
      result.dequeueAll.foldLeft(List.empty[RelatedTag])((res, x) => RelatedTag(x._1, x._2._1) :: res)
    }
  }

  def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, permissions: Permissions, scopes: Set[LocalScope]): Source[DirectPath, NotUsed] = {
    val resourcesUris = resourcesToUris(graphResources)
    val processedExclude = exclude.map(x => Set(resourceToUri(x.subject), resourceToUri(x.`object`)))
    Source.futureSource(
      PathsOperations.findTopKPaths(resourcesUris, processedExclude, limit, user, permissions, scopes)
        .map(Source(_))
    ).mapMaterializedValue(_ => NotUsed)
  }
  //  def pathsBetween(user: User, resource: String, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, permissions: Permissions, scopes: Set[Scope]): Future[Path.SimplePaths] = {
  //    val resourceUri = resourceToUri(resource)
  //    val resourcesUris = resourcesToUris(graphResources)
  //    val processedExclude = exclude.map(_.toEdgeTriple)
  //    val graphOps = InternalGraphOps(user, permissions, scopes)
  //    val internal = new PathsBetweenOperations.Internal(resourceUri, resourcesUris, processedExclude, directOnly, limit, graphOps)
  //    val dbpedia = if (scopes(Scope.Dbpedia)) {
  //      new PathsBetweenOperations.Dbpedia(resourceUri, resourcesUris, processedExclude, directOnly, limit)
  //    } else {
  //      DataOperation[PathsBetweenOperations.Result, DataSource.Dbpedia](Nil, DataSource.Dbpedia)
  //    }
  //    (internal + dbpedia).perform(new GraphPathsBetweenOperations.Merger(limit))
  //  }
  //
  //  def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, permissions: Permissions, scopes: Set[Scope]): Future[Path.SimplePaths] = {
  //    val resourcesUris = resourcesToUris(graphResources)
  //    val processedExclude = exclude.map(_.toEdgeTriple)
  //    val graphOps = InternalGraphOps(user, permissions, scopes)
  //    val internal = new GraphPathsBetweenOperations.Internal(resourcesUris, processedExclude, directOnly, limit, graphOps)
  //    val dbpedia = if (scopes(Scope.Dbpedia)) {
  //      new GraphPathsBetweenOperations.Dbpedia(resourcesUris, processedExclude, directOnly, limit)
  //    } else {
  //      DataOperation[PathsBetweenOperations.Result, DataSource.Dbpedia](Nil, DataSource.Dbpedia)
  //    }
  //    (internal + dbpedia).perform(new GraphPathsBetweenOperations.Merger(limit))
  //  }
  //
  //  def relatedTypes(user: User, graphResources: Set[String], permissions: Permissions, scopes: Set[Scope], options: Options.RelatedTypes): Future[Seq[Tag]] = {
  //    val resourcesUris = resourcesToUris(graphResources)
  //    val graphOps = InternalGraphOps(user, permissions, scopes)
  //    val internal = new RelatedTypesOperations.Internal(resourcesUris, graphOps, options)
  //    val dbpedia = if (scopes(Scope.Dbpedia)) {
  //      new RelatedTypesOperations.Dbpedia(resourcesUris)
  //    } else {
  //      DataOperation[RelatedTypesOperations.Result, DataSource.Dbpedia](Nil, DataSource.Dbpedia)
  //    }
  //    (internal + dbpedia).perform(new RelatedTypesOperations.Merger)
  //  }
}
