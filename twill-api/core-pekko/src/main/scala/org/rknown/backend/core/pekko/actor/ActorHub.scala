package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.scaladsl.AskPattern.Askable
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, Behavior, Scheduler, Terminated}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.ActorHub.Command

import scala.concurrent.Future
import scala.util.Try

/**
  * Created by Vaclav Zeman on 27. 2. 2020.
  */
object ActorHub {

  type Builder[P, T] = Behavior[Command[P, T]] => ActorRef[Command[P, T]]

  sealed trait Command[+P, +T]

  object Command {

    case object Stop extends Command[Nothing, Nothing]

    case class Get[P, T](key: String, replyTo: ActorRef[Option[ActorRef[T]]]) extends Command[P, T]

    case class Create[P, T](key: String, params: P, replyTo: ActorRef[StatusReply[Option[ActorRef[T]]]]) extends Command[P, T]

    case class GetOrCreate[P, T](key: String, params: P, replyTo: ActorRef[StatusReply[ActorRef[T]]]) extends Command[P, T]

    case class CreateWithKeys[P, T](keys: Seq[String], params: P, replyTo: ActorRef[StatusReply[Option[ActorRef[T]]]]) extends Command[P, T]

    case class GetOrCreateWithKeys[P, T](key: Seq[String], params: P, replyTo: ActorRef[StatusReply[ActorRef[T]]]) extends Command[P, T]

    def get[P, T](key: String)(replyTo: ActorRef[Option[ActorRef[T]]]): Get[P, T] = Get(key, replyTo)

    def getOrCreate[P, T](key: String, params: P)(replyTo: ActorRef[StatusReply[ActorRef[T]]]): GetOrCreate[P, T] = GetOrCreate(key, params, replyTo)

    def create[P, T](key: String, params: P)(replyTo: ActorRef[StatusReply[Option[ActorRef[T]]]]): Create[P, T] = Create(key, params, replyTo)

    def getOrCreateWithKeys[P, T](keys: Seq[String], params: P)(replyTo: ActorRef[StatusReply[ActorRef[T]]]): GetOrCreateWithKeys[P, T] = GetOrCreateWithKeys(keys, params, replyTo)

    def createWithKeys[P, T](keys: Seq[String], params: P)(replyTo: ActorRef[StatusReply[Option[ActorRef[T]]]]): CreateWithKeys[P, T] = CreateWithKeys(keys, params, replyTo)

  }

  def apply[P, T](create: P => Behavior[T]): Behavior[Command[P, T]] = Behaviors.setup[Command[P, T]] { context =>
    val keyToName = collection.mutable.HashMap.empty[String, String]
    val nameToKeys = collection.mutable.HashMap.empty[String, collection.mutable.Set[String]]

    def createChild(keys: Seq[String], params: P) = Try {
      val actorRef = context.spawnAnonymous(create(params))
      context.watch(actorRef)
      for (key <- keys) {
        keyToName.put(key, actorRef.path.name)
        nameToKeys.getOrElseUpdate(actorRef.path.name, collection.mutable.Set.empty).add(key)
      }
      actorRef
    }

    def removeChild(name: String): Unit = {
      nameToKeys.remove(name).foreach(_.foreach(keyToName.remove))
    }

    Behaviors.receiveMessage[Command[P, T]] {
      case Command.Get(key, replyTo) =>
        replyTo ! keyToName.get(key).flatMap(context.child).map(_.unsafeUpcast[T])
        Behaviors.same
      case Command.Create(key, params, replyTo) =>
        if (keyToName.get(key).flatMap(context.child).isEmpty) {
          replyTo ! createChild(List(key), params).map(Some(_)).fold(StatusReply.error[Option[ActorRef[T]]], StatusReply.success)
        } else {
          replyTo ! StatusReply.success(None)
        }
        Behaviors.same
      case Command.CreateWithKeys(keys, params, replyTo) =>
        if (keys.forall(keyToName.get(_).flatMap(context.child).isEmpty)) {
          replyTo ! createChild(keys, params).map(Some(_)).fold(StatusReply.error[Option[ActorRef[T]]], StatusReply.success)
        } else {
          replyTo ! StatusReply.success(None)
        }
        Behaviors.same
      case Command.GetOrCreate(key, params, replyTo) =>
        keyToName.get(key).flatMap(context.child).map(_.unsafeUpcast[T]) match {
          case Some(x) => replyTo ! StatusReply.success(x)
          case None => replyTo ! createChild(List(key), params).fold(StatusReply.error[ActorRef[T]], StatusReply.success)
        }
        Behaviors.same
      case Command.GetOrCreateWithKeys(keys, params, replyTo) =>
        keys.iterator.flatMap(keyToName.get(_).flatMap(context.child).map(_.unsafeUpcast[T])).nextOption() match {
          case Some(x) => replyTo ! StatusReply.success(x)
          case None => replyTo ! createChild(keys, params).fold(StatusReply.error[ActorRef[T]], StatusReply.success)
        }
        Behaviors.same
      case Command.Stop => Behaviors.stopped
    }.receiveSignal {
      case (_, Terminated(child)) =>
        removeChild(child.path.name)
        Behaviors.same
    }
  }

  def create[K, P, T](createKeys: P => Seq[K], keyToString: K => String, builder: Builder[P, T])(create: P => Behavior[T]): ActorHub[K, P, T] = {
    new ActorHub(builder(apply(create)), createKeys, keyToString)
  }

}

class ActorHub[K, P, T](val actorRef: ActorRef[Command[P, T]], createKeys: P => Seq[K], keyToString: K => String) {
  def get(key: K)(implicit timeout: Timeout, scheduler: Scheduler): Future[Option[ActorRef[T]]] = {
    actorRef.ask(Command.get(keyToString(key)))
  }

  def getOrCreate(params: P)(implicit timeout: Timeout, scheduler: Scheduler): Future[ActorRef[T]] = {
    actorRef.askWithStatus(Command.getOrCreateWithKeys(createKeys(params).map(keyToString), params))
  }

  def create(params: P)(implicit timeout: Timeout, scheduler: Scheduler): Future[Option[ActorRef[T]]] = {
    actorRef.askWithStatus(Command.createWithKeys(createKeys(params).map(keyToString), params))
  }
}