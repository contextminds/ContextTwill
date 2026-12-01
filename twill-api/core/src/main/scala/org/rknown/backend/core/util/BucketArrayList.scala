package org.rknown.backend.core.util

import java.util

import org.rknown.backend.core.util.BucketArrayList.ArrayBuilder

/**
  * Created by Vaclav Zeman on 30. 6. 2020.
  */
class BucketArrayList[T, V] extends BucketArrayList.List[V] {

  self: ArrayBuilder[T, V] =>

  private var array: Array[T] = buildEmptyBucket
  private var pointer: Int = 0
  private var _size: Int = 0

  private def getBucket(i: Int): Array[T] = {
    val x = buildArray(bucketSize)
    Array.copy(array, i, x, 0, bucketSize)
    x
  }

  private def movePointer(): Unit = do {
    pointer += bucketSize
  } while (pointer < array.length && !isEmptyBucket(getBucket(pointer)))

  def addAll(v: Seq[V]): Unit = {
    val newValuesSize = v.size
    val requiredSize = (_size + newValuesSize) * bucketSize
    if (requiredSize > array.length) {
      for (newArrayLength <- Iterator.iterate(array.length * 2)(_ * 2).find(_ >= requiredSize)) {
        val newArray = buildArray(newArrayLength)
        array.copyToArray(newArray)
        val emptyBucket = buildEmptyBucket
        for (i <- array.length until newArray.length by bucketSize) {
          Array.copy(emptyBucket, 0, newArray, i, bucketSize)
        }
        array = newArray
      }
    }
    for (x <- v) {
      Array.copy(serValue(x), 0, array, pointer, bucketSize)
      movePointer()
    }
    _size += newValuesSize
  }

  def add(v: V): Unit = {
    if (pointer >= array.length) {
      val newArray = buildArray(array.length * 2)
      array.copyToArray(newArray)
      val emptyBucket = buildEmptyBucket
      for (i <- (pointer + bucketSize) until newArray.length by bucketSize) {
        Array.copy(emptyBucket, 0, newArray, i, bucketSize)
      }
      array = newArray
    }
    Array.copy(serValue(v), 0, array, pointer, bucketSize)
    movePointer()
    _size += 1
  }

  private def removeValue(i: Int): Unit = {
    Array.copy(buildEmptyBucket, 0, array, i, bucketSize)
    if (i < pointer) pointer = i
    _size -= 1
  }

  private def shrinkArray(newArrayLength: Int): Unit = {
    val newArray = buildArray(newArrayLength)
    pointer = 0
    for (bucket <- (array.indices by bucketSize).iterator.map(getBucket).filter(!isEmptyBucket(_))) {
      Array.copy(bucket, 0, newArray, pointer, bucketSize)
      pointer += bucketSize
    }
    if (pointer < newArray.length) {
      val emptyBucket = buildEmptyBucket
      for (i <- pointer until newArray.length by bucketSize) {
        Array.copy(emptyBucket, 0, newArray, i, bucketSize)
      }
    }
    array = newArray
  }

  def removeAll(v: Seq[V]): Unit = {
    val ma = new util.LinkedList[Array[T]]()
    v.iterator.map(serValue).foreach(ma.add)
    for ((i, v) <- (array.indices by bucketSize).iterator.map(i => i -> getBucket(i)).takeWhile(_ => !ma.isEmpty)) {
      val it = ma.listIterator()
      var removed = false
      while (!removed && it.hasNext) {
        if (it.next().sameElements(v)) {
          it.remove()
          removeValue(i)
          removed = true
        }
      }
    }
    if (_size * bucketSize * 2 <= array.length) {
      for (newArrayLength <- Iterator.iterate(array.length / 2)(_ / 2).takeWhile(x => x >= _size * bucketSize && x >= bucketSize).to(LazyList).lastOption) {
        shrinkArray(newArrayLength)
      }
    }
  }

  def remove(v: V): Boolean = {
    val sv = serValue(v)
    (array.indices by bucketSize).iterator.map(i => i -> getBucket(i)).find(_._2.sameElements(sv)).map(_._1) match {
      case Some(i) =>
        removeValue(i)
        if (_size * bucketSize * 2 == array.length) {
          shrinkArray(_size * bucketSize)
        }
        true
      case None => false
    }
  }

  def size: Int = _size

  def collection: IndexedSeq[V] = (array.indices by bucketSize).iterator.map(getBucket).filter(!isEmptyBucket(_)).map(deserValue).toVector

}

object BucketArrayList {

  trait List[V] {
    def add(v: V): Unit

    def addAll(v: Seq[V]): Unit

    def remove(v: V): Boolean

    def removeAll(v: Seq[V]): Unit

    def size: Int

    def collection: IndexedSeq[V]
  }

  trait ArrayBuilder[T, V] {
    val bucketSize: Int

    def buildArray(size: Int): Array[T]

    def serValue(v: V): Array[T]

    def deserValue(v: Array[T]): V

    def buildEmptyBucket: Array[T]

    def isEmptyBucket(v: Array[T]): Boolean
  }

}