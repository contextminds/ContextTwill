package org.rknown.backend.core.rdf

import org.apache.jena.graph
import org.apache.jena.rdf.model.{Model, ModelFactory}
import org.apache.jena.riot.system.{StreamRDFLib, StreamRDFWriter}
import org.apache.jena.riot.{Lang, RDFDataMgr, RDFFormat, RDFParser}
import org.apache.jena.sparql.util.Context
import org.apache.jena.system.RDFStar

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream, OutputStream}
import scala.jdk.CollectionConverters.IteratorHasAsScala
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
case class Triple[+S, +P, +O](subject: S, predicate: P, `object`: O) extends RdfItem.Subject {
  def toQuad[G](graph: G): Quad[S, P, O, G] = Quad(this, graph)

  override def toString: String = s"${if (subject.isInstanceOf[Triple[_, _, _]]) s"<< $subject >>" else subject} $predicate ${if (`object`.isInstanceOf[Triple[_, _, _]]) s"<< ${`object`} >>" else `object`}"
}

object Triple {

  type RdfTripleStar = Triple[RdfItem.Subject, TripleItem.Uri, RdfItem]
  type RdfTriple = Triple[TripleItem.Identifier, TripleItem.Uri, TripleItem]
  type StringTriple = Triple[String, String, String]

  implicit class PimpedTripleStarSeq(val triples: Iterable[RdfTripleStar]) extends AnyVal {
    def model: Model = {
      val model = ModelFactory.createDefaultModel()
      val graph = model.getGraph
      for (triple <- triples) graph.add(triple.subject, triple.predicate, triple.`object`)
      model
    }

    def data(format: RDFFormat, reification: Boolean): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      val graph = if (reification) RDFStar.encodeAsRDFInPlace(model.getGraph) else model.getGraph
      RDFDataMgr.write(baos, graph, format)
      baos.toByteArray
    }
  }

  implicit class PimpedStringTriple(val stringTriple: StringTriple) extends AnyVal {
    def toRdfTriple(implicit f: String => TripleItem): Option[RdfTriple] = (f(stringTriple.subject), f(stringTriple.predicate), f(stringTriple.`object`)) match {
      case (s: TripleItem.Uri, p: TripleItem.Uri, o) => Some(new Triple(s, p, o))
      case _ => None
    }
  }

  implicit class PimpedRdfTriple(val triple: RdfTriple) extends AnyVal {
    def toPrefixedUris(prefix: Prefix*): RdfTriple = Triple(
      triple.subject.toPrefixedIfUri(prefix: _*),
      triple.predicate.toPrefixed(prefix: _*),
      triple.`object`.toPrefixedIfUri(prefix: _*)
    )

    def items: Iterator[TripleItem] = Iterator(triple.subject, triple.predicate, triple.`object`)

    def annotate(po: (TripleItem.Uri, TripleItem)*): Iterable[RdfTripleStar] = Iterable.single(triple).concat(po.view.map(x => Triple(triple, x._1, x._2)))
  }

  implicit class PimpedInputStream(val is: InputStream) extends AnyVal {
    def model(lang: Lang): Model = {
      val model = ModelFactory.createDefaultModel()
      val stream = StreamRDFLib.graph(model.getGraph)
      RDFParser.create()
        .source(is)
        .base(null)
        .lang(lang)
        .context(null)
        .checking(false)
        .parse(stream)
      model
    }
  }

  implicit class PimpedRawData(val bytes: Array[Byte]) extends AnyVal {
    def model(lang: Lang): Model = new ByteArrayInputStream(bytes).model(lang)

    def triples(lang: Lang): Iterable[RdfTriple] = {
      val _model = model(lang)
      new Iterable[RdfTriple] {
        def iterator: Iterator[RdfTriple] = _model.listStatements().asScala.flatMap(x => fromJenaTriple(x.asTriple()))
      }
    }
  }

  implicit def fromJenaTriple(jenaTriple: graph.Triple): Option[RdfTriple] = TripleItem.Identifier(jenaTriple.getSubject)
    .zip(TripleItem.Uri(jenaTriple.getPredicate))
    .zip(TripleItem(jenaTriple.getObject))
    .map { case ((s, p), o) =>
      Triple(s, p, o)
    }

  implicit def tripleToJenaTriple(triple: RdfTriple): graph.Triple = graph.Triple.create(triple.subject, triple.predicate, triple.`object`)

  //implicit def tripleStarToJenaNodeTriple(triple: RdfTripleStar): graph.Node_Triple = new Node_Triple(triple.subject, triple.predicate, triple.`object`)

  implicit class PimpedTripleSeq(val triples: Iterable[RdfTriple]) extends AnyVal {
    def model: Model = {
      val model = ModelFactory.createDefaultModel()
      val graph = model.getGraph
      for (triple <- triples) graph.add(triple)
      model
    }

    def save(format: RDFFormat, outputStream: OutputStream): Unit = {
      val stream = StreamRDFWriter.getWriterStream(outputStream, format, Context.emptyContext)
      try {
        stream.start()
        triples.foreach(triple => stream.triple(triple))
      } finally {
        stream.finish()
      }
    }

    def data(format: RDFFormat): Array[Byte] = {
      if (format.getLang == Lang.JSONLD) {
        val baos = new ByteArrayOutputStream()
        RDFDataMgr.write(baos, model, format)
        baos.toByteArray
      } else {
        val baos = new ByteArrayOutputStream()
        this.save(format, baos)
        baos.toByteArray
      }

    }
  }

  trait TriplesIterable {
    def triplesIterator: Iterator[RdfTriple]

    final def triplesIterable: Iterable[RdfTriple] = new Iterable[RdfTriple] {
      def iterator: Iterator[RdfTriple] = triplesIterator
    }
  }

  implicit class PimpedModel(model: Model) extends TriplesIterable {
    def triples: IndexedSeq[RdfTriple] = triplesIterator.toVector

    def triplesIterator: Iterator[RdfTriple] = model.listStatements().asScala.flatMap(x => Triple.fromJenaTriple(x.asTriple()))
  }

}