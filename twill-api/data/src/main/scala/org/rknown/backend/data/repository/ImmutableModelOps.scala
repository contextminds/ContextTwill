package org.rknown.backend.data.repository

import org.apache.jena.riot.RDFFormat
import org.rknown.backend.core.http.formats.RdfMediaTypes
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.rdf.Triple.{PimpedModel, RdfTriple, TriplesIterable}

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
object ImmutableModelOps {

  implicit class PimpedImmutableModel(model: ImmutableModel) extends TriplesIterable {
    def triples: IndexedSeq[RdfTriple] = {
      implicit val mode: ImmutableModel.Mode = ImmutableModel.Mode.NoChecking
      model.model.map(_.triples).getOrElse(IndexedSeq.empty)
    }

    def triplesIterator: Iterator[RdfTriple] = {
      implicit val mode: ImmutableModel.Mode = ImmutableModel.Mode.NoChecking
      model.model.map(_.triplesIterator).getOrElse(Iterator.empty)
    }
  }

  implicit class PimpedTripleSeq(val triples: Iterable[RdfTriple]) extends AnyVal {
    def toImmutableModel: ImmutableModel = ImmutableModel(RdfMediaTypes.`text/turtle`, triples.data(RDFFormat.TURTLE_BLOCKS))
  }

}