package org.rknown.backend.core.models.data

import org.rknown.backend.core.rdf.TripleItem

import scala.collection.IterableOps

/**
  * Created by Vaclav Zeman on 11. 8. 2020.
  */
sealed trait Tag extends Description {
  val name: String
}

object Tag {

  sealed trait User extends Tag {
    override def hashCode(): Int = this.name.hashCode

    override def equals(obj: Any): Boolean = obj match {
      case x: User => name == x.name
      case _ => false
    }
  }

  case class Simple(name: String) extends User

  case class WithUri(name: String, uri: TripleItem.Uri) extends User

  case class Semantic(name: String) extends Tag

  object Semantic {
    val Topic: Semantic = Semantic("topic")
    val Keyword: Semantic = Semantic("keyword")
    val Question: Semantic = Semantic("question")
    val Heading: Semantic = Semantic("heading")
    val Article: Semantic = Semantic("article")
    val Map: Semantic = Semantic("map")
    val ContentStyle: Semantic = Semantic("contentStyle")
  }

  implicit class PimpedTags[+CC[_], +C](val x: IterableOps[Tag, CC, C]) extends AnyVal {
    def splitTags: (CC[User], CC[Semantic]) = x.partitionMap{
      case x: Tag.User => Left(x)
      case x: Tag.Semantic => Right(x)
    }

    def toUserTags: CC[Tag.User] = x.collect {
      case x: Tag.User => x
    }

    def toSemanticTags: CC[Tag.Semantic] = x.collect {
      case x: Tag.Semantic => x
    }
  }

}