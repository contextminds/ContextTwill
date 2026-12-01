package org.rknown.backend.core.rdf

import org.apache.jena.datatypes.RDFDatatype
import org.apache.jena.datatypes.xsd.XSDDatatype
import org.apache.jena.graph._
import org.apache.jena.sparql.util.NodeFactoryExtra
import org.rknown.backend.core.rdf
import org.rknown.backend.core.util.BasicExtractors.{AnyToDouble, AnyToInt, Extractor}
import org.rknown.backend.core.util.BasicFunctions._
import org.rknown.backend.core.util.ReversableConverter

import scala.language.implicitConversions
import scala.util.Try

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
sealed trait TripleItem extends RdfItem {
  def toPrefixedIfUri(prefix: Prefix*): TripleItem = this match {
    case x: TripleItem.Identifier => x.toPrefixedIfUri(prefix: _*)
    case x => x
  }
}

object TripleItem {

  sealed trait Identifier extends TripleItem with RdfItem.Subject {
    def label: String

    final def isSameAs(identifier: Identifier): Boolean = (this eq identifier) || this.label == identifier.label

    override def hashCode(): Int = label.hashCode

    override def equals(obj: Any): Boolean = obj match {
      case x: Identifier => this.isSameAs(x)
      case _ => false
    }

    override def toPrefixedIfUri(prefix: Prefix*): Identifier = this match {
      case x: TripleItem.Uri => x.toPrefixed(prefix: _*)
      case x => x
    }

    def toTriple(label: TripleItem.Text): rdf.Triple.RdfTriple = rdf.Triple(this, Ontology.`rdfs:label`, label)

    def toTriple(label: String): rdf.Triple.RdfTriple = toTriple(TripleItem.Text(label))

    def toTriple(predicate: TripleItem.PrefixedUri, `object`: TripleItem): rdf.Triple.RdfTriple = rdf.Triple(this, predicate, `object`)
  }

  object Identifier {
    def apply(node: Node): Option[Identifier] = Some(node).collect {
      case x: Node_URI => TripleItem.LongUri(x.getURI)
      case x: Node_Blank => TripleItem.BlankNode(x.getBlankNodeLabel)
    }
  }

  sealed trait Uri extends Identifier {
    def toLongUri: LongUri

    def toPrefixed(prefixes: Iterable[Prefix]): PrefixedUri

    def toPrefixed(prefixes: Prefix*): PrefixedUri

    def toEmptyPrefixed: PrefixedUri

    def decoded: Uri

    def encoded: Uri
  }

  object Uri {
    def apply(node: Node): Option[Uri] = Some(node).collect {
      case x: Node_URI => TripleItem.LongUri(x.getURI)
    }
  }

  case class LongUri(label: String) extends Uri {
    def toLongUri: LongUri = this

    def toEmptyPrefixed: PrefixedUri = {
      val PrefixedUriPattern = "((?:.+[/#])|(?:urn.*:))(.+)".r
      label match {
        case PrefixedUriPattern(nameSpace, localName) => PrefixedUri(Prefix(nameSpace), localName)
        case _ => throw new IllegalArgumentException(s"Illegal uri format: $label")
      }
    }

    def toPrefixed(prefixes: Iterable[Prefix]): PrefixedUri = prefixes
      .find(x => label.startsWith(x.nameSpace))
      .map(x => PrefixedUri(x, label.stripPrefix(x.nameSpace)))
      .getOrElse(toEmptyPrefixed)

    def toPrefixed(prefix: Prefix*): PrefixedUri = toPrefixed(Prefix.mainPrefixes.view.concat(prefix))

    override def decoded: LongUri = LongUri(urldecode(label))

    override def encoded: LongUri = LongUri(urlencode(label))

    override def toString: String = s"<$label>"
  }

  case class PrefixedUri(prefix: Prefix, localName: String) extends Uri {
    def label: String = s"${prefix.nameSpace}$localName"

    def toLongUri: LongUri = LongUri(label)

    def toPrefixed(prefixes: Iterable[Prefix]): PrefixedUri = this

    def toPrefixed(prefix: Prefix*): PrefixedUri = this

    def toEmptyPrefixed: PrefixedUri = this

    override def decoded: PrefixedUri = this.copy(localName = urldecode(localName))

    override def encoded: PrefixedUri = this.copy(localName = urlencode(localName))

    override def toString: String = prefix.prefix + ":" + localName
  }

  case class BlankNode(id: String) extends Identifier {
    def label: String = s"_:$id"

    override def toString: String = label
  }

  sealed trait Literal extends TripleItem

  case class Text(value: String, lang: Option[String] = None) extends Literal {
    override def toString: String = "\"" + value + "\"" + lang.map("@" + _).getOrElse("")
  }

  sealed trait Number extends Literal {
    def value: AnyVal

    def toDouble: Double

    def toLong: Long

    override def toString: String = value.toString
  }

  object Number {
    case class IntNumber(value: Int) extends Number {
      def toDouble: Double = value.toDouble

      def toLong: Long = value.toLong
    }

    case class ShortNumber(value: Short) extends Number {
      def toDouble: Double = value.toDouble

      def toLong: Long = value.toLong
    }

    case class FloatNumber(value: Float) extends Number {
      def toDouble: Double = value.toDouble

      def toLong: Long = value.toLong
    }

    case class DoubleNumber(value: Double) extends Number {
      def toDouble: Double = value

      def toLong: Long = value.toLong
    }

    case class LongNumber(value: Long) extends Number {
      def toDouble: Double = value.toDouble

      def toLong: Long = value
    }

    case class ByteNumber(value: Byte) extends Number {
      def toDouble: Double = value.toDouble

      def toLong: Long = value.toLong
    }

    def apply(x: Int): Number = IntNumber(x)

    def apply(x: Short): Number = ShortNumber(x)

    def apply(x: Float): Number = FloatNumber(x)

    def apply(x: Double): Number = DoubleNumber(x)

    def apply(x: Long): Number = LongNumber(x)

    def apply(x: Byte): Number = ByteNumber(x)
  }

  /*object NumberDouble {
    def unapply(arg: TripleItem): Option[Double] = arg match {
      case x@Number(_: Any) => Some(x.n.toDouble(x.value))
      case _ => None
    }
  }*/

  case class BooleanValue(value: Boolean) extends Literal {
    override def toString: String = if (value) "true" else "false"
  }

  implicit def numberToRdfDatatype(number: Number): RDFDatatype = number match {
    case _: Number.IntNumber => XSDDatatype.XSDint
    case _: Number.DoubleNumber => XSDDatatype.XSDdouble
    case _: Number.FloatNumber => XSDDatatype.XSDfloat
    case _: Number.LongNumber => XSDDatatype.XSDlong
    case _: Number.ShortNumber => XSDDatatype.XSDshort
    case _: Number.ByteNumber => XSDDatatype.XSDbyte
    case _ => throw new IllegalArgumentException
  }

  implicit def tripleItemToJenaNode(tripleItem: TripleItem): Node = tripleItem match {
    case LongUri(uri) => NodeFactory.createURI(uri)
    case PrefixedUri(prefix, localName) => NodeFactory.createURI(prefix.nameSpace + localName)
    case BlankNode(id) => NodeFactory.createBlankNode(id)
    case Text(value, lang) => lang match {
      case Some(lang) => NodeFactory.createLiteralLang(value, lang)
      case None => NodeFactory.createLiteralString(value)
    }
    case number: Number => NodeFactory.createLiteralDT(number.toString, number: RDFDatatype)
    case boolean: BooleanValue => NodeFactory.createLiteralDT(boolean.toString, XSDDatatype.XSDboolean)
  }

  def apply(x: Node): Option[TripleItem] = Some(x).collect {
    case x: Node_Literal => x.getLiteralValue match {
      case x: java.lang.Integer => TripleItem.Number(x.intValue())
      case x: java.lang.Double => TripleItem.Number(x.doubleValue())
      case x: java.lang.Short => TripleItem.Number(x.shortValue())
      case x: java.lang.Float => TripleItem.Number(x.floatValue())
      case x: java.lang.Long => TripleItem.Number(x.longValue())
      case x: java.lang.Byte => TripleItem.Number(x.byteValue())
      case x: java.lang.Boolean => TripleItem.BooleanValue(x.booleanValue())
      case x: java.math.BigInteger => TripleItem.Number(x.longValueExact())
      case x: java.math.BigDecimal => TripleItem.Number(x.doubleValue())
      case _ =>
        val text = x.getLiteralLexicalForm
        val lang = x.getLiteralLanguage
        TripleItem.Text(text, if (lang.isEmpty) None else Some(lang))
    }
    case x: Node_URI => TripleItem.LongUri(x.getURI)
    case x: Node_Blank => TripleItem.BlankNode(x.getBlankNodeLabel)
  }

  def apply(x: String): TripleItem = x match {
    case LongUriPattern(uri) => LongUri(uri)
    case TextPattern(text, lang) => Text(text, Option(lang))
    case TypedTextPattern(ti) => ti
    case BlankNodePattern(x) => BlankNode(x)
    case PrefixedUriPattern(prefix, localName) => Prefix.mainPrefixes.find(_.prefix == prefix).map(_ :+ localName).getOrElse(Text(x, None))
    case "true" => BooleanValue(true)
    case "false" => BooleanValue(false)
    case AnyToInt(x) => Number(x)
    case AnyToDouble(x) => Number(x)
    case x => Text(x, None)
  }

  implicit val tripleItemToStringConverter: ReversableConverter[TripleItem, String] = new ReversableConverter[TripleItem, String] {
    implicit def sourceToTarget(s: TripleItem): String = s.toString

    implicit def targetToSource(t: String): TripleItem = TripleItem(t)
  }

  private val LongUriPattern = "<(.*)>".r
  private val TextPattern = "\"(.*)\"(?:@(.+))?".r
  private val TypedTextPattern: Extractor[String, TripleItem] = (arg: String) => {
    if (arg.matches("\".*\"\\^\\^.+")) {
      Try(apply(NodeFactoryExtra.parseNode(arg))).toOption.flatten
    } else {
      None
    }
  }
  private val BlankNodePattern = "_:(.+)".r
  private val PrefixedUriPattern = "(.*?):(.*)".r

}