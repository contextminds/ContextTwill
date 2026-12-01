package org.rknown.backend.core.util

/**
  * Created by Vaclav Zeman on 4. 12. 2017.
  */
object MapOps {

  implicit class PimpedMap[A, B](val hmap: Map[A, B]) extends AnyVal {

    /**
      * Get an item from the map by a key and then update it. If the key does not exist, then the default is added to the map without updating.
      */
    def merged[C >: B](key: A, value: B)(merge: (B, B) => C): Map[A, C] = hmap.updated(key, hmap.get(key).map(merge(_, value)).getOrElse(value))

    def merge(otherMap: Map[A, B])(merge: (B, B) => B): Map[A, B] = otherMap.iterator.foldLeft(hmap)((res, x) => res.updatedWith(x._1)(_.map(merge(_, x._2)).orElse(Some(x._2))))

    /**
      * Breadth-first search of graph from a specific node
      *
      * @param root start node
      * @param f    value to neighbours keys
      * @return (A, B, Depth - distance from starting node)
      */
    def bfs(root: A)(f: B => Iterable[A]): Iterable[(A, B, Int)] = {
      new Iterable[(A, B, Int)] {
        def iterator: Iterator[(A, B, Int)] = new Iterator[(A, B, Int)] {
          private val queue = collection.mutable.Map(0 -> collection.mutable.Set.from(hmap.get(root).map(_ => root)))
          private var _hmap = hmap
          private var depth = 0

          def hasNext: Boolean = queue.get(depth).exists(_.nonEmpty)

          def next(): (A, B, Int) = {
            val cqueue = queue(depth)
            val node = cqueue.head
            cqueue -= node
            val res = (node, _hmap(node), depth)
            _hmap = _hmap - node
            f(res._2).iterator.filter(x => _hmap.contains(x) && !cqueue(x)).foreach(queue.getOrElseUpdate(depth + 1, collection.mutable.Set.empty) += _)
            if (cqueue.isEmpty) {
              queue -= depth
              depth += 1
            }
            res
          }
        }
      }
    }
  }

  implicit class PimpedMapWithTraversable[A, B, C[X] <: Iterable[X]](map: Map[A, C[B]]) {

    def mergeWith(other: IterableOnce[(A, C[B])]): Map[A, C[B]] = other.iterator.foldLeft(map) {
      case (resultMap, (key, valueCol)) => resultMap.merged(key, valueCol)((x, y) => (x ++ y).asInstanceOf[C[B]])
    }

  }

}
