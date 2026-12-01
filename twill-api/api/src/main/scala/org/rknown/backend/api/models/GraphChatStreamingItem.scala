package org.rknown.backend.api.models

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Flow
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.utils.CustomMarshalling.jsonStreamingSupport
import org.rknown.backend.core.http.formats.NoReader
import org.rknown.backend.core.models.GraphChatSession
import org.rknown.backend.core.models.GraphChatSession.Summary
import org.rknown.backend.core.node.formats.JsonFormats.{graphChatSessionAnswerFormat, graphChatSessionQuestionFormat, graphChatSessionSummaryFormat}
import spray.json.DefaultJsonProtocol.StringJsonFormat
import spray.json._
import DefaultJsonProtocol._
import org.rknown.backend.api.attachmentNameRegexp

import java.time.Instant
import scala.util.Try

sealed trait GraphChatStreamingItem

object GraphChatStreamingItem {

  sealed trait Input extends GraphChatStreamingItem

  sealed trait Output extends GraphChatStreamingItem

  sealed trait QuestionAnswer extends Input

  object Input {
    case class Header(summary: GraphChatSession.Summary) extends Input

    case class Question(text: String, displayedText: String) extends QuestionAnswer

    case class Answer(text: String) extends QuestionAnswer
  }

  object Output {
    case class Question(question: GraphChatSession.Question) extends Output

    case class Answer(answer: GraphChatSession.Answer) extends Output
  }

  object InputOutput {
    case class Context(uri: String) extends Input with Output

    case class Attachment(realName: String, name: String) extends Input with Output
  }

  implicit val attachmentFormat: RootJsonFormat[InputOutput.Attachment] = {
    val format = jsonFormat2(InputOutput.Attachment)
    new RootJsonFormat[InputOutput.Attachment] {
      def read(json: JsValue): InputOutput.Attachment = {
        val x = format.read(json)
        if (attachmentNameRegexp.matches(x.realName)) {
          x
        } else {
          deserializationError("Invalid input format for graph chat streaming attachment item.")
        }
      }

      def write(obj: InputOutput.Attachment): JsValue = format.write(obj)
    }
  }

  private implicit val inputQuestionFormat: RootJsonFormat[Input.Question] = jsonFormat2(Input.Question)

  implicit val questionsAnswerFormat: RootJsonFormat[QuestionAnswer] = new RootJsonFormat[QuestionAnswer] {
    def read(json: JsValue): QuestionAnswer = {
      val obj = json.asJsObject
        obj.fields.get("question").map(x => x.convertTo[Input.Question])
        .orElse(obj.fields.get("answer").map(x => Input.Answer(x.convertTo[String])))
        .getOrElse(deserializationError("Invalid input format for graph chat streaming item."))
    }

    def write(obj: QuestionAnswer): JsValue = obj match {
      case Input.Question(q, dq) => GraphChatSession.Question(q, dq, Instant.now()).toJson
      case Input.Answer(a) => GraphChatSession.Answer(a, Instant.now()).toJson
    }
  }

  implicit val contextFormat: RootJsonFormat[InputOutput.Context] = new RootJsonFormat[InputOutput.Context] {
    def read(json: JsValue): InputOutput.Context = {
      val obj = json.asJsObject
      obj.fields.get("context")
        .map(x => InputOutput.Context(x.convertTo[String]))
        .getOrElse(deserializationError("Invalid input format for graph chat streaming context item."))
    }

    def write(obj: InputOutput.Context): JsValue = JsObject("context" -> JsString(obj.uri))
  }

  implicit val inputFormat: RootJsonFormat[Input] = new RootJsonFormat[Input] {
    def read(json: JsValue): Input = {
      val obj = json.asJsObject
      obj.fields.get("header").map(x => Input.Header(x.convertTo[Summary]))
        .orElse(Try(obj.convertTo[InputOutput.Context]).toOption)
        .orElse(obj.fields.get("attachment").flatMap(obj => Try(obj.convertTo[InputOutput.Attachment]).toOption))
        .getOrElse(obj.convertTo[QuestionAnswer])
    }

    def write(obj: Input): JsValue = obj match {
      case qa: QuestionAnswer => qa.toJson
      case context: InputOutput.Context => context.toJson
      case Input.Header(summary) => summary.toJson
      case attachment: InputOutput.Attachment => attachment.toJson
    }
  }

  implicit val outputFormat: RootJsonFormat[Output] = new RootJsonFormat[Output] with NoReader[Output] {
    def write(obj: Output): JsValue = obj match {
      case Output.Question(question) => JsObject("question" -> question.toJson)
      case Output.Answer(answer) => JsObject("answer" -> answer.toJson)
      case InputOutput.Context(uri) => JsObject("context" -> uri.toJson)
      case att: InputOutput.Attachment => JsObject("attachment" -> att.toJson)
    }
  }

  val FromInputToJsonFlow: Flow[Input, ByteString, NotUsed] = Flow[Input]
    .map(x => ByteString.fromString(x.toJson.compactPrint))
    .via(jsonStreamingSupport.framingRenderer)

  val FromJsonToContextFlow: Flow[ByteString, InputOutput.Context, NotUsed] = Flow[ByteString]
    .via(jsonStreamingSupport.framingDecoder)
    .map(x => x.utf8String.parseJson.convertTo[InputOutput.Context])

  val FromJsonToQuestionAnswerFlow: Flow[ByteString, Output, NotUsed] = Flow[ByteString]
    .via(jsonStreamingSupport.framingDecoder)
    .statefulMap(() => true)((isQuestion, x) => {
      val json = x.utf8String.parseJson
      val obj = if (isQuestion) Output.Question(json.convertTo[GraphChatSession.Question]) else Output.Answer(json.convertTo[GraphChatSession.Answer])
      !isQuestion -> obj
    }, _ => None)

}
