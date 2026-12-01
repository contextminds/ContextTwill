package org.rknown.backend.data.operations.persistent

import org.apache.jena.rdf.model.Model
import org.rknown.backend.core.http.formats.RdfMediaTypes
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models._
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.core.util.HowLong
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.GraphOps
import org.rknown.backend.data.operations.persistent.DefaultGraphOps.{saveGraph, saveModel}
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.index.{GraphIndex, ResourceIndex}
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 15. 11. 2017.
  */
class DefaultGraphOps private[operations](graph: Graph)(implicit ecs: ExecutionContexts, fulltext: Fulltext, resourceIndex: ResourceIndex) extends GraphOps {

  def transferOwnership(newOwner: User): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    for {
      graphId <- graph.optId1.flatMap(_.toNumber).map(_.number)
      newOwner <- newOwner.optId1
      graphItem <- GraphIndex.get(graphId).map(_.withOwner(newOwner))
    } {
      saveGraph(graphId, graphItem)
    }
    Future.successful(NoData)
  }

  def update(isPrivate: Option[Boolean], viewers: Option[Set[Email]], name: Option[String]): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    for {
      graphId <- graph.optId1.flatMap(_.toNumber).map(_.number)
      graphItem <- GraphIndex.get(graphId).map { graphItem =>
        Function.chain[GraphItem](List(
          isPrivate.map(x => (gi: GraphItem) => gi.withIsPrivate(x)),
          viewers.map(x => (gi: GraphItem) => gi.withViewers(x)),
          name.map(x => (gi: GraphItem) => gi.withName(x))
        ).flatten)(graphItem)
      }.orElse(GraphItem(graph, viewers.getOrElse(Set.empty)))
    } {
      saveGraph(graphId, graphItem)
    }
    Future.successful(NoData)
  }

  //private def isIndexedTriple(triple: Triple) = !triple.predicate.isLabel || triple.subject.toOptPrefixed.exists(x => !x.isObjectResource && !x.isDirectRelation)

  /*private def prepareTriplesForIndexing(triples: Traversable[Triple], mapper: ResourceMapper): Iterator[(Long, Traversable[Triple])] = {
    triples.view.filter(isIndexedTriple).withInversedTriples.joinToResource(mapper).iterator.flatMap(x => ItemIndex.getIndex(x._1).map(_ -> x._2))
  }

  private def deleteTriples(graph: Long, triples: Traversable[Triple], mapper: ResourceMapper): Unit = {
    prepareTriplesForIndexing(triples, mapper).foreach { case (resource, triples) =>
      ResourceIndex.remove(resource, graph, triples)
    }
    ItemIndex.removeTriples(triples)
  }

  private def addTriples(graph: Long, triples: Traversable[Triple], mapper: ResourceMapper): Unit = {
    ItemIndex.addTriples(triples)
    LabelIndex.addTriples(triples)
    prepareTriplesForIndexing(triples, mapper).foreach { case (resource, triples) =>
      ResourceIndex.add(resource, graph, triples)
    }
  }*/

  def saveData(data: Model, waitForIndexing: Boolean): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    graph.futureId1.flatMap { graphId =>
      saveModel(graphId, data, waitForIndexing)
    }
  }

  def delete(waitForDeleted: Boolean): Future[NoData] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    val success = Future.successful(NoData)
    val deleted = Future {
      (for {
        graphId <- graph.optId1
        graphNumber <- graphId.toNumber.map(_.number)
        graphItem <- GraphIndex.get(graphNumber)
      } yield {
        val oldData = PersistentGraphRepository.getModel(graphId)
        val indexDeleted: Future[_] = Future {
          val indexDeleted = for {
            oldData <- oldData
            oldModel <- oldData.model
          } yield {
            resourceIndex.deleteModel(graphNumber, oldModel, waitForFulltextIndexing = waitForDeleted)
          }
          indexDeleted.getOrElse(success)
        }.flatten
        PersistentGraphRepository.deleteGraph(graphItem)
        GraphIndex.remove(graphNumber)
        indexDeleted
      }).getOrElse(Future.successful(NoData))
    }
    if (waitForDeleted) {
      deleted.flatten.map(_ => NoData)
    } else {
      deleted.map { indexDeleted =>
        indexDeleted.logFailed()
        NoData
      }
    }
  }

  def getData: Future[ImmutableModel] = {
    implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
    for {
      graphId <- graph.futureId1
    } yield {
      PersistentGraphRepository.getModel(graphId).getOrElse(ImmutableModel(RdfMediaTypes.`text/turtle`, Array.empty[Byte]))
    }
  }

}

object DefaultGraphOps {

  private def saveGraph(graphId: Long, graphItem: GraphItem)(implicit ec: ExecutionContext, fulltext: Fulltext): Unit = {
    PersistentGraphRepository.saveGraph(graphItem)
    GraphIndex.put(graphId, graphItem)
    Future {
      fulltext.updateGraph(graphItem)
    }.logFailed()
  }

  private def saveModel(graphId: Id.Name, data: Model, waitForIndexing: Boolean)(implicit ec: ExecutionContext, fulltext: Fulltext, resourceIndex: ResourceIndex): Future[NoData] = {
    val oldData = HowLong.howLong("load old data")(PersistentGraphRepository.getModel(graphId))
    HowLong.howLong("save graph") {
      graphId.toNumber.flatMap(graphNumber => GraphIndex.get(graphNumber.number).map(_.value)) match {
        case Some(graphItem) =>
          val updatedGraphItem = PersistentGraphRepository.saveModel(graphItem, data)
          GraphIndex.put(updatedGraphItem.idNumber, updatedGraphItem)
        case None =>
          PersistentGraphRepository.saveModel(graphId, data)
      }
    }
    val indexed = Future {
      resourceIndex.addModel(graphId, data, oldData.flatMap(_.model), waitForIndexing)
    }.flatten
    if (waitForIndexing) {
      indexed
    } else {
      indexed.logFailed()
      Future.successful(NoData)
    }
  }

  class Factory(implicit ecs: ExecutionContexts, fulltext: Fulltext, resourceIndex: ResourceIndex) extends GraphOps.Factory {
    def copy(user: User, ids: Iterable[(Id, Id)], target: Option[Either[Workspace, Folder]]): Future[NoData] = {
      implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
      user.futureId1.flatMap(userId =>
        Future.traverse(ids)(idc => Future {
          for {
            sourceId <- idc._1.extract[Id.Name]
            sourceNumId <- sourceId.toNumber.map(_.number)
            graphItem <- GraphIndex.get(sourceNumId).map(_.value)
            targetId <- idc._2.extract[Id.Name]
            targetNumId <- targetId.toNumber.map(_.number)
          } {
            val newGraphItem = GraphItem(targetId, isPrivate = true, userId, Set.empty, target.flatMap(_.fold(_.id, _.workspace).extract[Id.Name]), target.flatMap(_.toOption).flatMap(_.optId1).toSet, graphItem.name)
            saveGraph(targetNumId, newGraphItem)
            PersistentGraphRepository.getModel(sourceId).flatMap(_.model).foreach(saveModel(newGraphItem.id, _, waitForIndexing = false).logFailed())
          }
        }).map(_ => NoData)
      )
    }
  }

}
