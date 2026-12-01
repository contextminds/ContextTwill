package org.rknown.backend.core.models.data

import org.rknown.backend.core.models.data.ResourceRelation.Type.Type

/**
  * Created by Vaclav Zeman on 12. 8. 2020.
  */
sealed trait ResourceRelation[+R, T] {
  val target: T

  final def mapRelation[A](f: R => A): ResourceRelation[A, T] = map(f, x => x)

  final def mapTarget[A](f: T => A): ResourceRelation[R, A] = map(x => x, f)

  def map[A, B](f: R => A, g: T => B): ResourceRelation[A, B]

  def weight: Int

  def relationType: ResourceRelation.Type.Type

  def isDirect: Boolean
}

object ResourceRelation {

  object Type extends Enumeration {
    type Type = Value
    val Direct, TwoHops, Weak = Value
  }

  sealed trait WithRelation[R, T] extends ResourceRelation[R, T] {
    val relation: R
  }

  case class Direct[R, T](relation: R, target: T) extends WithRelation[R, T] {
    def map[A, B](f: R => A, g: T => B): ResourceRelation[A, B] = Direct(f(relation), g(target))

    def weight: Int = 12

    def isDirect: Boolean = true

    def relationType: Type = Type.Direct
  }

  case class Inversed[R, T](relation: R, target: T) extends WithRelation[R, T] {
    def map[A, B](f: R => A, g: T => B): ResourceRelation[A, B] = Inversed(f(relation), g(target))

    def weight: Int = 12

    def isDirect: Boolean = true

    def relationType: Type = Type.Direct
  }

  case class TransparentRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = TransparentRelation(g(target))

    def weight: Int = 8

    def isDirect: Boolean = true

    def relationType: Type = Type.Direct
  }

  case class DirectNonRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = DirectNonRelation(g(target))

    def weight: Int = 12

    def isDirect: Boolean = true

    def relationType: Type = Type.Direct
  }

  case class InversedNonRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = InversedNonRelation(g(target))

    def weight: Int = 12

    def isDirect: Boolean = true

    def relationType: Type = Type.Direct
  }

  case class TwoHopsRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = TwoHopsRelation(g(target))

    def weight: Int = 5

    def isDirect: Boolean = false

    def relationType: Type = Type.TwoHops
  }

  case class WeakRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = WeakRelation(g(target))

    def weight: Int = 1

    def isDirect: Boolean = false

    def relationType: Type = Type.Weak
  }

  case class GraphRelation[T](target: T) extends ResourceRelation[Nothing, T] {
    def map[A, B](f: Nothing => A, g: T => B): ResourceRelation[A, B] = GraphRelation(g(target))

    def weight: Int = 8

    def isDirect: Boolean = false

    def relationType: Type = Type.Weak
  }

}