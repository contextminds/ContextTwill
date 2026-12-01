package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior, Props, SpawnProtocol}
import org.apache.pekko.util.Timeout

import scala.concurrent.Future
import scala.concurrent.duration.DurationInt

trait AsyncActorBuilder {

  def spawn[T](behavior: Behavior[T], name: String): Future[ActorRef[T]]

  def spawn[T](behavior: Behavior[T]): Future[ActorRef[T]]

}

object AsyncActorBuilder {

  private type Spawner = ActorRef[SpawnProtocol.Command]

  def spawner: Behavior[SpawnProtocol.Command] = SpawnProtocol()

  implicit private val timeout: Timeout = 5.seconds

  private class Default(spawner: Spawner)(implicit system: ActorSystem[_]) extends AsyncActorBuilder {
    def spawn[T](behavior: Behavior[T], name: String): Future[ActorRef[T]] = spawner.ask(SpawnProtocol.Spawn(behavior, name, Props.empty, _))

    def spawn[T](behavior: Behavior[T]): Future[ActorRef[T]] = spawn(behavior, "")
  }

  def apply(spawner: Spawner)(implicit system: ActorSystem[_]): AsyncActorBuilder = new Default(spawner)

}