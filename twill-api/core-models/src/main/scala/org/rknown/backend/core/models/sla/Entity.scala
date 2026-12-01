package org.rknown.backend.core.models.sla

import org.rknown.backend.core.models.Id
import org.rknown.backend.core.serialization.{Deserializer, Serializer}

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.net.InetAddress

trait Entity

object Entity {

  case class User(id: Id.Name) extends Entity

  case class Workspace(id: Id.Name) extends Entity

  case class Graph(id: Id.Name) extends Entity

  case class Ip(address: InetAddress) extends Entity

  def localhost: Entity.Ip = Ip(InetAddress.getLocalHost)

  implicit val entitySerializer: Serializer[Entity] = (v: Entity) => {
    val baos = new ByteArrayOutputStream()
    v match {
      case User(id) =>
        baos.write(1)
        baos.write(Serializer.directSerialize(id.name))
      case Workspace(id) =>
        baos.write(2)
        baos.write(Serializer.directSerialize(id.name))
      case Ip(address) =>
        baos.write(3)
        baos.write(address.getAddress)
      case Graph(id) =>
        baos.write(3)
        baos.write(Serializer.directSerialize(id.name))
    }
    baos.toByteArray
  }

  implicit val entityDeserializer: Deserializer[Entity] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    bais.read() match {
      case 1 => User(Id.Name(Deserializer.directDeserialize[String](bais)))
      case 2 => Workspace(Id.Name(Deserializer.directDeserialize[String](bais)))
      case 3 => Ip(InetAddress.getByAddress(bais.readAllBytes()))
      case 4 => Graph(Id.Name(Deserializer.directDeserialize[String](bais)))
      case x => throw new Deserializer.DeserializationException(s"Invalid type of entity $x.")
    }
  }

}