package org.rknown.backend.core.models

import org.rknown.backend.core.models.Scope.ScopeType

import scala.reflect.ClassTag

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 4. 12. 2017.
  */
trait Score {
  def extract[T <: Score](implicit ct: ClassTag[T]): Option[T] = this match {
    case ct(x) => Some(x)
    case x: Score.CombScore => x.scores.view.flatMap(_.extract[T]).headOption
    case _ => None
  }
}

object Score {

  implicit class PimpedScore[T <: Score](score: T) {
    def :+(score2: T)(implicit mergeScore: MergeScore[T]): T = mergeScore.merge(score, score2)

    //def putIfMissing[A <: Score](score2: A)(implicit ct: ClassTag[T]): Score = score.extract[A].map(_ => score).getOrElse(score :+ score2)
  }

  sealed abstract class NumScore[A] extends Score {
    val value: A
  }

  sealed trait CombScore extends Score {
    def scores: Iterable[Score]
  }

  case object None extends Score

  case class MaxScore[T](value: T) extends NumScore[T]

  case class MinScore[T](value: T) extends NumScore[T]

  case class MaxScope(value: ScopeType) extends Score

  object MaxScope {
    def apply(x: Set[Scope]) = new MaxScope(x.iterator.map(Scope.scopeToScopeType).min)
  }


  /*object LuceneScore {
    object Max extends LuceneScore(1000000.0)

    object Zero extends LuceneScore(0)
  }*/

  //case class Frequency(value: Int) extends NumScore[Int]

  abstract class CombScore2[T1 <: Score, T2 <: Score](val score1: T1, val score2: T2) extends CombScore {
    def scores: Iterable[Score] = List(score1, score2)

    def ptype: CombScore2[T1, T2] = CombScore2.this
  }

  abstract class CombScore3[T1 <: Score, T2 <: Score, T3 <: Score](val score1: T1, val score2: T2, val score3: T3) extends CombScore {
    def scores: Iterable[Score] = List(score1, score2, score3)

    def ptype: CombScore3[T1, T2, T3] = CombScore3.this
  }

  abstract class CombScore4[T1 <: Score, T2 <: Score, T3 <: Score, T4 <: Score](val score1: T1, val score2: T2, val score3: T3, val score4: T4) extends CombScore {
    final def scores: Iterable[Score] = List(score1, score2, score3, score4)

    final def ptype: CombScore4[T1, T2, T3, T4] = CombScore4.this
  }

  def combMerger2[T1 <: Score, T2 <: Score, T <: CombScore2[T1, T2]](builder: (T1, T2) => T)(implicit m1: MergeScore[T1], m2: MergeScore[T2]): MergeScore[T] = (score1: T, score2: T) => builder(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2)
  )

  def combMerger3[T1 <: Score, T2 <: Score, T3 <: Score, T <: CombScore3[T1, T2, T3]](builder: (T1, T2, T3) => T)(implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3]): MergeScore[T] = (score1: T, score2: T) => builder(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3)
  )

  def combMerger4[T1 <: Score, T2 <: Score, T3 <: Score, T4 <: Score, T <: CombScore4[T1, T2, T3, T4]](builder: (T1, T2, T3, T4) => T)(implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3], m4: MergeScore[T4]): MergeScore[T] = (score1: T, score2: T) => builder(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3),
    m4.merge(score1.score4, score2.score4)
  )

  /*class FulltextItemScore(val score: Double, val isDbpedia: Boolean, _frequency: => Int) extends Score {
    lazy val frequency: Int = _frequency

    def withScore(score: Double): FulltextItemScore = new FulltextItemScore(score, isDbpedia, _frequency)
  }*/

  trait MergeScore[T <: Score] {
    def merge(score1: T, score2: T): T
  }

  abstract class MergeNumeric[A, B <: NumScore[A]](implicit n: Numeric[A]) extends MergeScore[B] {
    def build(value: A): B

    final def merge(score1: B, score2: B): B = build(n.plus(score1.value, score2.value))
  }

  implicit object MergeScopes extends MergeScore[MaxScope] {
    def merge(score1: MaxScope, score2: MaxScope): MaxScope = implicitly[Ordering[MaxScope]].min(score1, score2)
  }

  implicit def mergeMaxScore[T](implicit n: Numeric[T]): MergeScore[MaxScore[T]] = new MergeNumeric[T, MaxScore[T]] {
    def build(value: T): MaxScore[T] = MaxScore(value)
  }

  implicit def mergeMinScore[T](implicit n: Numeric[T]): MergeScore[MinScore[T]] = new MergeNumeric[T, MinScore[T]] {
    def build(value: T): MinScore[T] = MinScore(value)
  }

  /*implicit object MergeComb extends MergeScore[CombScore] {
    def merge(score1: CombScore, score2: CombScore): CombScore = {
      val merged = score1.scores.iterator.zipAll(score2.scores.iterator, Score.None, Score.None).map(x => x._1 :+ x._2).toVector
      merged.length match {
        case 2 => CombScore2(merged(0), merged(1))
        case 3 => CombScore3(merged(0), merged(1), merged(2))
        case 4 => CombScore4(merged(0), merged(1), merged(2), merged(3))
        case _ => throw new UnsupportedOperationException
      }
    }
  }

  implicit object MergeAnyScore extends MergeScore[Score] {
    def merge(score1: Score, score2: Score): Score = (score1, score2) match {
      case (_: Score.None.type, y) => y
      case (x, _: Score.None.type) => x
      case (x: MaxMatch, y: MaxMatch) => x :+ y
      case (x: MaxScope, y: MaxScope) => x :+ y
      case (x: LuceneScore, y: LuceneScore) => x :+ y
      case (x: Frequency, y: Frequency) => x :+ y
      case (x: CombScore, y: CombScore) => x :+ y
      case (x, y: CombScore) => CombScore(x) :+ y
      //case (x: CombScore, y) => x :+ CombScore(y)
      //case (x, y) => CombScore(x, y)
    }
  }*/

  /*implicit def mergeCombScore2[T1 <: Score, T2 <: Score, T <: CombScore2[T1, T2]](implicit m1: MergeScore[T1], m2: MergeScore[T2], build: (T1, T2) => T): MergeScore[T] = (score1: T, score2: T) => build(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2)
  )

  implicit def mergeCombScore3[T1 <: Score, T2 <: Score, T3 <: Score, T <: CombScore3[T1, T2, T3]](implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3], build: (T1, T2, T3) => T): MergeScore[T] = (score1: T, score2: T) => build(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3)
  )

  implicit def mergeCombScore4[T1 <: Score, T2 <: Score, T3 <: Score, T4 <: Score, T <: CombScore4[T1, T2, T3, T4]](implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3], m4: MergeScore[T4], build: (T1, T2, T3, T4) => T): MergeScore[T] = (score1: T, score2: T) => build(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3),
    m4.merge(score1.score4, score2.score4)
  )*/

  /*implicit def mergeCombScore2[T1 <: Score, T2 <: Score](implicit m1: MergeScore[T1], m2: MergeScore[T2], builder: (T1, T2) => C): MergeScore[CombScore2[T1, T2]] = (score1: CombScore2[T1, T2], score2: CombScore2[T1, T2]) => new CombScore2(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2)
  )

  implicit def mergeCombScore3[T1 <: Score, T2 <: Score, T3 <: Score](implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3]): MergeScore[CombScore3[T1, T2, T3]] = (score1: CombScore3[T1, T2, T3], score2: CombScore3[T1, T2, T3]) => new CombScore3(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3)
  )*/

  /*implicit def mergeCombScore4[T1 <: Score, T2 <: Score, T3 <: Score, T4 <: Score](implicit m1: MergeScore[T1], m2: MergeScore[T2], m3: MergeScore[T3], m4: MergeScore[T4]): MergeScore[CombScore4[T1, T2, T3, T4]] = (score1: CombScore4[T1, T2, T3, T4], score2: CombScore4[T1, T2, T3, T4]) => new CombScore4(
    m1.merge(score1.score1, score2.score1),
    m2.merge(score1.score2, score2.score2),
    m3.merge(score1.score3, score2.score3),
    m4.merge(score1.score4, score2.score4)
  )*/

  implicit def numToMaxScore[T](x: T)(implicit n: Numeric[T]): MaxScore[T] = MaxScore(x)

  implicit def numToMinScore[T](x: T)(implicit n: Numeric[T]): MinScore[T] = MinScore(x)

  implicit val noneScoreOrdering: Ordering[Score.None.type] = Ordering.by[Score.None.type, Int](_ => 0)

  implicit def maxScoreOrdering[T](implicit n: Numeric[T]): Ordering[MaxScore[T]] = Ordering.by[Score.MaxScore[T], T](_.value).reverse

  implicit def minScoreOrdering[T](implicit n: Numeric[T]): Ordering[MinScore[T]] = Ordering.by[Score.MinScore[T], T](_.value)

  implicit val scopesOrdering: Ordering[Score.MaxScope] = Ordering.by[Score.MaxScope, ScopeType](x => x.value)

  implicit def combScore2Ordering[T1 <: Score, T2 <: Score](implicit o1: Ordering[T1], o2: Ordering[T2]): Ordering[Score.CombScore2[T1, T2]] = Ordering.by[Score.CombScore2[T1, T2], (T1, T2)](x => x.score1 -> x.score2)

  implicit def combScore3Ordering[T1 <: Score, T2 <: Score, T3 <: Score](implicit o1: Ordering[T1], o2: Ordering[T2], o3: Ordering[T3]): Ordering[Score.CombScore3[T1, T2, T3]] = Ordering.by[Score.CombScore3[T1, T2, T3], (T1, T2, T3)](x => (x.score1, x.score2, x.score3))

  implicit def combScore4Ordering[T1 <: Score, T2 <: Score, T3 <: Score, T4 <: Score](implicit o1: Ordering[T1], o2: Ordering[T2], o3: Ordering[T3], o4: Ordering[T4]): Ordering[Score.CombScore4[T1, T2, T3, T4]] = Ordering.by[Score.CombScore4[T1, T2, T3, T4], (T1, T2, T3, T4)](x => (x.score1, x.score2, x.score3, x.score4))

  //implicit def combScore3Ordering[T1 <: Score, T2 <: Score, T3 <: Score, T[A, B, C] <: CombScore3[T1, T2, T3]](implicit o1: Ordering[T1], o2: Ordering[T2], o3: Ordering[T3]): Ordering[T[T1, T2, T3]] = Ordering.by[T[T1, T2, T3], (T1, T2, T3)](x => (x.score1, x.score2, x.score3))

}