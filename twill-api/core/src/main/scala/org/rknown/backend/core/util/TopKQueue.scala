package org.rknown.backend.core.util

/**
  * Created by Vaclav Zeman on 26. 8. 2020.
  */
class TopKQueue[T](capacity: Int, allowOverflowIfSameScore: Boolean)(implicit ord: Ordering[T]) {

  private val queue = collection.mutable.PriorityQueue.empty[T]
  private var overflowBuffer: List[T] = Nil

  /**
    * Enqueue an element to the topK queue
    *
    * @param x the element
    * @return (wasAdded, removedElements)
    *         wasAdded: true = the element has been enqueued, false = the element has not been enqueued since it has too low score
    *         removedElements: List[T] = removed elements from queue with lowest score, Nil = nothing removed
    */
  def enqueue(x: T): (Boolean, List[T]) = {
    if (queue.size < capacity) {
      queue.enqueue(x)
      true -> Nil
    } else if (ord.lt(x, queue.head)) {
      val removed = queue.dequeue()
      queue.enqueue(x)
      if (allowOverflowIfSameScore) {
        if (ord.equiv(queue.head, removed)) {
          overflowBuffer = removed :: overflowBuffer
          true -> Nil
        } else {
          val res = overflowBuffer
          overflowBuffer = Nil
          true -> (removed :: res)
        }
      } else {
        true -> List(removed)
      }
    } else if (allowOverflowIfSameScore && ord.equiv(x, queue.head)) {
      overflowBuffer = x :: overflowBuffer
      true -> Nil
    } else {
      false -> Nil
    }
  }

  def dequeue: Option[T] = {
    if (overflowBuffer.nonEmpty) {
      val x = overflowBuffer.head
      overflowBuffer = overflowBuffer.tail
      Some(x)
    } else if (queue.nonEmpty) {
      Some(queue.dequeue())
    } else {
      None
    }
  }

  def head: Option[T] = overflowBuffer.headOption.orElse(queue.headOption)

  def isFull: Boolean = queue.length >= capacity

  def isOverflowed: Boolean = overflowBuffer.nonEmpty

  def dequeueAll: Iterator[T] = Iterator.continually(dequeue).takeWhile(_.isDefined).map(_.get)

}