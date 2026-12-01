package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.query.TriplePattern.Variable

trait PatternsFormat[T] extends PatternsReader[T] with PatternsWriter[T]

object PatternsFormat {

  private def variables: Iterator[Variable] = {
    val first = 'a'.toInt
    val last = first + 26
    (first until last).iterator.map(x => Variable(x.toChar))
  }

  private def mapToProjection(formats: Iterator[Any => TripleItem], fields: Iterator[Any]): Projection = {
    variables.zip(fields.zip(formats).map {
      case (x, f) => f(x)
    }).toMap
  }

  def patternsFormat1[A, T <: Product](f: A => T)(implicit i1: TripleItemFormat[A]): PatternsFormat[T] = new PatternsFormat[T] {
    def read(mapped: Projection): T = f(i1.read(mapped('a')))

    def write(obj: T): Projection = mapToProjection(
      Iterator(x => i1.write(x.asInstanceOf[A])),
      obj.productIterator
    )
  }

  def patternsFormat2[A1, A2, T <: Product](f: (A1, A2) => T)(implicit i1: TripleItemFormat[A1], i2: TripleItemFormat[A2]): PatternsFormat[T] = new PatternsFormat[T] {
    def read(mapped: Projection): T = f(i1.read(mapped('a')), i2.read(mapped('b')))

    def write(obj: T): Projection = mapToProjection(
      Iterator(x => i1.write(x.asInstanceOf[A1]), x => i2.write(x.asInstanceOf[A2])),
      obj.productIterator
    )
  }

  def patternsFormat3[A1, A2, A3, T <: Product](f: (A1, A2, A3) => T)(implicit i1: TripleItemFormat[A1], i2: TripleItemFormat[A2], i3: TripleItemFormat[A3]): PatternsFormat[T] = new PatternsFormat[T] {
    def read(mapped: Projection): T = f(i1.read(mapped('a')), i2.read(mapped('b')), i3.read(mapped('c')))

    def write(obj: T): Projection = mapToProjection(
      Iterator(x => i1.write(x.asInstanceOf[A1]), x => i2.write(x.asInstanceOf[A2]), x => i3.write(x.asInstanceOf[A3])),
      obj.productIterator
    )
  }

  def patternsFormat4[A1, A2, A3, A4, T <: Product](f: (A1, A2, A3, A4) => T)(implicit i1: TripleItemFormat[A1], i2: TripleItemFormat[A2], i3: TripleItemFormat[A3], i4: TripleItemFormat[A4]): PatternsFormat[T] = new PatternsFormat[T] {
    def read(mapped: Projection): T = f(i1.read(mapped('a')), i2.read(mapped('b')), i3.read(mapped('c')), i4.read(mapped('d')))

    def write(obj: T): Projection = mapToProjection(
      Iterator(x => i1.write(x.asInstanceOf[A1]), x => i2.write(x.asInstanceOf[A2]), x => i3.write(x.asInstanceOf[A3]), x => i4.write(x.asInstanceOf[A4])),
      obj.productIterator
    )
  }

  def patternsFormat5[A1, A2, A3, A4, A5, T <: Product](f: (A1, A2, A3, A4, A5) => T)(implicit i1: TripleItemFormat[A1],
                                                                                      i2: TripleItemFormat[A2],
                                                                                      i3: TripleItemFormat[A3],
                                                                                      i4: TripleItemFormat[A4],
                                                                                      i5: TripleItemFormat[A5]): PatternsFormat[T] = new PatternsFormat[T] {
    def read(mapped: Projection): T = f(i1.read(mapped('a')), i2.read(mapped('b')), i3.read(mapped('c')), i4.read(mapped('d')), i5.read(mapped('e')))

    def write(obj: T): Projection = mapToProjection(
      Iterator(x => i1.write(x.asInstanceOf[A1]), x => i2.write(x.asInstanceOf[A2]), x => i3.write(x.asInstanceOf[A3]), x => i4.write(x.asInstanceOf[A4]), x => i5.write(x.asInstanceOf[A5])),
      obj.productIterator
    )
  }

}