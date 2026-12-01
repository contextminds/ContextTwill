package org.rknown.backend.core.util

import scala.collection.{BuildFrom, mutable}

object OptionOps {

  implicit def buildFromOption[A, B]: BuildFrom[Option[A], B, Option[B]] = new BuildFrom[Option[A], B, Option[B]] {
    def fromSpecific(from: Option[A])(it: IterableOnce[B]): Option[B] = {
      val ite = it.iterator
      if (ite.hasNext) Some(ite.next()) else None
    }

    def newBuilder(from: Option[A]): mutable.Builder[B, Option[B]] = new mutable.Builder[B, Option[B]] {
      private var _res = Option.empty[B]

      def clear(): Unit = _res = None

      def result(): Option[B] = _res

      def addOne(elem: B): this.type = {
        _res = Some(elem)
        this
      }
    }
  }

}