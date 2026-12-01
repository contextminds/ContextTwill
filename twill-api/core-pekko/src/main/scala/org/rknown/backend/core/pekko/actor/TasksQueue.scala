package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors, TimerScheduler}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.pekko.actor.TasksQueue._
import org.rknown.backend.core.util.BasicExceptions.ServiceUnavailable
import org.rknown.backend.core.util.Functor
import org.rknown.backend.core.util.PrettyPrinters.PimpedDuration

import scala.annotation.tailrec
import scala.concurrent.duration.{Duration, FiniteDuration, MILLISECONDS}
import scala.concurrent.{ExecutionContext, Future}

class TasksQueue private(maxParallelTasks: Int, queueCapacity: Int, maxWaitingTime: Duration, maxExecutionTime: Duration, verbose: Boolean)
                        (implicit context: ActorContext[Command], timer: TimerScheduler[Command], ec: ExecutionContext) extends AbstractBehavior[Command](context) {
  private val waiting = collection.mutable.LinkedHashMap.empty[Int, Task]
  private val executed = collection.mutable.HashMap.empty[Int, Executed]
  private var id = Int.MinValue

  private def nextId: Int = {
    id += 1
    id
  }

  private def execute(task: Task): Unit = {
    val id = nextId
    val runningTask = Executed(Future(task.launcher()).flatten, task.sender)
    executed.put(id, runningTask)
    Functor(maxExecutionTime).collect {
      case x: FiniteDuration => timer.startSingleTimer(ExecutionKey(id), ExecutionTimeout(id), x)
    }
    runningTask.task.onComplete(_ => context.self ! Finished(id))
  }

  @tailrec
  private def executeNextTask(): Unit = if (executed.size < maxParallelTasks && waiting.nonEmpty) {
    val (id, task) = waiting.head
    waiting.remove(id)
    timer.cancel(WaitingKey(id))
    execute(task)
    executeNextTask()
  }

  def onMessage(msg: Command): Behavior[Command] = msg match {
    case m@Task(_, sender) =>
      if (executed.size >= maxParallelTasks) {
        if (waiting.size >= queueCapacity) {
          sender ! StatusReply.error(MaxExecutingAndWaitingTasksReached)
        } else {
          val id = nextId
          waiting.put(id, m)
          Functor(maxWaitingTime).collect {
            case x: FiniteDuration => timer.startSingleTimer(WaitingKey(id), WaitingTimeout(id), x)
          }
        }
      } else {
        execute(m)
      }
      if (verbose) logger.info(s"TasksQueue ${executed.size} ${waiting.size}")
      this
    case WaitingTimeout(id) =>
      for (task <- waiting.get(id)) {
        task.sender ! StatusReply.error(WaitingTimeoutReached)
        waiting.remove(id)
        if (verbose) logger.info(s"TasksQueue Timeout RemoveFromWaitingQueue ${task.duration.pretty}")
      }
      this
    case ExecutionTimeout(id) =>
      for (task <- executed.get(id)) {
        task.sender ! StatusReply.error(ExecutionTimeoutReached)
        executed.remove(id)
        if (verbose) logger.info(s"TasksQueue Timeout RemoveFromExecutionQueue ${task.duration.pretty}")
      }
      this
    case Finished(id) =>
      for {
        task <- executed.get(id)
        result <- task.task.value
      } {
        task.sender ! result.fold(StatusReply.error, StatusReply.success)
        timer.cancel(ExecutionKey(id))
        executed.remove(id)
      }
      executeNextTask()
      this
  }
}

/**
  * Created by Vaclav Zeman on 27. 2. 2020.
  */
object TasksQueue {
  private val logger = Logger[TasksQueue]

  final case object MaxExecutingAndWaitingTasksReached extends ServiceUnavailable("Number of executing and waiting tasks was reached.")

  final case object WaitingTimeoutReached extends ServiceUnavailable("Task waiting timeout reached.")

  final case object ExecutionTimeoutReached extends ServiceUnavailable("Task execution timeout reached.")

  private final case class WaitingKey(key: Int)

  private final case class ExecutionKey(key: Int)

  private trait TimeMeasurable {
    val createdAt: Long = System.currentTimeMillis()

    def duration: FiniteDuration = Duration(System.currentTimeMillis() - createdAt, MILLISECONDS)
  }

  private final case class Executed(task: Future[Any], sender: ActorRef[StatusReply[Any]]) extends TimeMeasurable

  sealed trait Command

  private final case class Task(launcher: () => Future[Any], sender: ActorRef[StatusReply[Any]]) extends Command with TimeMeasurable

  private final case class WaitingTimeout(id: Int) extends Command

  private final case class ExecutionTimeout(id: Int) extends Command

  private final case class Finished(id: Int) extends Command

  def apply(maxParallelTasks: Int, queueCapacity: Int, maxWaitingTime: Duration, maxExecutionTime: Duration, verbose: Boolean = false)(implicit ec: ExecutionContext): Behavior[Command] = Behaviors.setup[Command] { implicit context =>
    Behaviors.withTimers { implicit timer =>
      new TasksQueue(maxParallelTasks, queueCapacity, maxWaitingTime, maxExecutionTime, verbose)
    }
  }

  def enqueue[T](task: () => Future[T])(implicit tasksQueue: ActorRef[Command], timeout: Timeout, system: ActorSystem[_]): Future[T] = tasksQueue.askWithStatus[T](x => Task(task, x.unsafeUpcast[StatusReply[Any]]))
}