package org.rknown.backend.core.util

import scala.annotation.tailrec
import scala.collection.View
import scala.util.Random

/**
  * Created by Vaclav Zeman on 29. 11. 2017.
  */
object IterableOps {

  implicit class PimpedIterableOnce[T](col: IterableOnce[T]) {
    def blend[A](it: IterableOnce[A]): Iterator[Either[T, A]] = col.iterator.map[Option[T]](Some(_))
      .zipAll(it.iterator.map[Option[A]](Some(_)), None, None)
      .flatMap(x => x._1.map(Left(_)).iterator ++ x._2.map(Right(_)).iterator)

    def couples: Iterator[Set[T]] = {
      val (it1, it2) = col.iterator.splitAt(2)
      val cache = collection.mutable.ArrayBuffer.from(it1)
      if (cache.length < 2) {
        Iterator.empty
      } else {
        var pointer = 0
        new Iterator[Set[T]] {
          def hasNext: Boolean = it2.hasNext || pointer < (cache.size - 1)

          @tailrec
          def next(): Set[T] = {
            if (pointer < (cache.size - 1)) {
              val res = Set(cache.last, cache(pointer))
              pointer += 1
              res
            } else {
              cache.addOne(it2.next())
              pointer = 0
              next()
            }
          }
        }
      }
    }

    def countDistinct: Iterable[(T, Int)] = {
      val m = collection.mutable.Map.empty[T, MutableNumber[Int]]
      for (x <- col.iterator) {
        m.getOrElseUpdate(x, new MutableNumber[Int]()) += 1
      }
      m.view.mapValues(_.value)
    }

    def mapLeft[A, B](start: A)(f: (A, T) => (A, B)): Iterator[B] = {
      val it = col.iterator
      var x = start
      new Iterator[B] {
        def hasNext: Boolean = it.hasNext

        def next(): B = {
          val (y, b) = f(x, it.next())
          x = y
          b
        }
      }
    }

    def dfsTree[K](getKey: T => K, getParent: T => Option[K]): Iterator[T] = {
      val m = collection.mutable.Map.empty[Option[K], collection.mutable.ArrayBuffer[T]]
      for (x <- col.iterator) {
        val parent = getParent(x)
        m.getOrElseUpdate(parent, collection.mutable.ArrayBuffer.empty[T]) += x
      }

      def dfs(k: Option[K]): Iterator[T] = {
        m.get(k).iterator.flatten.flatMap { x =>
          val key = getKey(x)
          Iterator(x) ++ dfs(Some(key))
        }
      }

      dfs(None)
    }

    def groupBy[K](f: T => K): collection.Map[K, collection.IndexedSeq[T]] = {
      val m = collection.mutable.Map.empty[K, collection.mutable.ArrayBuffer[T]]
      for (x <- col.iterator) {
        m.getOrElseUpdate(f(x), collection.mutable.ArrayBuffer.empty) += x
      }
      m
    }

    def groupByMap[K, A](f: T => K)(fmap: T => A): collection.Map[K, collection.IndexedSeq[A]] = {
      val m = collection.mutable.Map.empty[K, collection.mutable.ArrayBuffer[A]]
      for (x <- col.iterator) {
        m.getOrElseUpdate(f(x), collection.mutable.ArrayBuffer.empty) += fmap(x)
      }
      m
    }

    def ngrams(n: Int = 0): Iterator[IndexedSeq[T]] = {
      if (n == 0) {
        val cache = col.iterator.toIndexedSeq
        (1 to cache.length).iterator.flatMap(cache.sliding)
      } else {
        def scanned(window: Seq[T]) = window.iterator.scanLeft(Vector.empty[T])((ngram, token) => ngram :+ token).drop(1)

        var lastngram: Seq[T] = Seq.empty
        val it1 = col.iterator.sliding(n).tapEach(lastngram = _).flatMap(scanned)
        var it2 = Option.empty[Iterator[Vector[T]]]
        var nextItem = Option.empty[Vector[T]]
        new Iterator[IndexedSeq[T]] {
          @tailrec
          def hasNext: Boolean = nextItem match {
            case Some(_) => true
            case None =>
              if (it1.hasNext) {
                nextItem = Some(it1.next())
                true
              } else {
                it2 match {
                  case Some(it2) =>
                    if (it2.hasNext) {
                      nextItem = Some(it2.next())
                      true
                    } else {
                      false
                    }
                  case None =>
                    it2 = Some(lastngram.tails.drop(1).filter(_.nonEmpty).flatMap(scanned))
                    hasNext
                }
              }
          }

          def next(): IndexedSeq[T] = if (hasNext) {
            val x = nextItem.get
            nextItem = None
            x
          } else {
            throw new NoSuchElementException()
          }
        }
      }
    }

    def concat(col2: IterableOnce[T]): IterableOnce[T] = new IterableOnce[T] {
      def iterator: Iterator[T] = col.iterator ++ col2.iterator
    }

    def +:(x: T): IterableOnce[T] = col.iterator ++ Iterator(x)

    def :+(x: T): IterableOnce[T] = Iterator(x) ++ col.iterator

    def distinct: View[T] = new View[T] {
      def iterator: Iterator[T] = new Iterator[T] {
        private val it = col.iterator
        private val hset = collection.mutable.Set.empty[T]
        private var nextItem = Option.empty[T]

        def hasNext: Boolean = {
          while (it.hasNext && nextItem.isEmpty) {
            val x = it.next()
            if (!hset(x)) {
              hset += x
              nextItem = Some(x)
            }
          }
          nextItem.isDefined
        }

        def next(): T = try {
          nextItem.get
        } finally {
          nextItem = None
        }
      }
    }
  }

  implicit class PimpedIterable[T](col: Iterable[T]) {
    def randomElement: Option[T] = {
      val size = col.size
      if (size == 0) None else Some(col.iterator.drop(Random.nextInt(size)).next())
    }
  }

}