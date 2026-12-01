package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.attachmentNameRegexp
import org.rknown.backend.api.models.GraphChatStreamingItem
import org.rknown.backend.api.models.GraphChatStreamingItem.attachmentFormat
import org.rknown.backend.api.operations.{GraphChatSessionOps, GraphOps}
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.utils.CustomDirectives.completeWithFuture
import org.rknown.backend.api.utils.CustomMarshalling.jsonStreamingSupport
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.models.{Graph, GraphChatSession, Id, User}
import org.rknown.backend.core.node.formats.JsonFormats._

import scala.concurrent.ExecutionContext

/**
  * Created by Vaclav Zeman on 14. 11. 2017.
  */
class GraphChatService(implicit ec: ExecutionContext, graphToGraphOps: Graph => GraphOps, graphChatSessionToGraphChatSessionOps: GraphChatSession => GraphChatSessionOps) {

  val route: Route = namedPathPrefix("chat", "chat") {
    attributes[Graph, User].apply { (graph, user) =>
      pathEnd {
        put {
          attributes[User].apply { user =>
            user.mustBeEditor(graph) {
              entity(asSourceOf[GraphChatStreamingItem.Input]) { data =>
                complete(graph.createChatSession(data).map(_.asInstanceOf[GraphChatSession.Simple]))
              }
            }
          }
        } ~ get {
          parameter("limit".as[Int].?) { limit =>
            complete(graph.getChatSessions(limit.getOrElse(0)).map(_.map(_.asInstanceOf[GraphChatSession.Simple])))
          }
        }
      } ~ pathPrefix(JavaUUID.map(chatId => graph.getChatSession(Id.UUID(chatId)))) {
        exists { graphChatSession =>
          pathEnd {
            get {
              complete(graphChatSession.asInstanceOf[GraphChatSession.Simple])
            } ~ delete {
              user.mustBeEditor(graph) {
                completeWithFuture(graphChatSession.delete())
              }
            }
          } ~ path("qa") {
            get {
              complete(graphChatSession.getQas)
            } ~ put {
              user.mustBeEditor(graph) {
                parameter("after-index".as[Int].?) { afterIndex =>
                  entity(asSourceOf[GraphChatStreamingItem.QuestionAnswer]) { data =>
                    complete(graphChatSession.addQa(data, afterIndex).map(_.asInstanceOf[GraphChatSession.Simple]))
                  }
                }
              }
            } ~ delete {
              user.mustBeEditor(graph) {
                parameter("index".as[Int]) { index =>
                  complete(graphChatSession.removeQa(index).map(_.asInstanceOf[GraphChatSession.Simple]))
                }
              }
            }
          } ~ pathPrefix("attachment") {
            pathEnd {
              put {
                user.mustBeEditor(graph) {
                  entity(asSourceOf[GraphChatStreamingItem.InputOutput.Attachment]) { data =>
                    complete(graphChatSession.addAttachments(data).map(_.asInstanceOf[GraphChatSession.Simple]))
                  }
                }
              }
            } ~ path(attachmentNameRegexp) { realName =>
              delete {
                user.mustBeEditor(graph) {
                  complete(graphChatSession.removeAttachment(realName).map(_.asInstanceOf[GraphChatSession.Simple]))
                }
              }
            }
          }
        }
      }
    }
  }

}