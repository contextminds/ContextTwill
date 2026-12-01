package org.rknown.backend.user.fulltext

import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.client.RequestBuilding
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.{HttpRequest, StatusCodes}
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshal
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.Conf
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.{Email, Graph, Id, User}
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.user.{ElasticSearchReader, ElasticSearchWriter}
import spray.json._

import java.io.File
import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps


/**
  * Created by Vaclav Zeman on 5. 12. 2018.
  */
object Fulltext {

  //private val requestQueue = QueueHttpRequest(Conf[String]("cm.fulltext-endpoint").value, QueueHttpRequest.AfterDroppedStrategy.Failed)

  val endpoint: String = Conf[String]("cm.fulltext-endpoint").value
  private val graphsIndexName = Conf[String]("cm.fulltext.graph-index-name").value
  private[user] val indexEndpoint: String = s"$endpoint/$graphsIndexName"

  private def graphSchema: JsValue = {
    val source = scala.io.Source.fromFile(Conf[File]("cm.fulltext.graph-index-schema").value, "UTF-8")
    try {
      source.mkString.parseJson
    } finally {
      source.close()
    }
  }

  def ensureIndex()(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext,
                    system: ActorSystem[_]): Future[NoData] = {
    def exists(): Future[Boolean] = requestor.request(RequestBuilding.Head(indexEndpoint)).flatMap { response =>
      response.discardEntityBytes()
      response.status match {
        case StatusCodes.OK => Future.successful(true)
        case StatusCodes.NotFound => Future.successful(false)
        case status => Future.failed(ServiceException("ES", status.value, s"OpenSearch $graphsIndexName index existence check failed."))
      }
    }

    exists().flatMap {
      case true => Future.successful(NoData)
      case false =>
        requestor.request(RequestBuilding.Put(indexEndpoint, graphSchema)).flatMap { response =>
          if (response.status.isSuccess()) {
            response.discardEntityBytes()
            Future.successful(NoData)
          } else {
            Unmarshal(response).to[JsValue].recover(_ => JsString(response.status.reason())).flatMap { body =>
              val failure = ServiceException("ES", response.status.value, s"OpenSearch $graphsIndexName index creation failed: ${body.prettyPrint}")
              val alreadyExists = body match {
                case obj: JsObject => obj.fields.get("error").exists {
                  case error: JsObject => error.fields.get("type").contains(JsString("resource_already_exists_exception"))
                  case _ => false
                }
                case _ => false
              }
              if (response.status == StatusCodes.BadRequest && alreadyExists) {
                exists().flatMap {
                  case true => Future.successful(NoData)
                  case false => Future.failed(failure)
                }
              } else Future.failed(failure)
            }
          }
        }
    }
  }

  private[user] def requestJson(request: HttpRequest)
                               (implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext,
                                system: ActorSystem[_]): Future[JsObject] =
    requestor.request(request).flatMap { response =>
      Unmarshal(response).to[JsValue].map { body =>
        if (!response.status.isSuccess())
          throw new IllegalStateException(s"OpenSearch request failed (${response.status}): ${body.compactPrint}")
        body.asJsObject
      }
    }

  private[user] def deleteByQuery(query: JsObject)
                                 (implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext,
                                  system: ActorSystem[_]): Future[Long] = {
    def deletedCount(body: JsObject): Long = body.fields("deleted") match {
      case JsNumber(value) => value.bigDecimal.longValueExact()
      case value => throw new IllegalStateException(s"Invalid OpenSearch deleted count: $value")
    }

    def attempt(retriesLeft: Int, alreadyDeleted: Long): Future[Long] =
      requestor.request(RequestBuilding.Post(s"$indexEndpoint/_delete_by_query?wait_for_completion=true",
        JsObject("query" -> query))).flatMap { response =>
        Unmarshal(response).to[JsValue].flatMap { value =>
          val body = value.asJsObject
          val hasVersionConflicts = body.fields.get("version_conflicts") match {
            case Some(JsNumber(count)) => count > 0
            case _ => false
          }
          val onlyVersionConflicts = body.fields.get("failures") match {
            case Some(JsArray(failures)) => failures.forall { failure =>
              failure.asJsObject.fields.get("cause").exists { cause =>
                cause.asJsObject.fields.get("type").contains(JsString("version_conflict_engine_exception"))
              }
            }
            case _ => false
          }
          val retryable = (response.status.isSuccess() || response.status == StatusCodes.Conflict) &&
            body.fields.get("timed_out").contains(JsBoolean(false)) && hasVersionConflicts && onlyVersionConflicts

          if (retryable && retriesLeft > 0) {
            // Earlier attempts may already have deleted some matching documents.
            val totalDeleted = alreadyDeleted + deletedCount(body)
            pekko.pattern.after(500 milliseconds)(attempt(retriesLeft - 1, totalDeleted))
          } else if (!response.status.isSuccess()) {
            Future.failed(new IllegalStateException(s"OpenSearch request failed (${response.status}): ${body.compactPrint}"))
          } else if (body.fields("timed_out") != JsBoolean(false) ||
            body.fields("version_conflicts") != JsNumber(0) || body.fields("failures") != JsArray() ||
            body.fields("total") != body.fields("deleted")) {
            Future.failed(new IllegalStateException(s"OpenSearch deletion was incomplete: ${body.compactPrint}"))
          } else {
            Future.successful(alreadyDeleted + deletedCount(body))
          }
        }
      }

    attempt(retriesLeft = 10, alreadyDeleted = 0L)
  }

  def query(string: String, size: Int, public: Boolean = true, user: Option[String] = None, workspaces: Seq[Id.Name] = Nil, folders: Seq[Id.Name] = Nil)
           (implicit requestor: ExclusiveRequestor[ElasticSearchReader], ec: ExecutionContext, system: ActorSystem[_]): Future[IndexedSeq[Graph.Fulltext]] = {
    //logical OR, one of Public, I am owner, I am viewer, I am admin of workspace, It is included in folder which I can read
    if (public || user.isDefined || workspaces.nonEmpty || folders.nonEmpty) {
      val filter = List(
        if (public) Some(JsObject("term" -> JsObject("private" -> JsBoolean(false)))) else None,
        user.map(x => JsObject("term" -> JsObject("viewers" -> x.toJson))),
        user.map(x => JsObject("term" -> JsObject("owner" -> x.toJson))),
        if (workspaces.isEmpty) None else Some(JsObject("terms" -> JsObject("workspace" -> workspaces.map(_.name).toJson))),
        if (folders.isEmpty) None else Some(JsObject("terms" -> JsObject("folders" -> folders.map(_.name).toJson)))
      ).flatten
      val matching = List(
        "filter" -> JsObject("bool" -> JsObject(
          "should" -> filter.toJson
        )),
        "should" -> JsArray(
          JsObject("match" -> JsObject("name" -> JsObject("query" -> string.toJson, "boost" -> 5.toJson, "operator" -> "or".toJson))),
          JsObject("match" -> JsObject("comment" -> JsObject("query" -> string.toJson, "operator" -> "or".toJson))),
          JsObject("match" -> JsObject("tags" -> JsObject("query" -> string.toJson, "boost" -> 2.toJson, "operator" -> "or".toJson)))
        ),
        "minimum_should_match" -> 1.toJson
      )
      val data = JsObject(
        "size" -> size.toJson,
        "query" -> JsObject(
          "bool" -> JsObject(matching: _*)
        )
      )
      //    println(s"$endpoint/$graphsIndexName/_search?filter_path=hits.hits._id,hits.hits._score,hits.hits._source&_source=name,comment,tags")
      //    println(data.prettyPrint)
      requestor.request(RequestBuilding.Post(s"$indexEndpoint/_search?filter_path=hits.hits._id,hits.hits._score,hits.hits._source&_source=name,comment,tags", data)).flatMap(Unmarshal(_).to[IndexedSeq[Graph.Fulltext]])
    } else {
      Future.successful(IndexedSeq.empty)
    }
  }

  def delete(graph: Id.Name)(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    requestor.request(RequestBuilding.Delete(s"$indexEndpoint/_doc/${graph.name}")).flatMap { x =>
      val res = if (x.status.isSuccess() || x.status.intValue() == 404) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("deleted: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  def insert(user: User, graph: Graph, folders: Iterable[Id.Name])(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    graph.futureId1.flatMap { idName =>
      requestor.request(RequestBuilding.Put(s"$indexEndpoint/_doc/${idName.name}", JsObject(
        "name" -> graph.name.toJson,
        "comment" -> graph.comment.toJson,
        "tags" -> graph.tags.toJson,
        "private" -> graph.isPrivate.toJson,
        "owner" -> user.email.toJson,
        "viewers" -> List.empty[String].toJson,
        "workspace" -> graph.workspace.flatMap(_.extract[Id.Name]).map(_.name).toJson,
        "folders" -> folders.view.map(_.name).asInstanceOf[Iterable[String]].toJson
      ))).flatMap { x =>
        val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
        //println("added: " + Unmarshal(x).to[JsValue])
        x.discardEntityBytes()
        res
      }
    }
  }

  def updateGraph(graphId: Id.Name, name: Option[String], comment: Option[String], isPrivate: Option[Boolean], viewers: Option[Set[Email]], tags: Option[Set[String]])
                 (implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    if (name.isEmpty && comment.isEmpty && isPrivate.isEmpty && viewers.isEmpty && tags.isEmpty) {
      Future.successful(NoData)
    } else {
      val entity = JsObject("doc" -> JsObject(List(
        name.map("name" -> _.toJson).toList,
        comment.map("comment" -> _.toJson).toList,
        isPrivate.map("private" -> _.toJson).toList,
        viewers.map(x => "viewers" -> x.toJson).toList,
        tags.map(x => "tags" -> x.toJson).toList
      ).flatten: _*))
      requestor.request(RequestBuilding.Post(s"$indexEndpoint/_update/${graphId.name}", entity)).flatMap { x =>
        val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
        //println("added: " + Unmarshal(x).to[JsValue])
        x.discardEntityBytes()
        res
      }
    }
  }

  def transferOwnership(graphId: Id.Name, user: User)(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    val entity = JsObject("doc" -> JsObject("owner" -> user.email.toJson))
    requestor.request(RequestBuilding.Post(s"$indexEndpoint/_update/${graphId.name}", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  /*def addGraphTag(graphId: Id.Name, tag: String): Future[NoData] = {
    val entity = JsObject("script" -> JsObject(
      "source" -> "if (!ctx._source.tags.contains(params.ntag)) { ctx._source.tags.add(params.ntag) }".toJson,
      "lang" -> "painless".toJson,
      "params" -> JsObject("ntag" -> tag.toJson)
    ))
    requestQueue.request(RequestBuilding.Post(s"/$graphsIndexName/_doc/" + graphId.name + "/_update", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  def removeGraphTag(graphId: Id.Name, tag: String): Future[NoData] = {
    val entity = JsObject("script" -> JsObject(
      "source" -> "if (ctx._source.tags.contains(params.rtag)) { ctx._source.tags.remove(ctx._source.tags.indexOf(params.rtag)) }".toJson,
      "lang" -> "painless".toJson,
      "params" -> JsObject("rtag" -> tag.toJson)
    ))
    requestQueue.request(RequestBuilding.Post(s"/$graphsIndexName/_doc/" + graphId.name + "/_update", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }*/

  def addGraphToFolder(graphId: Id.Name, folder: Id.Name)(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    val entity = JsObject("script" -> JsObject(
      "source" -> "if (!ctx._source.folders.contains(params.ntag)) { ctx._source.folders.add(params.ntag) }".toJson,
      "lang" -> "painless".toJson,
      "params" -> JsObject("ntag" -> folder.name.toJson)
    ))
    requestor.request(RequestBuilding.Post(s"$indexEndpoint/_update/${graphId.name}", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  def removeGraphFromFolder(graphId: Id.Name, folder: Id.Name)(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    val entity = JsObject("script" -> JsObject(
      "source" -> "if (ctx._source.folders.contains(params.rtag)) { ctx._source.folders.remove(ctx._source.folders.indexOf(params.rtag)) }".toJson,
      "lang" -> "painless".toJson,
      "params" -> JsObject("rtag" -> folder.name.toJson)
    ))
    requestor.request(RequestBuilding.Post(s"$indexEndpoint/_update/${graphId.name}", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  /*def removeGraphFromWorkspace(graphId: Id.Name): Future[NoData] = {
    val entity = JsObject("doc" -> JsObject("workspace" -> JsNull, "folders" -> List.empty[String].toJson))
    requestQueue.request(RequestBuilding.Post(s"/$graphsIndexName/_doc/" + graphId.name + "/_update", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }*/

  def removeAllGraphsFromFolder(folder: Id.Name, attempts: Int = 10)(implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext, system: ActorSystem[_]): Future[NoData] = {
    val entity = JsObject(
      "script" -> JsObject(
        "source" -> "if (ctx._source.folders.contains(params.rtag)) { ctx._source.folders.remove(ctx._source.folders.indexOf(params.rtag)) }".toJson,
        "lang" -> "painless".toJson,
        "params" -> JsObject("rtag" -> folder.name.toJson)
      ),
      "query" -> JsObject("term" -> JsObject("folders" -> folder.name.toJson))
    )
    requestor.request(RequestBuilding.Post(s"$indexEndpoint/_update_by_query", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) {
        Future.successful(NoData)
      } else if (x.status == StatusCodes.Conflict && attempts > 0) {
        pekko.pattern.after(200 milliseconds)(removeAllGraphsFromFolder(folder, attempts - 1))
      } else {
        Future.failed(new NoSuchElementException)
      }
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }

  def deleteAllGraphsFromWorkspace(workspace: Id.Name)
                                  (implicit requestor: ExclusiveRequestor[ElasticSearchWriter], ec: ExecutionContext,
                                   system: ActorSystem[_]): Future[NoData] =
    deleteByQuery(JsObject("term" -> JsObject("workspace" -> workspace.name.toJson))).map(_ => NoData)

  /*def updateGraphTags(graphId: Id.Name, tags: Seq[String]): Future[NoData] = {
    val entity = JsObject("doc" -> JsObject("tags" -> tags.toJson))
    requestQueue.request(RequestBuilding.Post("/graphs/_doc/" + graphId.name + "/_update", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }*/

  /*def updateGraphOrganizationTags(graphId: Id.Name, tags: Seq[Id.Name]): Future[NoData] = {
    val entity = JsObject("doc" -> JsObject("orgTags" -> tags.map(_.name).toJson))
    requestQueue.request(RequestBuilding.Post("/graphs/_doc/" + graphId.name + "/_update", entity)).flatMap { x =>
      val res = if (x.status.isSuccess()) Future.successful(NoData) else Future.failed(new NoSuchElementException)
      //println("added: " + Unmarshal(x).to[JsValue])
      x.discardEntityBytes()
      res
    }
  }*/

}
