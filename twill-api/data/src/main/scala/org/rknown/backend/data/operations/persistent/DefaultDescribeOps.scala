package org.rknown.backend.data.operations.persistent

import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.{DescribedConcept, Description}
import org.rknown.backend.core.models.{Permissions, Scope, User}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.data.operations.DescribeOps
import org.rknown.backend.data.repository.index.ResourceIndex

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 15. 11. 2017.
  */
class DefaultDescribeOps private[operations](implicit ec: ExecutionContext, resourceIndex: ResourceIndex, materializer: Materializer) extends DescribeOps {

  //  private def dbpediaDescribeResource(resource: TripleItem.PrefixedUri, scopes: Set[Scope]): Option[DescribedConcept] = {
  //    if (resource.isDbpediaResource && scopes(Scope.Dbpedia)) {
  //      val concept = DbpediaDescribeRepository.describeResource(resource)
  //      if (concept.isEmpty) None else Some(concept)
  //    } else {
  //      None
  //    }
  //  }

  def describeLocalResource(resources: Seq[String], user: User, permissions: Permissions, scopes: Set[LocalScope]): Future[Seq[DescribedConcept]] = {
    Future.traverse(resources) { resource =>
      Future {
        val resourceUri = TripleItem.LongUri(resource).toPrefixed()
        val descriptions = Source.lazyFutureSource(() => resourceIndex.graphs(resourceUri).map(x => Source.fromIterator(() => x.iterator)))
          .map(graphItem => graphItem -> graphItem.accessibleScopes(user, permissions, scopes.asInstanceOf[Set[Scope]]))
          .filter(_._2.nonEmpty)
          .flatMapMerge (16, { case (graphItem, accessibleScopes) =>
            Source.futureSource(resourceIndex.descriptions(resourceUri, graphItem.idNumber).map(x => Source.fromIterator(() => x.iterator))).map(x => x -> accessibleScopes)
          }).runWith(Sink.collection[(Description, Set[Scope]), List[(Description, Set[Scope])]])
        val labels = resourceIndex.labels(resourceUri)
        for {
          descriptions <- descriptions
          labels <- labels
        } yield {
          DescribedConcept(resourceUri, labels, descriptions)
        }
      }.flatten
    }
  }

}