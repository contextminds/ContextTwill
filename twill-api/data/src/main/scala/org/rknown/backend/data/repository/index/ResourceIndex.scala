package org.rknown.backend.data.repository.index

import org.apache.jena.rdf.model.Model
import org.apache.pekko.Done
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.models.data.Description
import org.rknown.backend.core.models.data.TripleOps.{PimpedTripleSeq, ResourceFeature, ResourceFeaturesMap}
import org.rknown.backend.core.rdf.Triple.{PimpedModel, RdfTriple}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.persistent.{LabelsRepository, ResourceGraphsDataRepository, ResourceGraphsRepository}

import scala.concurrent.duration.Duration
import scala.concurrent.{ExecutionContext, Future}
import scala.ref.WeakReference

/**
  * Created by Vaclav Zeman on 30. 7. 2020.
  */
class ResourceIndex(labelsRepository: LabelsRepository, resourceGraphsRepository: ResourceGraphsRepository, resourceGraphsDataRepository: ResourceGraphsDataRepository, graphResourcesIndex: GraphResourcesIndex)(implicit _ec: ExecutionContext, _mat: Materializer) {

  private val prefixedUriCache = collection.mutable.WeakHashMap.empty[TripleItem.PrefixedUri, WeakReference[TripleItem.PrefixedUri]]

  def lookup(x: TripleItem.PrefixedUri): TripleItem.PrefixedUri = prefixedUriCache.synchronized {
    prefixedUriCache.getOrElseUpdate(x, WeakReference(x)).get.getOrElse {
      prefixedUriCache.put(x, WeakReference(x))
      x
    }
  }

  private def _loadLabelsFromDisk(k: TripleItem.PrefixedUri): Future[Iterable[TripleItem.Text]] = {
    labelsRepository.get(k).map(_.getOrElse(Nil))
  }

  private object Index extends InnerResourceIndex[TripleItem.PrefixedUri, Long, TripleItem.Text, GraphItem, Description] {
    protected def getGraph(k: Long): Option[GraphItem] = GraphIndex.get(k)

    protected val ec: ExecutionContext = implicitly

    protected val mat: Materializer = implicitly

    protected def saveGraphsToDisk(k: TripleItem.PrefixedUri, v: Iterable[Long]): Future[_] = {
      if (v.isEmpty) {
        resourceGraphsRepository.delete(k)
      } else {
        resourceGraphsRepository.put(k, v)
      }
    }

    protected def saveDescriptionsToDisk(k1: TripleItem.PrefixedUri, k2: Long, v: Iterable[Description]): Future[_] = {
      if (v.isEmpty) {
        resourceGraphsDataRepository.deleteDescriptions(k1, k2)
      } else {
        resourceGraphsDataRepository.putDescriptions(k1, k2, v)
      }
    }

    protected def saveLabelsToDisk(k1: TripleItem.PrefixedUri, v: Iterable[TripleItem.Text]): Future[_] = {
      if (v.isEmpty) {
        labelsRepository.delete(k1)
      } else {
        labelsRepository.put(k1, v)
      }
    }

    protected def loadLabelsFromDisk(k: TripleItem.PrefixedUri): Future[Iterable[TripleItem.Text]] = _loadLabelsFromDisk(k)

    protected def loadGraphsFromDisk(k: TripleItem.PrefixedUri): Future[Iterable[Long]] = resourceGraphsRepository.get(k).map(_.getOrElse(Nil))

    protected def loadDescriptionsFromDisk(k1: TripleItem.PrefixedUri, k2: Long): Future[Set[Description]] = resourceGraphsDataRepository.getDescriptions(k1, k2).map(_.toSet)
  }

  def size: Int = Index.size

  def checkLifetime(lifetime: Duration): Future[_] = {
    Index.checkLifetime(lifetime)
  }

  private def splitFeatures(features: collection.Set[ResourceFeature]) = {
    val relations = features.view.collect {
      case x: ResourceFeature.Relation => x
    }
    val descriptions = features.view.collect {
      case x: ResourceFeature.Description => x
    }
    val labels = features.view.collect {
      case x: ResourceFeature.Label => x
    }
    (relations, descriptions, labels)
  }

  private def deleteResources(graph: Long, resources: Iterable[TripleItem.PrefixedUri]): Future[Done] = {
    Source.fromIterator(() => resources.iterator.map(lookup))
      .mapAsync(16)(resource => Index.remove(resource, graph).flatMap(_ => graphResourcesIndex.removeResource(graph, resource)))
      .run()
  }

  private case class DeleteFeaturesResult(deletedRelations: Boolean, deletedDescriptions: Boolean)

  private def deleteFeatures(resource: TripleItem.PrefixedUri, graph: Long, features: collection.Set[ResourceFeature]): Future[DeleteFeaturesResult] = {
    val (relations, descriptions, _) = splitFeatures(features)
    val res1 = if (relations.nonEmpty) {
      graphResourcesIndex.removeRelations(graph, lookup(resource), relations).map(_ => true)
    } else {
      Future.successful(false)
    }
    val res2 = if (descriptions.nonEmpty) {
      Index.removeDescriptions(lookup(resource), graph, descriptions.map(_.description).to(LazyList)).map(_ => true)
    } else {
      Future.successful(false)
    }
    res1.zip(res2).map(x => DeleteFeaturesResult(x._1, x._2))
  }

  private case class AddFeaturesResult(addedLabels: Boolean, addedRelations: Boolean, addedDescriptions: Boolean)

  private def addFeatures(resource: TripleItem.PrefixedUri, graph: Long, features: collection.Set[ResourceFeature]): Future[AddFeaturesResult] = {
    val (relations, descriptions, labels) = splitFeatures(features)
    val res = if (labels.nonEmpty) {
      Index.addLabels(lookup(resource), graph, labels.map(_.label).to(LazyList)).map(_ => true)
    } else {
      Future.successful(false)
    }
    res.flatMap { x1 =>
      val res2 = if (relations.isEmpty) {
        graphResourcesIndex.addResource(graph, lookup(resource)).map(_ => false)
      } else {
        graphResourcesIndex.addRelations(graph, lookup(resource), relations).map(_ => true)
      }
      res2.flatMap { x2 =>
        val res3 = if (descriptions.nonEmpty) {
          Index.addDescriptions(lookup(resource), graph, descriptions.map(_.description).to(LazyList)).map(_ => true)
        } else {
          Future.successful(false)
        }
        res3.map(x3 => AddFeaturesResult(x1, x2, x3))
      }
    }
  }

  private def updateResources(graphNumber: Long, newResources: ResourceFeaturesMap, oldResources: ResourceFeaturesMap): Future[List[(TripleItem.PrefixedUri, AddFeaturesResult)]] = {
    Source.fromIterator(() => newResources.iterator).mapAsync(16) { case (resource, features) =>
      (oldResources.get(resource) match {
        case Some(oldFeatures) =>
          for {
            dRes <- deleteFeatures(resource, graphNumber, oldFeatures.diff(features))
            aRes <- addFeatures(resource, graphNumber, features.diff(oldFeatures))
          } yield {
            aRes.copy(addedRelations = aRes.addedRelations || dRes.deletedRelations, addedDescriptions = aRes.addedDescriptions || dRes.deletedDescriptions)
          }
        case None =>
          addFeatures(resource, graphNumber, features)
      }).map(resource -> _)
    }.runWith(Sink.collection(List.iterableFactory))
  }

  def addModel(graph: Id.Name, model: Model, oldModel: Option[Model], waitForFulltextIndexing: Boolean)(implicit fulltext: Fulltext): Future[NoData] = {
    addModel(graph, model.triplesIterable, oldModel.map(_.triplesIterable), waitForFulltextIndexing)
  }

  def addModel(graph: Id.Name, model: Iterable[RdfTriple], oldModel: Option[Iterable[RdfTriple]], waitForFulltextIndexing: Boolean)(implicit fulltext: Fulltext): Future[NoData] = {
    val graphNumber = graph.toNumber.map(_.number).get
    val newResources = model.onlyValid.toResourceFeatures()
    val oldResources = oldModel.getOrElse(Nil).onlyValid.toResourceFeatures()
    val deletedIndex = {
      val resourcesToDelete = oldResources.keySet.diff(newResources.keySet)
      //Delete resources in index
      val deleted = deleteResources(graphNumber, resourcesToDelete)
      if (waitForFulltextIndexing) {
        deleted.flatMap(_ => fulltext.delete(resourcesToDelete, waitForFulltextIndexing)).map(_ => Done)
      } else {
        deleted.andThen { x =>
          if (x.isSuccess) {
            //Delete resources in fulltext
            fulltext.delete(resourcesToDelete, forced = false).logFailed()
          }
        }
      }
    }
    //Update altered resources in index
    val updateResponses = deletedIndex.flatMap(_ => updateResources(graphNumber, newResources, oldResources)).flatMap { x =>
      val fulltextSaved = fulltext.save(x.view.filter(x => x._2.addedLabels || x._2.addedDescriptions).map(_._1), waitForFulltextIndexing)
      if (waitForFulltextIndexing) {
        fulltextSaved
      } else {
        fulltextSaved.logFailed()
        Future.successful(())
      }
    }
    updateResponses.map(_ => NoData)
  }

  def deleteModel(graph: Long, model: Model, waitForFulltextIndexing: Boolean)(implicit fulltext: Fulltext): Future[_] = {
    graphResourcesIndex.removeGraph(graph)
    val resourcesToDelete = model.triplesIterable.objectResources
    val deleted = deleteResources(graph, resourcesToDelete)
    //Delete resources in fulltext
    deleted.transformWith { _ =>
      val fulltextDeleted = fulltext.delete(resourcesToDelete, waitForFulltextIndexing)
      if (waitForFulltextIndexing) {
        fulltextDeleted
      } else {
        fulltextDeleted.logFailed()
        Future.successful(())
      }
    }
  }

  //  def resourceExistsInGraph(resource: TripleItem.PrefixedUri, graph: Long): Future[Boolean] = Index.resourceExistsInGraph(lookup(resource), graph)

  def graphs(resource: TripleItem.PrefixedUri): Future[Iterable[GraphItem]] = Index.graphs(lookup(resource))

  def labels(resource: TripleItem.PrefixedUri): Future[List[TripleItem.Text]] = Index.labels(lookup(resource))

  def descriptions(resource: TripleItem.PrefixedUri, graph: Long): Future[Iterable[Description]] = Index.descriptions(lookup(resource), graph)

  def addLabels(resource: TripleItem.PrefixedUri, graph: Long, v: Iterable[TripleItem.Text]): Future[_] = Index.addLabels(lookup(resource), graph, v)

  def updateLabels(resource: TripleItem.PrefixedUri, v: Iterable[TripleItem.Text]): Unit = Index.updateLabels(resource, v)

  /*def addRelations(resource: TripleItem.PrefixedUri, graph: Long, v: Iterable[ResourceRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]]): Unit = Index.addRelations(lookup(resource), graph, v.view.map {
    case ResourceRelation.Direct(r, t) => ResourceRelation.Direct(lookup(r), lookup(t))
    case ResourceRelation.Inversed(r, t) => ResourceRelation.Inversed(lookup(r), lookup(t))
    case ResourceRelation.DirectNonRelation(t) => ResourceRelation.DirectNonRelation(lookup(t))
    case ResourceRelation.InversedNonRelation(t) => ResourceRelation.InversedNonRelation(lookup(t))
  })*/

  def addDescriptions(resource: TripleItem.PrefixedUri, graph: Long, v: Iterable[Description]): Future[_] = Index.addDescriptions(lookup(resource), graph, v)

}