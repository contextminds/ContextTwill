package org.rknown.backend.data.repository.index

import org.apache.pekko.stream.Materializer
import org.rknown.backend.core.pekko.StreamPersistentIndexAsync
import org.rknown.backend.core.rdf.{Ontology, TripleItem}
import org.rknown.backend.core.util.PersistentIndex.{FetchedValue, Value}
import org.rknown.backend.data.repository.persistent.LabelsRepository

import scala.concurrent.duration.Duration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 13. 8. 2020.
  */
class DirectRelationIndex(labelsRepository: LabelsRepository, lookup: TripleItem.PrefixedUri => TripleItem.PrefixedUri)(implicit _ec: ExecutionContext, _mat: Materializer) {

  private object Index extends StreamPersistentIndexAsync[TripleItem.PrefixedUri, Value[String]] {
    protected def isValuePersisted(v: Value[String]): Boolean = false

    protected def isMissingKeyPersisted(k: TripleItem.PrefixedUri): Boolean = true

    protected def valueLastAccess(v: Value[String]): Long = v.lastAccess

    protected def deletedValue: Value[String] = Value.deleted

    protected def ec: ExecutionContext = implicitly

    protected def mat: Materializer = implicitly

    protected def loadFromDisk(k: TripleItem.PrefixedUri): Future[Option[FetchedValue[Value[String]]]] = {
      val res = labelsRepository.get(k).map(_.flatMap(_.headOption).map(_.value))
      res.map(x => x)
    }

    protected def saveToDisk(k: TripleItem.PrefixedUri, v: Value[String]): Future[Option[Value[String]]] = {
      val res = if (v == Value.deleted) {
        labelsRepository.delete(k)
      } else {
        labelsRepository.put(k, List(TripleItem.Text(v)))
      }
      res.map(_ => None)
    }
  }

  def putIfAbsent(k: TripleItem.PrefixedUri, v: String): Option[(TripleItem.PrefixedUri, String)] = {
    val kl = lookup(k)
    Index.putIfAbsent(kl, v).map(x => kl -> x.value)
  }

  def get(k: TripleItem.PrefixedUri): Future[Option[String]] = {
    if (k == Ontology.`cm:relatedTo`) {
      Future.successful(Some(""))
    } else {
      Index.get(lookup(k)).map(x => x)
    }
  }

  def checkLifetime(lifetime: Duration): Future[_] = {
    Index.checkLifetime(lifetime)
  }

}