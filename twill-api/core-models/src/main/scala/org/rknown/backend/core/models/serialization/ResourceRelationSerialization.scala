package org.rknown.backend.core.models.serialization

import org.rknown.backend.core.models.data.ResourceRelation
import org.rknown.backend.core.serialization.{Deserializer, SerializationSize, Serializer}

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}

/**
  * Created by Vaclav Zeman on 17. 9. 2020.
  */
object ResourceRelationSerialization {

  implicit def resourceRelationSerializer[R, T](implicit serializer1: Serializer[R], serializer2: Serializer[T], serializationSize1: SerializationSize[R], serializationSize2: SerializationSize[T]): Serializer[ResourceRelation[R, T]] = (v: ResourceRelation[R, T]) => {
    val baos = new ByteArrayOutputStream()
    v match {
      case ResourceRelation.DirectNonRelation(x) =>
        baos.write(1)
        baos.write(serializer2.serialize(x))
      case ResourceRelation.InversedNonRelation(x) =>
        baos.write(2)
        baos.write(serializer2.serialize(x))
      case ResourceRelation.Direct(r, x) =>
        baos.write(3)
        baos.write(Serializer.serialize(r))
        baos.write(Serializer.serialize(x))
      case ResourceRelation.Inversed(r, x) =>
        baos.write(4)
        baos.write(Serializer.serialize(r))
        baos.write(Serializer.serialize(x))
      case ResourceRelation.WeakRelation(x) =>
        baos.write(5)
        baos.write(Serializer.serialize(x))
      case ResourceRelation.TwoHopsRelation(x) =>
        baos.write(6)
        baos.write(Serializer.serialize(x))
      case ResourceRelation.TransparentRelation(x) =>
        baos.write(7)
        baos.write(Serializer.serialize(x))
      case ResourceRelation.GraphRelation(x) =>
        baos.write(8)
        baos.write(Serializer.serialize(x))
    }
    baos.toByteArray
  }

  implicit def resourceRelationDeserializer[R, T](implicit deserializer1: Deserializer[R], deserializer2: Deserializer[T], serializationSize1: SerializationSize[R], serializationSize2: SerializationSize[T]): Deserializer[ResourceRelation[R, T]] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    bais.read() match {
      case 1 => ResourceRelation.DirectNonRelation(Deserializer.directDeserialize[T](bais))
      case 2 => ResourceRelation.InversedNonRelation(Deserializer.directDeserialize[T](bais))
      case 3 => ResourceRelation.Direct(Deserializer.deserialize[R](bais), Deserializer.deserialize[T](bais))
      case 4 => ResourceRelation.Inversed(Deserializer.deserialize[R](bais), Deserializer.deserialize[T](bais))
      case 5 => ResourceRelation.WeakRelation(Deserializer.deserialize[T](bais))
      case 6 => ResourceRelation.TwoHopsRelation(Deserializer.deserialize[T](bais))
      case 7 => ResourceRelation.TransparentRelation(Deserializer.deserialize[T](bais))
      case 8 => ResourceRelation.GraphRelation(Deserializer.deserialize[T](bais))
      case x => throw new Deserializer.DeserializationException(s"Invalid ID of relation $x.")
    }
  }

}