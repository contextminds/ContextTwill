package org.rknown.backend.core.util

import scala.collection.mutable

class OrderedSet[A] private(private val backedMap: Map[A, Int], counter: Int) extends Set[A] {
  def incl(elem: A): OrderedSet[A] = {
    backedMap.get(elem) match {
      case Some(_) => this
      case None => new OrderedSet(backedMap + (elem -> counter), counter + 1)
    }
  }

  def excl(elem: A): OrderedSet[A] = new OrderedSet(backedMap - elem, counter)

  def contains(elem: A): Boolean = backedMap.contains(elem)

  def iterator: Iterator[A] = {
    val queue = mutable.PriorityQueue.empty[(A, Int)](Ordering.by(-_._2))
    backedMap.iterator.foreach(queue.enqueue(_))
    new Iterator[A] {
      def hasNext: Boolean = queue.nonEmpty

      def next(): A = queue.dequeue()._1
    }
  }

  override def equals(other: Any): Boolean = other match {
    case that: OrderedSet[_] => backedMap.keySet == that.backedMap.keySet
    case _ => backedMap.keySet.equals(other)
  }

  override def hashCode(): Int = backedMap.keySet.hashCode()

  override def toString(): String = backedMap.keySet.toString()
}

object OrderedSet {

  //private case class NumberedValue[A](value: A)(val number: Int)

  def apply[A](x: A*): OrderedSet[A] = x.foldLeft(empty[A])(_ incl _)

  def empty[A]: OrderedSet[A] = new OrderedSet[A](Map.empty, 0)

}