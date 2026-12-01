package org.rknown.backend.core.models.sla

import org.rknown.backend.core.serialization.{Deserializer, Serializer}

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.time.Instant

sealed trait UsedUnits

object UsedUnits {

  case class Credit(value: Double) extends UsedUnits {
    def +(delta: Double): Credit = {
      val newValue = delta + value
      if (newValue < 0.0) Credit(0.0) else Credit(newValue)
    }
  }

  case class Time(start: Instant) extends UsedUnits

  case class TimeCredit(value: Double, start: Instant) extends UsedUnits {
    def +(delta: Double): TimeCredit = {
      val newValue = delta + value
      if (newValue < 0.0) TimeCredit(0.0, start) else TimeCredit(newValue, start)
    }
  }

  implicit val usedUnitsSerializer: Serializer[UsedUnits] = (v: UsedUnits) => {
    val baos = new ByteArrayOutputStream()
    v match {
      case Credit(value) =>
        baos.write(1)
        baos.write(Serializer.serialize(value))
      case Time(start) =>
        baos.write(2)
        baos.write(Serializer.serialize(start.toEpochMilli))
      case TimeCredit(value, start) =>
        baos.write(3)
        baos.write(Serializer.serialize(value))
        baos.write(Serializer.serialize(start.toEpochMilli))
    }
    baos.toByteArray
  }

  implicit val usedUnitsDeserializer: Deserializer[UsedUnits] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    bais.read() match {
      case 1 => Credit(Deserializer.deserialize[Double](bais))
      case 2 => Time(Instant.ofEpochMilli(Deserializer.deserialize[Long](bais)))
      case 3 => TimeCredit(Deserializer.deserialize[Double](bais), Instant.ofEpochMilli(Deserializer.deserialize[Long](bais)))
      case x => throw new Deserializer.DeserializationException(s"Invalid type of entity $x.")
    }
  }

}
