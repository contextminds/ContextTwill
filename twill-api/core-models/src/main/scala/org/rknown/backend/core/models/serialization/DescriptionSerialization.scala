package org.rknown.backend.core.models.serialization

import org.rknown.backend.core.models.data.Note.Text
import org.rknown.backend.core.models.data.{Description, Metadata, Note, Status, Tag}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.serialization.TripleSerialization.{TripleItemUriDeserializer, TripleItemUriSerializer}
import org.rknown.backend.core.serialization.{Deserializer, Serializer}

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.time.Instant

/**
  * Created by Vaclav Zeman on 17. 9. 2020.
  */
object DescriptionSerialization {

  private def toEpochSecond(timestamp: Option[Instant]): Long = timestamp.map(_.getEpochSecond).getOrElse(0L)

  private def fromEpochSecond(timestamp: Long): Option[Instant] = Option.when(timestamp > 0L)(Instant.ofEpochSecond(timestamp))

  implicit object SubjectWithUriSerializer extends Serializer[Note.Text.SubjectWithUri] {
    def serialize(v: Text.SubjectWithUri): Array[Byte] = {
      Serializer.directSerialize(v.uri -> v.label)
    }
  }

  implicit object SubjectWithUriDeserializer extends Deserializer[Note.Text.SubjectWithUri] {
    def deserialize(v: Array[Byte]): Text.SubjectWithUri = {
      val (uri, label) = Deserializer.directDeserialize[(TripleItem.Uri, Option[String])](v)
      Note.Text.SubjectWithUri(uri, label)
    }
  }

  implicit object DescriptionSerializer extends Serializer[Description] {
    def serialize(v: Description): Array[Byte] = {
      val baos = new ByteArrayOutputStream()
      v match {
        case v@Note.Text(s, b, l, t, _) =>
          baos.write(1)
          baos.write(Serializer.serialize(s))
          baos.write(Serializer.serialize(b))
          baos.write(Serializer.serialize(l))
          baos.write(Serializer.serialize(toEpochSecond(t)))
          baos.write(Serializer.serialize(v.singleMetadata))
        case Note.Image(url) =>
          baos.write(2)
          baos.write(Serializer.directSerialize(url))
        case Tag.Simple(name) =>
          baos.write(3)
          baos.write(Serializer.directSerialize(name))
        case Tag.WithUri(name, uri) =>
          baos.write(4)
          baos.write(Serializer.serialize(name))
          baos.write(Serializer.serialize(uri))
        case Tag.Semantic(name) =>
          baos.write(5)
          baos.write(Serializer.directSerialize(name))
        case x: Status =>
          baos.write(6)
          baos.write(Serializer.serialize(x.value))
          baos.write(Serializer.serialize(x.group))
          baos.write(Serializer.serialize(toEpochSecond(x.timestamp)))
          baos.write(Serializer.serialize(x.singleMetadata))
        case Metadata.CreatedAt(timestamp) =>
          baos.write(7)
          baos.write(Serializer.serialize(timestamp.getEpochSecond))
        case Metadata.LastModified(timestamp) =>
          baos.write(8)
          baos.write(Serializer.serialize(timestamp.getEpochSecond))
        case _ => Array.empty[Byte]
      }
      baos.toByteArray
    }
  }

  implicit object DescriptionDeserializer extends Deserializer[Description] {
    def deserialize(v: Array[Byte]): Description = {
      val bais = new ByteArrayInputStream(v)
      bais.read() match {
        case 1 =>
          Note.Text(
            Deserializer.deserialize[Option[Note.Text.SubjectWithUri]](bais),
            Deserializer.deserialize[String](bais),
            Deserializer.deserialize[Option[String]](bais),
            fromEpochSecond(Deserializer.deserialize[Long](bais)),
            Set(Deserializer.deserialize[String](bais)).filter(_.nonEmpty)
          )
        case 2 => Note.Image(Deserializer.directDeserialize[String](bais))
        case 3 => Tag.Simple(Deserializer.directDeserialize[String](bais))
        case 4 =>
          Tag.WithUri(
            Deserializer.deserialize[String](bais),
            Deserializer.deserialize[TripleItem.Uri](bais)
          )
        case 5 => Tag.Semantic(Deserializer.directDeserialize[String](bais))
        case 6 => Status(
          Deserializer.deserialize[String](bais),
          Deserializer.deserialize[String](bais),
          fromEpochSecond(Deserializer.deserialize[Long](bais)),
          Set(Deserializer.deserialize[String](bais)).filter(_.nonEmpty)
        )
        case 7 => Metadata.CreatedAt(Instant.ofEpochSecond(Deserializer.deserialize[Long](bais)))
        case 8 => Metadata.LastModified(Instant.ofEpochSecond(Deserializer.deserialize[Long](bais)))
        case x => throw new Deserializer.DeserializationException(s"Invalid ID of description $x.")
      }
    }
  }

}
