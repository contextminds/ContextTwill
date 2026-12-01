package org.rknown.backend.core.models

import org.rknown.backend.core.serialization.{Deserializer, Serializer}

trait TypedId[T]

object TypedId {

  case class Name[T](name: String) extends TypedId[T] {
    def toName: Id.Name = Id.Name(name)

    def toUri(implicit typedPrefix: TypedPrefix[T]): Id.Uri = toName.toUri[T]
  }

  implicit def typedIdNameSerializer[T]: Serializer[TypedId.Name[T]] = (v: Name[T]) => Serializer.directSerialize(v.name)

  implicit def typedIdNameDeserializer[T]: Deserializer[TypedId.Name[T]] = (v: Array[Byte]) => Name(Deserializer.directDeserialize[String](v))

}