package org.rknown.backend.core.models.sla

import org.rknown.backend.core.util.OrderedSet

import scala.language.implicitConversions

case class Subscription(id: Subscription.Id, restrictions: Map[Restriction.Id, Restriction], maxSubUsers: Int, lifetime: Boolean) {
  //lazy val toEntityCounters: EntityCounters = EntityCounters(this, restrictions.iterator.flatMap(x => x._2.defaultUsedUnits.map(x._1 -> _)).toMap)

  def +(that: Subscription): Subscription = Subscription(id, restrictions ++ that.restrictions, maxSubUsers, lifetime)
}

object Subscription {

  sealed trait Id {
    def +(id: Id): Id

    final def primary: Id = ids.head

    def ids: Iterable[Id]
  }

  object Id {
    final case class Name(name: String) extends Id {
      override def toString: String = name

      def +(id: Id): Id = id match {
        case x: RemoteName => Composed(this, OrderedSet(x))
        case x => x
      }

      override def equals(other: Any): Boolean = other match {
        case that: Name => name == that.name
        case Composed(that, _) => name == that.name
        case _ => false
      }

      def ids: Iterable[Id] = List(this)

      override def hashCode(): Int = name.hashCode
    }

    final case class RemoteName(source: SubscriptionSource, name: String) extends Id {
      override def toString: String = s"remote:${source.name}:$name"

      def +(id: Id): Id = id match {
        case x: Name => Composed(x, OrderedSet(this))
        case x: Composed => Composed(x.name, x.remotes.incl(this))
        case x => x
      }

      override def equals(other: Any): Boolean = other match {
        case that: RemoteName => source == that.source && name == that.name
        case Composed(_, that) => that.contains(this)
        case _ => false
      }

      def ids: Iterable[Id] = List(this)

      override def hashCode(): Int = 31 * 2 + name.hashCode + source.hashCode
    }

    object RemoteName {
      def apply(x: String): Option[RemoteName] = {
        val RemoteNamePattern = "remote:(.+):(.+)".r
        x match {
          case RemoteNamePattern(source, name) => SubscriptionSource(source).map(RemoteName(_, name))
          case _ => None
        }
      }
    }

    final case class Composed(name: Name, remotes: OrderedSet[RemoteName]) extends Id {
      override def toString: String = name.toString

      def +(id: Id): Id = id match {
        case x: Name => Composed(x, remotes)
        case x: RemoteName => Composed(name, remotes.incl(x))
        case x => x
      }

      def ids: Iterable[Id] = name :: remotes.toList

      override def equals(other: Any): Boolean = other match {
        case that: Composed => name == that.name && remotes == that.remotes
        case that: Name => name == that
        case that: RemoteName => remotes.contains(that)
      }

      override def hashCode(): Int = name.hashCode()
    }

    implicit def apply(x: String): Id = Name(x)
  }

}