package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.scaladsl.ActorContext
import org.apache.pekko.actor.typed.{ActorRef, Behavior}

trait ActorBuilder {

  def spawn[T](behavior: Behavior[T], name: String): ActorRef[T]

  def spawn[T](behavior: Behavior[T]): ActorRef[T]

}

object ActorBuilder {

  private class Default(context: ActorContext[_]) extends ActorBuilder {
    def spawn[T](behavior: Behavior[T], name: String): ActorRef[T] = context.spawn(behavior, name)

    def spawn[T](behavior: Behavior[T]): ActorRef[T] = context.spawnAnonymous(behavior)
  }

  def apply(context: ActorContext[_]): ActorBuilder = new Default(context)


  implicit def actorContextToActorBuilder(implicit actorContext: ActorContext[_]): ActorBuilder = apply(actorContext)

}