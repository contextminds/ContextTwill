package org.rknown.backend.data.repository.index

import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}

import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.concurrent.duration.Duration
import scala.concurrent.{ExecutionContext, Future}

trait InnerResourceIndex[K1, K2, L, G, D] {

  implicit protected val ec: ExecutionContext
  implicit protected val mat: Materializer

  private val index: TrieMap[K1, GraphsIndex] = TrieMap.empty
  @volatile private var minLastAccess: Long = System.currentTimeMillis()

  protected def getGraph(k: K2): Option[G]

  protected def saveGraphsToDisk(k: K1, v: Iterable[K2]): Future[_]

  protected def saveDescriptionsToDisk(k1: K1, k2: K2, v: Iterable[D]): Future[_]

  protected def saveLabelsToDisk(k1: K1, v: Iterable[L]): Future[_]

  protected def loadLabelsFromDisk(k: K1): Future[Iterable[L]]

  protected def loadGraphsFromDisk(k: K1): Future[Iterable[K2]]

  protected def loadDescriptionsFromDisk(k1: K1, k2: K2): Future[Set[D]]

  private def persistAndRemove(key: K1, graphsIndex: GraphsIndex): Future[_] = {
    graphsIndex.persist(key).logFailed().map(_ => index.remove(key, graphsIndex)).recover(_ => NoData)
  }

  def checkLifetime(lifetime: Duration): Future[_] = {
    val currentTime = System.currentTimeMillis()
    val lifetimeMillis = lifetime.toMillis
    if (currentTime > lifetimeMillis + minLastAccess) {
      minLastAccess = currentTime
      Source.fromIterator(() => index.iterator).mapAsyncUnordered(128) { case (key, graphsIndex) =>
        if (currentTime > graphsIndex.lastAccess + lifetimeMillis) {
          persistAndRemove(key, graphsIndex).map(_ => currentTime)
        } else {
          Future.successful(graphsIndex.lastAccess)
        }
      }.runFold(currentTime)(_ min _).map { x =>
        minLastAccess = x
        NoData
      }
    } else {
      Future.successful(NoData)
    }
  }

  private def get(k: K1): GraphsIndex = index.getOrElse(k, new GraphsIndex(None, None, Set.empty, System.currentTimeMillis()))

  final def resourceExistsInGraph(k: K1, graph: K2): Future[Boolean] = {
    val graphsIndex = get(k)
    graphsIndex.exists(k, graph).map { case (res, newGraphsIndex) =>
      putIfNonEmpty(k, graphsIndex, newGraphsIndex)
      res
    }
  }

  final def addLabels(resource: K1, graph: K2, v: Iterable[L]): Future[_] = {
    val graphsIndex = get(resource)
    val newGraphsIndex = graphsIndex.addLabels(resource, graph, v)
    newGraphsIndex.flatMap { newGraphsIndex =>
      if (index.putIfAbsent(resource, newGraphsIndex).isDefined && !index.replace(resource, graphsIndex, newGraphsIndex)) {
        this.addLabels(resource, graph, v)
      } else {
        Future.successful(NoData)
      }
    }
  }

  @tailrec
  final def updateLabels(resource: K1, v: Iterable[L]): Unit = {
    val graphsIndex = get(resource)
    val newGraphsIndex = graphsIndex.updateLabels(v)
    if (index.putIfAbsent(resource, newGraphsIndex).isDefined && !index.replace(resource, graphsIndex, newGraphsIndex)) {
      this.updateLabels(resource, v)
    }
  }

  final def addDescriptions(resource: K1, graph: K2, v: Iterable[D]): Future[_] = {
    val graphsIndex = get(resource)
    graphsIndex.addDescriptions(resource, graph, v).flatMap { newGraphsIndex =>
      if (index.putIfAbsent(resource, newGraphsIndex).isDefined && !index.replace(resource, graphsIndex, newGraphsIndex)) {
        this.addDescriptions(resource, graph, v)
      } else {
        Future.successful(NoData)
      }
    }
  }

  final def removeDescriptions(resource: K1, graph: K2, v: Iterable[D]): Future[_] = {
    val graphsIndex = get(resource)
    graphsIndex.removeDescriptions(resource, graph, v).flatMap { newGraphsIndex =>
      if (index.putIfAbsent(resource, newGraphsIndex).isDefined && !index.replace(resource, graphsIndex, newGraphsIndex)) {
        this.removeDescriptions(resource, graph, v)
      } else {
        Future.successful(NoData)
      }
    }
  }

  final def remove(resource: K1, graph: K2): Future[_] = {
    val graphsIndex = get(resource)
    graphsIndex.remove(resource, graph).flatMap { newGraphsIndex =>
      if (index.putIfAbsent(resource, newGraphsIndex).isDefined && !index.replace(resource, graphsIndex, newGraphsIndex)) {
        this.remove(resource, graph)
      } else {
        Future.successful(NoData)
      }
    }
  }

  private def putIfNonEmpty(resource: K1, graphsIndex: GraphsIndex, newGraphsIndex: Option[GraphsIndex]): Unit = {
    newGraphsIndex/*.filter(!_.isEmpty)*/.foreach(x => index.putIfAbsent(resource, x).isDefined && index.replace(resource, graphsIndex, x))
  }

  final def graphs(resource: K1): Future[Iterable[G]] = {
    val graphsIndex = get(resource)
    graphsIndex.graphs(resource).map { case (it, newGraphsIndex) =>
      putIfNonEmpty(resource, graphsIndex, newGraphsIndex)
      it.flatMap(getGraph)
    }
  }

  final def labels(resource: K1): Future[List[L]] = {
    val graphsIndex = get(resource)
    graphsIndex.labels(resource).map { case (_labels, newGraphsIndex) =>
      putIfNonEmpty(resource, graphsIndex, newGraphsIndex)
      _labels
    }
  }

  final def descriptions(resource: K1, graph: K2): Future[Set[D]] = {
    val graphsIndex = get(resource)
    graphsIndex.descriptions(resource, graph).map { case (res, newGraphsIndex) =>
      putIfNonEmpty(resource, graphsIndex, newGraphsIndex)
      res
    }
  }

  def size: Int = index.size

  private class GraphsIndex(_labels: Option[List[L]], _index: Option[Map[K2, GraphValues]], _indexDeleted: Set[K2], @volatile private var _lastAccess: Long) {
    override def toString: String = s"GraphsIndex(labels: ${_labels}, graphs: ${_index})"

    def labels(id: K1): Future[(List[L], Option[GraphsIndex])] = _labels match {
      case Some(x) =>
        _lastAccess = System.currentTimeMillis()
        Future.successful(x -> None)
      case None =>
        val loadedLabels = loadLabelsFromDisk(id).map(_.toList)
        loadedLabels.map(x => x -> Some(new GraphsIndex(Some(x), _index, _indexDeleted, System.currentTimeMillis())))
    }

    private def index(id: K1): Future[(Map[K2, GraphValues], Option[GraphsIndex])] = _index match {
      case Some(x) => Future.successful(x -> None)
      case None =>
        loadGraphsFromDisk(id).map { data =>
          val graphs = Map.empty[K2, GraphValues] ++ data.view.map(_ -> PersistedValues)
          graphs -> Some(new GraphsIndex(_labels, Some(graphs), _indexDeleted, System.currentTimeMillis()))
        }
    }

    def exists(id: K1, graph: K2): Future[(Boolean, Option[GraphsIndex])] = index(id).map(x => x._1.contains(graph) -> x._2)

    def addLabels(k1: K1, k2: K2, v: Iterable[L]): Future[GraphsIndex] = {
      for {
        (loadedLabels, ng1) <- labels(k1)
        (loadedGraphs, ng2) <- ng1.getOrElse(this).index(k1)
      } yield {
        //println(s"Existing label: ${loadedLabels}, ${loadedGraphs.keys}")
        val ng3 = ng2.orElse(ng1).getOrElse(this)
        if (loadedGraphs.contains(k2)) {
          if (loadedLabels.isEmpty && v.nonEmpty) {
            new GraphsIndex(Some(v.toList), Some(loadedGraphs), _indexDeleted, System.currentTimeMillis())
          } else {
            ng3
          }
        } else {
          val newLabels = if (loadedLabels.isEmpty && v.nonEmpty) v.toList else loadedLabels
          new GraphsIndex(Some(newLabels), Some(loadedGraphs + (k2 -> new DescriptionsValues(Set.empty))), _indexDeleted - k2, System.currentTimeMillis())
        }
      }
    }

    def updateLabels(v: Iterable[L]): GraphsIndex = {
      if (v.nonEmpty) {
        new GraphsIndex(Some(v.toList), _index, _indexDeleted, System.currentTimeMillis())
      } else {
        this
      }
    }

    def addDescriptions(k1: K1, k2: K2, v: Iterable[D]): Future[GraphsIndex] = {
      index(k1).flatMap { case (graphs, _) =>
        graphs.get(k2) match {
          case Some(graphIndexValue) =>
            graphIndexValue.withDescriptions(k1, k2).map { x =>
              val newGraphIndexValue = x.addDescriptions(v.toSet)
              new GraphsIndex(_labels, Some(graphs + (k2 -> newGraphIndexValue)), _indexDeleted, System.currentTimeMillis())
            }
          case None => Future.successful(new GraphsIndex(_labels, Some(graphs + (k2 -> new DescriptionsValues(v.toSet))), _indexDeleted - k2, System.currentTimeMillis()))
        }
      }
    }

    def removeDescriptions(k1: K1, k2: K2, v: Iterable[D]): Future[GraphsIndex] = {
      index(k1).flatMap { case (graphs, ng1) =>
        graphs.get(k2) match {
          case Some(graphIndexValue) =>
            graphIndexValue.withDescriptions(k1, k2).map { x =>
              val newGraphIndexValue = x.removeDescriptions(v.toSet)
              new GraphsIndex(_labels, Some(graphs + (k2 -> newGraphIndexValue)), _indexDeleted, System.currentTimeMillis())
            }
          case None => Future.successful(ng1.getOrElse(this))
        }
      }
    }

    def graphs(k1: K1): Future[(Iterable[K2], Option[GraphsIndex])] = {
      for ((graphs, ng1) <- index(k1)) yield {
        graphs.keys.view -> ng1
      }
    }

    def persist(k1: K1): Future[_] = {
      Source.fromIterator(() => _index.iterator.flatten.map(Left(_))).concat(Source(_indexDeleted).map(Right(_))).mapAsyncUnordered(128) {
          case Left((k2, graphValues)) => graphValues.persist(k1, k2)
          case Right(k2) => saveDescriptionsToDisk(k1, k2, Nil)
        }.run()
        .zip(_labels.map(x => if (_index.exists(_.isEmpty)) Nil else x).map(saveLabelsToDisk(k1, _)).getOrElse(Future.successful(NoData)))
        .zip(_index.map(x => saveGraphsToDisk(k1, x.iterator.map(_._1).toSeq)).getOrElse(Future.successful(NoData)))
    }

    def descriptions(k1: K1, k2: K2): Future[(Set[D], Option[GraphsIndex])] = {
      index(k1).flatMap { case (graphs, ng1) =>
        graphs.get(k2) match {
          case Some(graphIndexValue) =>
            graphIndexValue.withDescriptions(k1, k2).map { newGraphIndexValue =>
              if (newGraphIndexValue == graphIndexValue) {
                _lastAccess = System.currentTimeMillis()
                newGraphIndexValue.descriptions -> ng1
              } else {
                newGraphIndexValue.descriptions -> Some(new GraphsIndex(_labels, Some(graphs + (k2 -> newGraphIndexValue)), _indexDeleted, System.currentTimeMillis()))
              }
            }
          case None => Future.successful(Set.empty[D] -> ng1)
        }
      }
    }

    def lastAccess: Long = _lastAccess

    def remove(k1: K1, k2: K2): Future[GraphsIndex] = for ((graphs, _) <- index(k1)) yield {
      val newGraphsIndex = graphs - k2
      new GraphsIndex(if (newGraphsIndex.isEmpty) Some(Nil) else _labels, Some(newGraphsIndex), _indexDeleted + k2, System.currentTimeMillis())
    }

    def isEmpty: Boolean = _labels.forall(_.isEmpty) && _index.forall(_.isEmpty) && _indexDeleted.isEmpty
  }

  private sealed trait GraphValues {
    def withDescriptions(k1: K1, k2: K2): Future[WithDescriptions]

    def persist(k1: K1, k2: K2): Future[_]
  }

  private sealed trait WithDescriptions extends GraphValues {
    val descriptions: Set[D]

    def addDescriptions(set: Set[D]): WithDescriptions

    def removeDescriptions(set: Set[D]): WithDescriptions
  }

  private object PersistedValues extends GraphValues {
    def withDescriptions(k1: K1, k2: K2): Future[WithDescriptions] = loadDescriptionsFromDisk(k1, k2).map(new DescriptionsValues(_))

    def persist(k1: K1, k2: K2): Future[_] = Future.successful(())
  }

  private class DescriptionsValues(val descriptions: Set[D]) extends WithDescriptions {
    def withDescriptions(k1: K1, k2: K2): Future[WithDescriptions] = Future.successful(this)

    def addDescriptions(set: Set[D]): WithDescriptions = new DescriptionsValues(descriptions ++ set)

    def removeDescriptions(set: Set[D]): WithDescriptions = new DescriptionsValues(descriptions -- set)

    def persist(k1: K1, k2: K2): Future[_] = saveDescriptionsToDisk(k1, k2, descriptions)
  }

}
