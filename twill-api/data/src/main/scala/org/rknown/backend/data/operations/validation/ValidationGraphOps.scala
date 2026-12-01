package org.rknown.backend.data.operations.validation

import org.apache.jena.rdf.model.Model
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.data.TripleOps.{PimpedTripleItem, PimpedTripleItemPrefixedUri}
import org.rknown.backend.core.models.{Email, Graph, User}
import org.rknown.backend.core.rdf.Triple.PimpedModel
import org.rknown.backend.core.rdf.{Ontology, Triple}
import org.rknown.backend.core.util.{FutureOps, HowLong}
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.IterableOps.PimpedIterableOnce
import org.rknown.backend.core.util.TryOps._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator._
import org.rknown.backend.data.operations.GraphOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
class ValidationGraphOps private[operations](graph: Graph, graphOps: GraphOps) extends GraphOps {

  def transferOwnership(newOwner: User): Future[FutureOps.NoData] = {
    for (_ <- validate(graph.user.hasSameIdAs(newOwner.id))(CommonValidators.MustBeFalse(msg = "The new owner of the graph must not be same as the old owner."))) yield {
      graphOps.transferOwnership(newOwner)
    }
  }

  def update(isPrivate: Option[Boolean], viewers: Option[Set[Email]], name: Option[String]): Future[FutureOps.NoData] = {
    val v = viewers.map(_.validateItems(CommonValidators.EmailValidator.map(_.email))).toTry
    for (viewers <- v) yield {
      graphOps.update(isPrivate, viewers, name)
    }
  }

  def saveData(data: Model, waitForIndexing: Boolean): Future[FutureOps.NoData] = {
    def triples = data.triplesIterator.map(_.toPrefixedUris())

    val objectsAndRelations = triples.filter(x => x.predicate == Ontology.`cm:type` && (x.`object` == Ontology.`cm:RKnownObject` || x.`object` == Ontology.`cm:RKnownRelation`)).flatMap(_.subject.toOptPrefixed).toSet

    val validated = HowLong.howLong("graph validation")(for {
      _ <- validate(objectsAndRelations.size)(CommonValidators.LowerThanOrEqualsTo(Constraints.maxGraphElements))
      _ <- validate(triples.collect {
        case Triple(s, Ontology.`rdf:type`, o) if s.toOptPrefixed.exists(x => objectsAndRelations(x)) && o.toOptPrefixed.exists(_.isTag) => s -> o
      }.groupBy(_._1).valuesIterator.map(_.size).forall(_ <= Constraints.maxResourceTags))(CommonValidators.MustBeTrue(s"Max number of tags per resource is ${Constraints.maxResourceTags}."))
      _ <- validate(triples.filter(x => x.predicate.toPrefixed().isDescription && x.subject.toOptPrefixed.exists(x => objectsAndRelations(x)))
        .groupBy(_.subject).valuesIterator.map(_.size)
        .forall(_ <= Constraints.maxResourceProperties))(CommonValidators.MustBeTrue(s"Max number of properties per resource is ${Constraints.maxResourceProperties}."))
    } yield {
      data
    })
    validated.map(data => graphOps.saveData(data, waitForIndexing))
  }

  def getData: Future[ImmutableModel] = graphOps.getData

  def delete(waitForDeleted: Boolean): Future[FutureOps.NoData] = graphOps.delete(waitForDeleted)

}