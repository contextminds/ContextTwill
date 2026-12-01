package org.rknown.backend.core.models

import org.rknown.backend.core.models.TaskStatus.{Result, TaskLog}

import java.time.Instant

case class TaskStatus[T, P](startedAt: Instant,
                         progress: Double,
                         logs: Seq[TaskLog],
                         partialResults: Seq[P],
                         result: Option[Result[T]])

object TaskStatus {

  case class TaskLog(timestamp: Instant, name: String, msg: String)

  case class Result[T](timestamp: Instant, result: T)

}
