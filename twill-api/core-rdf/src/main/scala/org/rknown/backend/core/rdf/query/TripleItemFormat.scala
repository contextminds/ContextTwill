package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.TripleItem.PrefixedUri
import org.rknown.backend.core.serialization.Deserializer.DeserializationException

trait TripleItemFormat[T] extends TripleItemReader[T] with TripleItemWriter[T]

object TripleItemFormat {

  trait NoWriter[T] extends TripleItemFormat[T] {
    final def write(x: T): TripleItem = throw new UnsupportedOperationException
  }

  trait NoReader[T] extends TripleItemFormat[T] {
    final def read(x: TripleItem): T = throw new UnsupportedOperationException
  }

  private trait AnyTripleItemFormat[T <: TripleItem] extends TripleItemFormat[T] {
    final def write(x: T): TripleItem = x
  }

  implicit val prefixedUriFormat: TripleItemFormat[PrefixedUri] = new AnyTripleItemFormat[PrefixedUri] {
    def read(x: TripleItem): PrefixedUri = x match {
      case x: TripleItem.Uri => x.toPrefixed()
      case _ => throw new DeserializationException("Triple item is not a URI.")
    }
  }

  /*implicit def anyTripleItemFormat[T <: TripleItem]: TripleItemFormat[T] = new TripleItemFormat[T] {
    def write(x: T): TripleItem = x

    def read(x: TripleItem): T = x.asInstanceOf[T]
  }*/

}
