package org.rknown.backend.core.util

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 29. 10. 2018.
  */
trait ReversableConverter[A, B] {

  def sourceToTarget(s: A): B

  def targetToSource(t: B): A

}

object ReversableConverter {

  implicit class PimpedAny1[A, B](val x: A)(implicit conv: ReversableConverter[A, B]) {
    def convert: B = conv.sourceToTarget(x)
  }

  implicit class PimpedAny2[A, B](val x: A)(implicit conv: ReversableConverter[B, A]) {
    def convert: B = conv.targetToSource(x)
  }

  implicit def conv1[A, B](conv: ReversableConverter[A, B]): A => B = conv.sourceToTarget

  implicit def conv2[A, B](conv: ReversableConverter[B, A]): A => B = conv.targetToSource

  //implicit def conv1[A, B](a: A)(implicit conv: ReversableConverter[A, B]): B = conv.sourceToTarget(a)

  //implicit def conv2[A, B](a: A)(implicit conv: ReversableConverter[B, A]): B = conv.targetToSource(a)

}