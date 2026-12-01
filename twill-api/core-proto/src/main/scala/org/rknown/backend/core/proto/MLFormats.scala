package org.rknown.backend.core.proto

import com.google.protobuf.timestamp.Timestamp
import org.rknown.backend.core.models.TaskStatus
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ProtoConversions.{PimpedModelForProto, ProtoFormat}
import org.rknown.backend.core.protobuf
import org.rknown.backend.core.protobuf.models.ml.{Kg, TaskInfo, TaskLog}
import org.rknown.backend.core.protobuf.services.{DocToGraphResult, DocToGraphStatusReply}
import spray.json._

import java.time.Instant
import scala.util.Try

object MLFormats {

  implicit val taskLogProtoFormat: ProtoFormat[protobuf.models.ml.TaskLog, TaskStatus.TaskLog] = new ProtoFormat[protobuf.models.ml.TaskLog, TaskStatus.TaskLog] {
    def read(proto: TaskLog): TaskStatus.TaskLog = TaskStatus.TaskLog(proto.timestamp.map(_.fromProto[Instant]).getOrElse(deserializationError("Task log timestamp is not defined.")), proto.name, proto.msg)

    def write(model: TaskStatus.TaskLog): TaskLog = TaskLog(timestamp = Some(model.timestamp.toProto[Timestamp]), name = model.name, msg = model.msg)
  }

  implicit val docToGraphStatusProtoFormat: ProtoFormat[DocToGraphStatusReply, TaskStatus[DocToGraphResult, JsValue]] = new ProtoFormat[DocToGraphStatusReply, TaskStatus[DocToGraphResult, JsValue]] {
    def read(proto: DocToGraphStatusReply): TaskStatus[DocToGraphResult, JsValue] = {
      proto.taskInfo match {
        case Some(taskInfo) =>
          TaskStatus(
            taskInfo.startedAt.map(_.fromProto[Instant]).getOrElse(deserializationError("Task start timestamp is not defined.")),
            taskInfo.progress,
            taskInfo.logs.fromProto[Seq[TaskStatus.TaskLog]],
            taskInfo.partialResults.flatMap(x => Try(x.parseJson).toOption),
            proto.result.map(x => TaskStatus.Result(proto.finishedAt.map(_.fromProto[Instant]).getOrElse(deserializationError("Task finish timestamp is not defined.")), x))
          )
        case None => deserializationError("No task info found.")
      }
    }

    def write(model: TaskStatus[DocToGraphResult, JsValue]): DocToGraphStatusReply = DocToGraphStatusReply(
      taskInfo = Some(TaskInfo(startedAt = Some(model.startedAt.toProto[Timestamp]), progress = model.progress, logs = model.logs.toProto, partialResults = model.partialResults.map(_.compactPrint))),
      finishedAt = model.result.map(_.timestamp.toProto[Timestamp]),
      result = model.result.map(_.result)
    )
  }

}
