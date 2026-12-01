package org.rknown.backend.core.pekko

import org.apache.pekko.actor.typed.{DispatcherSelector, Dispatchers}
import org.rknown.backend.core.pekko.ExecutionContexts.ExecutionContextsType

import scala.concurrent.ExecutionContext

/**
  * Created by Vaclav Zeman on 4. 8. 2020.
  */
class ExecutionContexts private(dispatchers: Dispatchers, custom: Map[ExecutionContextsType, ExecutionContext]) {
  def this(dispatchers: Dispatchers, custom: (ExecutionContextsType, ExecutionContext)*) = this(dispatchers, Map.from(custom))

  def apply[T <: ExecutionContextsType](implicit ect: T): ExecutionContext = custom.getOrElse(ect, dispatchers.lookup(DispatcherSelector.fromConfig(ect.name)))

  def use[T <: ExecutionContextsType, R](f: ExecutionContext => R)(implicit ect: T): R = f(apply[T])
}

object ExecutionContexts {

  trait ExecutionContextsType {
    def name: String
  }

  sealed trait Background extends ExecutionContextsType {
    def name: String = "background-dispatcher"
  }

  implicit object Background extends Background

  lazy val threadPerExecution: ExecutionContext = ExecutionContext.fromExecutor((runnable: Runnable) => new Thread(runnable).start())

}