package org.rknown.backend.core.rdf.serialization

import org.rknown.backend.core.rdf.Triple.RdfTriple

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import org.rknown.backend.core.rdf.{Prefix, Triple, TripleItem}
import org.rknown.backend.core.serialization.{Deserializer, Serializer}

/**
  * Created by Vaclav Zeman on 16. 7. 2020.
  */
object TripleSerialization {

  private def prefixesWithId = Prefix.mainPrefixes.iterator.zipWithIndex.map(x => x._1 -> (x._2 + 1))

  private def prefixToId(prefix: Prefix) = prefixesWithId.find(_._1 == prefix).map(_._2)

  private def prefixFromId(id: Int) = prefixesWithId.find(_._2 == id).map(_._1)

  implicit object PrefixedUriSerializer extends Serializer[TripleItem.PrefixedUri] {
    def serialize(v: TripleItem.PrefixedUri): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      prefixToId(v.prefix) match {
        case Some(x) =>
          baos.write(x)
          baos.write(Serializer.directSerialize(v.localName))
        case None =>
          baos.write(0)
          baos.write(Serializer.serialize(v.prefix.prefix))
          baos.write(Serializer.serialize(v.prefix.nameSpace))
          baos.write(Serializer.serialize(v.localName))
      }
      baos.toByteArray
    }
  }

  implicit object PrefixedUriDeserializer extends Deserializer[TripleItem.PrefixedUri] {
    def deserialize(v: Array[Byte]): TripleItem.PrefixedUri = {
      val bais = new ByteArrayInputStream(v)
      prefixFromId(bais.read()) match {
        case Some(prefix) =>
          val localName = Deserializer.directDeserialize[String](bais)
          TripleItem.PrefixedUri(prefix, localName)
        case None =>
          val prefix = Deserializer.deserialize[String](bais)
          val nameSpace = Deserializer.deserialize[String](bais)
          val localName = Deserializer.deserialize[String](bais)
          TripleItem.PrefixedUri(Prefix(prefix, nameSpace), localName)
      }
    }
  }

  implicit object LongUriSerializer extends Serializer[TripleItem.LongUri] {
    def serialize(v: TripleItem.LongUri): Array[Byte] = {
      Serializer.directSerialize(v.label)
    }
  }

  implicit object LongUriDeserializer extends Deserializer[TripleItem.LongUri] {
    def deserialize(v: Array[Byte]): TripleItem.LongUri = {
      TripleItem.LongUri(Deserializer.directDeserialize[String](v))
    }
  }

  implicit object BlankNodeSerializer extends Serializer[TripleItem.BlankNode] {
    def serialize(v: TripleItem.BlankNode): Array[Byte] = {
      Serializer.directSerialize(v.id)
    }
  }

  implicit object BlankNodeDeserializer extends Deserializer[TripleItem.BlankNode] {
    def deserialize(v: Array[Byte]): TripleItem.BlankNode = {
      TripleItem.BlankNode(Deserializer.directDeserialize[String](v))
    }
  }

  implicit object TripleItemTextSerializer extends Serializer[TripleItem.Text] {
    def serialize(v: TripleItem.Text): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      baos.write(Serializer.serialize(v.value))
      baos.write(Serializer.serialize(v.lang.getOrElse("")))
      baos.toByteArray
    }
  }

  implicit object TripleItemTextDeserializer extends Deserializer[TripleItem.Text] {
    def deserialize(v: Array[Byte]): TripleItem.Text = {
      val bais = new ByteArrayInputStream(v)
      val text = Deserializer.deserialize[String](bais)
      val lang = Deserializer.deserialize[String](bais)
      TripleItem.Text(text, if (lang.isEmpty) None else Some(lang))
    }
  }


  private def tripleItemToIndex(tripleItem: TripleItem): Int = tripleItem match {
    case _: TripleItem.LongUri => 1
    case _: TripleItem.PrefixedUri => 2
    case _: TripleItem.BlankNode => 3
    case _: TripleItem.Text => 4
    case _: TripleItem.Number.IntNumber => 5
    case _: TripleItem.Number.DoubleNumber => 6
    case _: TripleItem.Number.LongNumber => 7
    case _: TripleItem.Number.ByteNumber => 8
    case _: TripleItem.Number.FloatNumber => 9
    case _: TripleItem.Number.ShortNumber => 10
    case _: TripleItem.BooleanValue => 11
  }

  implicit object TripleItemSerializer extends Serializer[TripleItem] {
    def serialize(v: TripleItem): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      baos.write(tripleItemToIndex(v))
      v match {
        case x: TripleItem.LongUri => baos.write(Serializer.directSerialize(x))
        case x: TripleItem.PrefixedUri => baos.write(Serializer.directSerialize(x))
        case x: TripleItem.BlankNode => baos.write(Serializer.directSerialize(x))
        case x: TripleItem.Text => baos.write(Serializer.directSerialize(x))
        case TripleItem.Number.IntNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.Number.DoubleNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.Number.LongNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.Number.ByteNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.Number.FloatNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.Number.ShortNumber(x) => baos.write(Serializer.serialize(x))
        case TripleItem.BooleanValue(x) => baos.write(Serializer.serialize(x))
      }
      baos.toByteArray
    }
  }

  implicit object TripleItemDeserializer extends Deserializer[TripleItem] {
    def deserialize(v: Array[Byte]): TripleItem = {
      val bais = new ByteArrayInputStream(v)
      bais.read() match {
        case 1 => Deserializer.directDeserialize[TripleItem.LongUri](bais)
        case 2 => Deserializer.directDeserialize[TripleItem.PrefixedUri](bais)
        case 3 => Deserializer.directDeserialize[TripleItem.BlankNode](bais)
        case 4 => Deserializer.directDeserialize[TripleItem.Text](bais)
        case 5 => TripleItem.Number(Deserializer.deserialize[Int](bais))
        case 6 => TripleItem.Number(Deserializer.deserialize[Double](bais))
        case 7 => TripleItem.Number(Deserializer.deserialize[Long](bais))
        case 8 => TripleItem.Number(Deserializer.deserialize[Byte](bais))
        case 9 => TripleItem.Number(Deserializer.deserialize[Float](bais))
        case 10 => TripleItem.Number(Deserializer.deserialize[Short](bais))
        case 11 => TripleItem.BooleanValue(Deserializer.deserialize[Boolean](bais))
        case x => throw new Deserializer.DeserializationException("No deserializer for index: " + x)
      }
    }
  }

  implicit object TripleItemIdentifierSerializer extends Serializer[TripleItem.Identifier] {
    def serialize(v: TripleItem.Identifier): Array[Byte] = TripleItemSerializer.serialize(v)
  }

  implicit object TripleItemIdentifierDeserializer extends Deserializer[TripleItem.Identifier] {
    def deserialize(v: Array[Byte]): TripleItem.Identifier = TripleItemDeserializer.deserialize(v) match {
      case x: TripleItem.Identifier => x
      case x => throw new Deserializer.DeserializationException("Deserialization error, TripleItem.Identifier expected instead of " + x.getClass.getName)
    }
  }

  implicit object TripleItemUriSerializer extends Serializer[TripleItem.Uri] {
    def serialize(v: TripleItem.Uri): Array[Byte] = TripleItemSerializer.serialize(v)
  }

  implicit object TripleItemUriDeserializer extends Deserializer[TripleItem.Uri] {
    def deserialize(v: Array[Byte]): TripleItem.Uri = TripleItemDeserializer.deserialize(v) match {
      case x: TripleItem.Uri => x
      case x => throw new Deserializer.DeserializationException("Deserialization error, TripleItem.Uri expected instead of " + x.getClass.getName)
    }
  }

  implicit object TripleSerializer extends Serializer[RdfTriple] {
    def serialize(v: RdfTriple): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      baos.write(Serializer.serialize(v.subject))
      baos.write(Serializer.serialize(v.predicate))
      baos.write(Serializer.serialize(v.`object`))
      baos.toByteArray
    }
  }

  implicit object TripleDeserializer extends Deserializer[RdfTriple] {
    def deserialize(v: Array[Byte]): RdfTriple = {
      val bais = new ByteArrayInputStream(v)
      val s = Deserializer.deserialize[TripleItem.Uri](bais)
      val p = Deserializer.deserialize[TripleItem.Uri](bais)
      val o = Deserializer.deserialize[TripleItem](bais)
      Triple(s, p, o)
    }
  }

}