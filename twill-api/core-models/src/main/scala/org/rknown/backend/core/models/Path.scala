package org.rknown.backend.core.models

import org.rknown.backend.core.models.Path.Edge
import org.rknown.backend.core.models.Score.MergeScore
import org.rknown.backend.core.models.data.{ResourceRelation, Tag}
import org.rknown.backend.core.rdf.TripleItem

import scala.language.implicitConversions
import scala.reflect.ClassTag

/**
  * Created by Vaclav Zeman on 27. 11. 2017.
  */
case class Path[+T, +E, S <: Score](source: T, target: T, edges: IndexedSeq[Edge[T, E]], score: S) {
  def reverse: Path[T, E, S] = this.copy(source = target, target = source)

  def +[A >: T, B >: E](path: Path[A, B, S])(implicit mergeScore: MergeScore[S]): Path[A, B, S] = Path(source, path.target, edges ++ path.edges, score :+ path.score)
}

object Path {

  type DirectPath = Path[TripleItem.Uri, Path.UriWithLabels, Score.MaxScore[Int]]

  case class Node[+T, +S <: Score](value: T, score: S)

  object Node {
    implicit def apply[T](value: T): Node[T, Score.None.type] = new Node(value, Score.None)
  }

  case class Edge[+T, +E](value: E, source: T, target: T)

  sealed trait AdditionalData

  case class GraphAdditionalData(owner: Id, workspace: Option[Id]) extends AdditionalData

  case class SemanticTypesAdditionalData(stags: Seq[Tag.Semantic]) extends AdditionalData

  case class RelationTypeAdditionalData(relationType: ResourceRelation.Type.Type) extends AdditionalData

  class CombAdditionalData private(private val _data: Map[String, AdditionalData]) extends AdditionalData {
    def :+(x: AdditionalData): CombAdditionalData = x match {
      case x: CombAdditionalData => new CombAdditionalData(_data ++ x._data)
      case x => new CombAdditionalData(_data + (x.getClass.getSimpleName -> x))
    }

    def data: Iterable[AdditionalData] = _data.values

    def getByType[T <: AdditionalData](implicit classTag: ClassTag[T]): Option[T] = _data.get(classTag.runtimeClass.getSimpleName).collectFirst {
      case classTag(x) => x
    }

    override def toString: String = _data.valuesIterator.mkString("; ")
  }

  private object CombAdditionalData {
    def apply(): CombAdditionalData = new CombAdditionalData(Map.empty)
  }

  implicit class PimpedAdditionalData(val x: AdditionalData) extends AnyVal {
    def :+(that: AdditionalData): CombAdditionalData = x match {
      case data: CombAdditionalData => data :+ that
      case x => CombAdditionalData() :+ x :+ that
    }
  }

  sealed trait RelatedNode

  case class RelatedNodeSingle(resource: TripleItem.PrefixedUri, labels: Seq[TripleItem.Text], scopes: Set[Scope], data: Option[AdditionalData] = None) extends RelatedNode

  case class RelatedNodeTo(resource: TripleItem.PrefixedUri, relatedResource: Set[TripleItem.PrefixedUri], labels: Seq[TripleItem.Text], scopes: Set[Scope], data: Option[AdditionalData] = None) extends RelatedNode

  case class RelatedTag(tag: Tag, freq: Int)

  case class UriWithLabels(uri: TripleItem.Uri, labels: Seq[TripleItem.Text])

  implicit def nodeOrdering[T, S <: Score](implicit comp: Ordering[S]): Ordering[Path.Node[T, S]] = Ordering.by[Path.Node[T, S], S](_.score)

  implicit def pathOrdering[T, E, S <: Score](implicit comp: Ordering[S]): Ordering[Path[T, E, S]] = Ordering.by[Path[T, E, S], S](_.score)

}