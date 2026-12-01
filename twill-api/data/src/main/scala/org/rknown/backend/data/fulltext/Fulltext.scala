package org.rknown.backend.data.fulltext

import com.google.protobuf.timestamp.Timestamp
import com.typesafe.scalalogging.Logger
import org.apache.pekko
import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.http.scaladsl.client.RequestBuilding
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.StatusCodes
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshal
import org.apache.pekko.stream.scaladsl.{Flow, Keep, Sink, Source}
import org.apache.pekko.stream.{Materializer, scaladsl}
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.http.marshaller.NDJsonMarshaller._
import org.rknown.backend.core.models.Path.RelatedTag
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data._
import org.rknown.backend.core.pekko.ToUntyped
import org.rknown.backend.core.pekko.actor.BulkRequestor
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.DataFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.protobuf.services.{DataUpdateResourceRequest, UpdateResourceRequest}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.core.util.MapOps.PimpedMap
import org.rknown.backend.core.{Conf, models}
import org.rknown.backend.data.fulltext.CompanionFulltextRelatedTag._
import org.rknown.backend.data.ml.MLService
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.index.ResourceIndex
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository
import org.rknown.backend.data.{ElasticSearchReader, ElasticSearchWriter}
import spray.json.DefaultJsonProtocol._
import spray.json._
import org.rknown.backend.core.models.data.TripleOps._
import org.rknown.backend.data.repository.ImmutableModelOps.PimpedImmutableModel

import java.io.File
import java.time.Instant
import scala.collection.View
import scala.concurrent.duration.{DurationInt, DurationLong, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 5. 12. 2018.
  */
sealed trait Fulltext {

  //def complete: Future[Done]

  def query(string: String, user: User, isAnd: Boolean, offset: Int, size: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy])(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[(Int, IndexedSeq[models.FulltextResultItem])]

  def relatedTagsQuery(string: String, user: User, isAnd: Boolean, size: Int, scopes: Set[LocalScope], stags: Set[Tag.Semantic], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions)(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[IndexedSeq[RelatedTag]]

  def updateGraph(graphItem: GraphItem): Future[NoData]

  def deleteFolder(folder: Id.Name, workspace: Id.Name): Future[NoData]

  def deleteWorkspace(workspace: Id.Name): Future[NoData]

  def delete(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_]

  def save(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_]

  def flush(): Unit

  def clearLabels(): Future[NoData]

  def clearEmbeddings(): Future[NoData]

}

object Fulltext {

  private val labelsIndexName: String = Conf[String]("cm.fulltext.labels-index-name").value
  private val embeddingsIndexName: String = Conf[String]("cm.fulltext.embeddings-index-name").value

  private val logger = Logger[Fulltext]

  private type BulkData = (JsObject, Option[JsObject])

  private def labelsSchema: JsValue = {
    val source = scala.io.Source.fromFile(Conf[File]("cm.fulltext.labels-index-schema").value, "UTF-8")
    try {
      source.mkString.parseJson
    } finally {
      source.close()
    }
  }

  private def embeddingsSchema: JsValue = {
    val source = scala.io.Source.fromFile(Conf[File]("cm.fulltext.embeddings-index-schema").value, "UTF-8")
    try {
      source.mkString.parseJson
    } finally {
      source.close()
    }
  }

  private def indexExists(indexName: String, requestor: ExclusiveRequestor[ElasticSearchWriter])
                         (implicit ec: ExecutionContext, mat: Materializer): Future[Boolean] = {
    requestor.request(RequestBuilding.Head(s"/$indexName")).flatMap { response =>
      response.discardEntityBytes()
      response.status match {
        case StatusCodes.OK => Future.successful(true)
        case StatusCodes.NotFound => Future.successful(false)
        case status => Future.failed(ServiceException("ES", status.value, s"OpenSearch $indexName index existence check failed."))
      }
    }
  }

  private def createIndex(indexName: String, schema: => JsValue, requestor: ExclusiveRequestor[ElasticSearchWriter])
                         (implicit ec: ExecutionContext, mat: Materializer): Future[NoData] = {
    requestor.request(RequestBuilding.Put(s"/$indexName", schema)).flatMap { response =>
      if (response.status.isSuccess()) {
        response.discardEntityBytes()
        Future.successful(NoData)
      } else {
        Unmarshal(response).to[JsValue].recover(_ => JsString(response.status.reason())).flatMap { body =>
          val failure = ServiceException("ES", response.status.value, s"OpenSearch $indexName index creation failed: ${body.prettyPrint}")
          val alreadyExists = body match {
            case obj: JsObject => obj.fields.get("error").exists {
              case error: JsObject => error.fields.get("type").contains(JsString("resource_already_exists_exception"))
              case _ => false
            }
            case _ => false
          }
          if (response.status == StatusCodes.BadRequest && alreadyExists) {
            indexExists(indexName, requestor).flatMap {
              case true => Future.successful(NoData)
              case false => Future.failed(failure)
            }
          } else Future.failed(failure)
        }
      }
    }
  }

  def ensureIndexes(requestor: ExclusiveRequestor[ElasticSearchWriter])
                   (implicit ec: ExecutionContext, mat: Materializer): Future[NoData] = {
    def ensureIndex(indexName: String, schema: => JsValue): Future[NoData] = {
      indexExists(indexName, requestor).flatMap {
        case true => Future.successful(NoData)
        case false => createIndex(indexName, schema, requestor)
      }
    }

    ensureIndex(labelsIndexName, labelsSchema).flatMap(_ => ensureIndex(embeddingsIndexName, embeddingsSchema))
  }

  def bulkRequestor(elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter])(implicit ec: ExecutionContext, mat: Materializer): Behavior[BulkRequestor.Command[BulkData]] = BulkRequestor[BulkData](
    Conf[FiniteDuration]("cm.fulltext.bulk-timeout").value,
    Conf[Int]("cm.fulltext.bulk-capacity").value
  ) { x =>
//        println("/_bulk")
//        x.view.flatMap(x => Iterator(Some(x._1), x._2).flatten).map(_.compactPrint).foreach(println)
    elasticSearchWriter.request(RequestBuilding.Post(
      "/_bulk",
      x.view.flatMap(x => Iterator(Some(x._1), x._2).flatten)
    )).logFailed().tap { x =>
      val status = x.status
      //Unmarshal(x.entity).to[String].foreach(println)
      x.discardEntityBytes()
      if (status.isFailure()) {
        logger.error(s"Bulk request to elasticsearch failed: $x")
      }
    }
  }

  object NoFulltext extends Fulltext {
    //def complete: Future[Done] = Future.successful(Done)

    def query(string: String, user: User, isAnd: Boolean, offset: Int, size: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy])(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[(Int, IndexedSeq[models.FulltextResultItem])] = Future.failed(new NoSuchElementException)

    def relatedTagsQuery(string: String, user: User, isAnd: Boolean, size: Int, scopes: Set[LocalScope], stags: Set[Tag.Semantic], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions)(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[IndexedSeq[RelatedTag]] = Future.failed(new NoSuchElementException)

    def updateGraph(graphItem: GraphItem): Future[NoData] = Future.successful(NoData)

    def deleteFolder(folder: Id.Name, workspace: Id.Name): Future[NoData] = Future.successful(NoData)

    def deleteWorkspace(workspace: Id.Name): Future[NoData] = Future.successful(NoData)

    def delete(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_] = Future.successful(())

    def save(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_] = Future.successful(())

    def clearLabels(): Future[NoData] = Future.successful(NoData)

    def clearEmbeddings(): Future[NoData] = Future.successful(NoData)

    def flush(): Unit = {}
  }

  /*object ESFulltext {
    //only for tests
    private var fulltext: Option[ESFulltext] = None

    def getFulltext: Option[ESFulltext] = fulltext

    /*
  Only for tests finishing
   */
    def complete: Future[Done] = fulltext.map(_.requestQueue.complete).getOrElse(Future.successful(Done))
  }*/

  class ESFulltext(elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter],
                   _bulkRequestor: ActorRef[BulkRequestor.Command[BulkData]])
                  (implicit system: ActorSystem[_], ec: ExecutionContext, resourceIndex: ResourceIndex, ml: MLService) extends Fulltext with ToUntyped {

    //private val requestQueue = QueueHttpRequest(Conf[String]("cm.fulltext-endpoint").value, QueueHttpRequest.AfterDroppedStrategy.Failed)
    //ESFulltext.fulltext = Some(this)

    /*
    Only for tests finishing
     */
    //def complete: Future[Done] = requestQueue.complete

    private def resourceId(resource: TripleItem.PrefixedUri) = if (resource.prefix.prefix == "") resource.toLongUri.encoded.toString else resource.encoded.toString

    def flush(): Unit = {
      _bulkRequestor ! BulkRequestor.Perform
    }

    def withMl(ml: MLService): ESFulltext = new ESFulltext(elasticSearchWriter, _bulkRequestor)(system, ec, resourceIndex, ml)

    private def createTagsFilter(semanticTags: Set[Tag], userTags: Set[Tag]) = {
      val semanticTagsFilter = if (semanticTags.isEmpty) None else Some(
        JsObject("terms" -> JsObject("stags" -> semanticTags.view.map(_.name).asInstanceOf[Iterable[String]].toJson))
      )
      val userTagsFilter = if (userTags.isEmpty) None else Some(
        JsObject("terms" -> JsObject("tags" -> userTags.view.map(_.name).asInstanceOf[Iterable[String]].toJson))
      )
      List(semanticTagsFilter, userTagsFilter).flatten
    }

    private def createTimestampFilter(timestampFilter: Set[TimestampFilter]) = {
      val lt = timestampFilter.find(_.comparisonType == TimestampFilter.Type.LT).map(x => "lt" -> x.timestamp.toEpochMilli.toJson)
      val gt = timestampFilter.find(_.comparisonType == TimestampFilter.Type.GT).map(x => "gt" -> x.timestamp.toEpochMilli.toJson)
      val cond = List(lt, gt).flatten
      if (cond.isEmpty)
        None
      else
        Some(JsObject("range" -> JsObject("modified" -> JsObject(cond: _*))))
    }

    private def createStatusFilter(statusFilter: StatusFilter) = {
      val must = statusFilter.groups.iterator.map { case (group, cond) =>
        val (pos, neg) = cond.view.map {
          case StatusFilter.HasGroup(inc) => group -> inc
          case StatusFilter.HasValue(value, inc) => s"$group:$value" -> inc
        }.partition(_._2)
        val posF = pos.map(_._1).toList
        val negF = neg.map(_._1).toList
        if (posF.nonEmpty && negF.nonEmpty) {
          JsObject("bool" -> JsObject("should" -> JsArray(
            JsObject("terms" -> JsObject("status" -> posF.toJson)),
            JsObject("bool" -> JsObject("must_not" -> JsObject("terms" -> JsObject("status" -> negF.toJson))))
          ), "minimum_should_match" -> JsNumber(1)))
        } else if (negF.nonEmpty) {
          JsObject("bool" -> JsObject("must_not" -> JsObject("terms" -> JsObject("status" -> negF.toJson))))
        } else {
          JsObject("terms" -> JsObject("status" -> posF.toJson))
        }
      }.toList
      if (must.isEmpty)
        None
      else
        Some(JsObject("bool" -> JsObject("filter" -> JsArray(must: _*))))
    }

    private def createQueryJson(string: String, user: User, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, isAnd: Boolean): (JsObject, Boolean) = {
      val workspaces = scopes.collect {
        case Scope.Workspace(workspace) if permissions.workspaces.get(workspace).exists(_.role >= Role.Admin) => workspace
      }
      val folders = scopes.collect {
        case Scope.Workspace(workspace) => permissions.workspaces.get(workspace).iterator.flatMap(_.folders.keysIterator)
      }.flatten
      val foldersWithWorkspace = scopes.collect {
        case f@Scope.Folder(workspace, folder) if permissions.workspaces.get(workspace).exists(x => x.role >= Role.Admin || x.folders.contains(folder)) => f
      }
      val filter = List(
        if (scopes(Scope.Public)) Some(JsObject("term" -> JsObject("private" -> JsBoolean(false)))) else None,
        if (scopes(Scope.User)) user.optId1.map(name => JsObject("term" -> JsObject("owners" -> name.name.toJson))) else None,
        if (scopes(Scope.User)) Some(JsObject("term" -> JsObject("viewers" -> user.email.email.toJson))) else None,
        if (workspaces.isEmpty) None else Some(JsObject("terms" -> JsObject("workspaces" -> workspaces.map(_.name).toJson))),
        if (folders.isEmpty) None else Some(JsObject("terms" -> JsObject("folders" -> folders.map(_.name).toJson)))
      ).flatten ::: foldersWithWorkspace.iterator.map(folder => JsObject("bool" -> JsObject("filter" -> JsArray(
        JsObject("term" -> JsObject("folders" -> folder.id.name.toJson)),
        JsObject("term" -> JsObject("workspaces" -> folder.workspace.name.toJson))
      )))).toList
      val queryMatch = if (string.isEmpty) None else Some(JsObject(
        "query_string" -> JsObject(
          "query" -> (if (isAnd) string.split(' ').iterator.map(_.trim).filter(_.nonEmpty).mkString(" AND ") else string).toJson,
          "fields" -> JsArray("label^2".toJson, "labelWords^3".toJson, "labelExact^10".toJson, "description".toJson)
        )
      ))
      val tagsFilter = {
        val (semanticTags, userTags) = tags.partition(_.isInstanceOf[Tag.Semantic])
        val (semanticNotTags, userNotTags) = notTags.partition(_.isInstanceOf[Tag.Semantic])
        createTimestampFilter(timestampFilter)
        val tagFilters = View(createTagsFilter(semanticTags, userTags), createTimestampFilter(timestampFilter).toList, createStatusFilter(statusFilter).toList).flatten.toList
        val notTagFilters = createTagsFilter(semanticNotTags, userNotTags)
        List(
          if (tagFilters.isEmpty) None else Some("filter" -> JsArray(tagFilters: _*)),
          if (notTagFilters.isEmpty) None else Some("must_not" -> JsArray(notTagFilters: _*))
        ).flatten
      }
      val queryContent = if (filter.nonEmpty) {
        JsObject(
          "bool" -> JsObject(List(
            Some("filter" -> JsObject("bool" -> JsObject(List(
              "should" -> filter.toJson,
              "minimum_should_match" -> JsNumber(1)
            ) ::: tagsFilter: _*))),
            queryMatch.map("must" -> _)
          ).flatten: _*)
        )
      } else {
        JsObject(
          "bool" -> JsObject(queryMatch.map("must" -> _).toList ::: tagsFilter: _*)
        )
      }
      queryContent -> filter.nonEmpty
    }

    //    def queryContentStyles()(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[IndexedSeq[models.]]
    //
    def query(string: String, user: User, isAnd: Boolean, offset: Int, size: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy])(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[(Int, IndexedSeq[models.FulltextResultItem])] = {
      val (queryContent, hasFilter) = createQueryJson(string, user, scopes, tags, notTags, timestampFilter, statusFilter, permissions, isAnd)
      val sorting = if (sort.isEmpty || (sort.size == 1 && sort.head.`type` == FulltextSortBy.Type.SCORE && sort.head.desc)) Nil else List("sort" -> JsArray(
        sort.iterator.map { x =>
          val fieldName = x.`type` match {
            case FulltextSortBy.Type.SCORE => "_score"
            case FulltextSortBy.Type.RELEVANCE => "relevance"
            case FulltextSortBy.Type.CREATED => "created"
            case FulltextSortBy.Type.MODIFIED => "modified"
          }
          JsObject(fieldName -> JsObject("order" -> JsString(if (x.desc) "desc" else "asc")))
        }.toVector
      ))
      val data = JsObject(List(
        "from" -> offset.toJson,
        "size" -> size.toJson,
        "query" -> queryContent
      ) ::: sorting: _*)
      if (!hasFilter && scopes.nonEmpty) {
        Future.successful(0 -> Vector.empty)
      } else {
        val jsonReader = new CompanionFulltextResultItem.JsonReaders(user, scopes.asInstanceOf[Set[Scope]], permissions)
        import jsonReader._
//                println(s"/$labelsIndexName/_search?filter_path=hits.hits._id,hits.hits._score,hits.total,hits.hits._index,hits.hits._source.folders,hits.hits._source.owners,hits.hits._source.viewers,hits.hits._source.workspaces,hits.hits._source.private,hits.hits._source.labelMain,hits.hits._source.tags,hits.hits._source.stags,hits.hits._source.relevance")
//                println(data.prettyPrint)
        elasticSearchReader.request(RequestBuilding.Post(s"/$labelsIndexName/_search?filter_path=hits.hits._id,hits.hits._score,hits.total,hits.hits._index,hits.hits._source.folders,hits.hits._source.owners,hits.hits._source.viewers,hits.hits._source.workspaces,hits.hits._source.private,hits.hits._source.labelMain,hits.hits._source.tags,hits.hits._source.stags,hits.hits._source.relevance", data)).flatMap(Unmarshal(_).to[(Int, IndexedSeq[models.FulltextResultItem])])
      }
    }

    def relatedTagsQuery(string: String, user: User, isAnd: Boolean, size: Int, scopes: Set[LocalScope], stags: Set[Tag.Semantic], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions)(implicit elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): Future[IndexedSeq[RelatedTag]] = {
      val (queryContent, _) = createQueryJson(string, user, scopes, stags.asInstanceOf[Set[Tag]], Set.empty, timestampFilter, statusFilter, permissions, isAnd)
      val data = JsObject(
        "query" -> queryContent,
        "size" -> JsNumber(size),
        "aggs" -> JsObject("tags" -> JsObject("terms" -> JsObject("field" -> JsString("tags"), "size" -> JsNumber(size))))
      )
      elasticSearchReader.request(RequestBuilding.Post(s"/$labelsIndexName/_search?filter_path=aggregations.tags.buckets", data)).flatMap(Unmarshal(_).to[IndexedSeq[RelatedTag]])
    }
    /*private def get(resource: TripleItem.PrefixedUri) = {
          requestQueue.request(RequestBuilding.Get(s"/$labelsIndexName/_doc/" + resource.encoded.toString))
            .flatMap(Unmarshal(_).to[JsValue].map(_.toSelector))
        }*/

    private def clearIndex(indexName: String, schema: JsValue): Future[NoData] = {
      elasticSearchWriter.request(RequestBuilding.Delete(s"/$indexName")).flatMap { x =>
        if (x.status.isSuccess() || x.status.intValue() == 404) {
          x.discardEntityBytes()
          Future.successful(NoData)
        } else {
          Unmarshal(x).to[JsValue].recover(_ => JsString(x.status.reason())).flatMap(data => Future.failed(ServiceException("ES", x.status.value, s"ES $indexName index delete failed: ${data.prettyPrint}")))
        }
      }.flatMap { _ =>
        createIndex(indexName, schema, elasticSearchWriter)
      }
    }

    def clearLabels(): Future[NoData] = {
      clearIndex(labelsIndexName, labelsSchema)
    }

    def clearEmbeddings(): Future[NoData] = {
      clearIndex(embeddingsIndexName, embeddingsSchema)
    }

    def updateGraph(graphItem: GraphItem): Future[NoData] = {
      PersistentGraphRepository.getModel(graphItem) match {
        case Some(data) => save(data.triplesIterable.objectResources, forced = true).map(_ => NoData)
        case None => Future.successful(NoData)
      }
    }

    private def updateByQuery(query: JsObject, attempts: Int = 20): Future[NoData] = {
      elasticSearchWriter.request(RequestBuilding.Post(s"/$labelsIndexName/_update_by_query", query)).flatMap { x =>
        if (x.status.isSuccess()) {
          x.discardEntityBytes()
          Future.successful(NoData)
        } else if (x.status == StatusCodes.Conflict && attempts > 0) {
          x.discardEntityBytes()
          val timeDelta = math.round((1.0 / attempts) * 1000).milliseconds
          pekko.pattern.after(200.milliseconds + timeDelta)(updateByQuery(query, attempts - 1))
        } else {
          Unmarshal(x).to[String].flatMap(x => Future.failed(new NoSuchElementException(x)))
        }
        //Unmarshal(x).to[JsValue].foreach(x => println("added: " + x.prettyPrint))
      }
    }

    def deleteFolder(folder: Id.Name, workspace: Id.Name): Future[NoData] = {
      val entity = JsObject(
        "script" -> JsObject(
          "source" -> "if (ctx._source.folders.contains(params.rtag)) { ctx._source.folders.remove(ctx._source.folders.indexOf(params.rtag)) }".toJson,
          "lang" -> "painless".toJson,
          "params" -> JsObject("rtag" -> folder.name.toJson)
        ),
        "query" -> JsObject("term" -> JsObject("folders" -> folder.name.toJson))
      )
      updateByQuery(entity).zip(ml.deleteFolder(workspace, folder)).map(_ => NoData)
    }

    def deleteWorkspace(workspace: Id.Name): Future[NoData] = {
      val entity = JsObject(
        "script" -> JsObject(
          "source" -> "if (ctx._source.workspaces.contains(params.rtag)) { ctx._source.workspaces.remove(ctx._source.workspaces.indexOf(params.rtag)) }".toJson,
          "lang" -> "painless".toJson,
          "params" -> JsObject("rtag" -> workspace.name.toJson)
        ),
        "query" -> JsObject("term" -> JsObject("workspaces" -> workspace.name.toJson))
      )
      updateByQuery(entity).zip(ml.deleteWorkspace(workspace)).map(_ => NoData)
    }

    def delete(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_] = {
      scaladsl.Source.fromIterator(() => resources.iterator).mapAsyncUnordered(128) { resource =>
        resourceIndex.graphs(resource).map { graphs =>
          if (graphs.isEmpty) Some(Left(resource)) else Some(Right(resource))
        }.logFailed().recover { case _ => None }
      }.collect {
        case Some(x) => x
      }.runFold(List.empty[TripleItem.PrefixedUri] -> List.empty[TripleItem.PrefixedUri]) { case ((deleted, saved), resource) =>
        resource.fold(resource => (resource :: deleted) -> saved, resource => deleted -> (resource :: saved))
      }.flatMap { case (deleted, saved) =>
        val savedRes = save(saved, forced)
        val mlDeleted = ml.updateResources(scaladsl.Source(deleted).map(resource => UpdateResourceRequest(resource.label, UpdateResourceRequest.State.Deleted(true))))
        val fulltextDeleted = {
          val source = Source(deleted).map[BulkData]{ resource =>
            JsObject(
              "delete" -> JsObject("_index" -> JsString(labelsIndexName), "_id" -> JsString(resourceId(resource)))
            ) -> None
          }
          if (forced) {
            implicit val timeout: Timeout = 5.seconds
            _bulkRequestor.ask(BulkRequestor.CreateSink[BulkData]).flatMap(sink => source.runWith(sink))
          } else {
            val sink = Sink.foreach[BulkData](data => _bulkRequestor ! BulkRequestor.AddMsg(data))
            source.runWith(sink)
          }
        }
        savedRes.zip(mlDeleted).zip(fulltextDeleted).map(_ => NoData)
      }
    }

    private val instantOrdering: Ordering[Instant] = Ordering.fromLessThan[Instant](_.isBefore(_))
    private val optionalInstantOrdering: Ordering[Option[Instant]] = Ordering.Option(instantOrdering)

    private def older(left: Option[Instant], right: Option[Instant]): Option[Instant] = (left.iterator ++ right.iterator).minOption(instantOrdering)

    private def newer(left: Option[Instant], right: Option[Instant]): Option[Instant] = (left.iterator ++ right.iterator).maxOption(instantOrdering)

    private case class Descriptions(userTags: Set[Tag.User], semanticTags: Set[Tag.Semantic], created: Option[Instant], modified: Option[Instant], statuses: Map[String, (String, Option[Instant])], notes: Set[String]) {
      def addUserTag(tag: Tag.User): Descriptions = copy(userTags = userTags + tag)

      def addSemanticTag(tag: Tag.Semantic): Descriptions = copy(semanticTags = semanticTags + tag)

      def withOlderCreatedTime(time: Instant): Descriptions = copy(created = older(created, Some(time)))

      def withNewerModifiedTime(time: Instant): Descriptions = copy(modified = newer(modified, Some(time)))

      def addNewestStatus(status: Status): Descriptions = copy(statuses = statuses.updatedWith(status.group)(_.map(x => if (optionalInstantOrdering.gt(status.timestamp, x._2)) status.value -> status.timestamp else x).orElse(Some(status.value -> status.timestamp))))

      def statusKeywords: Iterable[String] = statuses.keys.view.concat(statuses.iterator.map(x => s"${x._1}:${x._2._1}"))

      def addNote(note: String): Descriptions = copy(notes = notes + note)

      def statusesModel: Iterable[Status] = statuses.view.map { case (g, (v, t)) =>
        Status(v, g, t, Set.empty)
      }

      def +(that: Descriptions): Descriptions = Descriptions(
        userTags ++ that.userTags,
        semanticTags ++ that.semanticTags,
        older(created, that.created),
        newer(modified, that.modified),
        statuses.merge(that.statuses)((x, y) => if (optionalInstantOrdering.gt(y._2, x._2)) y else x),
        notes ++ that.notes
      )
    }

    private def emptyDescriptions = Descriptions(Set.empty, Set.empty, None, None, Map.empty, Set.empty)

    def save(resources: Iterable[TripleItem.PrefixedUri], forced: Boolean): Future[_] = {
      val source: Source[(BulkData, UpdateResourceRequest), NotUsed] = scaladsl.Source.fromIterator(() => resources.iterator).mapAsyncUnordered(16) { resource =>
        resourceIndex.graphs(resource).map(_.toVector).zip(resourceIndex.labels(resource)).flatMap { case (graphs, labels) =>
          scaladsl.Source(graphs).mapAsyncUnordered(16) { graph =>
            resourceIndex.descriptions(resource, graph.idNumber).map(descriptions => descriptions.foldLeft(emptyDescriptions) { case (descriptions, d) => d match {
              case x: Tag.User => descriptions.addUserTag(x)
              case x: Tag.Semantic => descriptions.addSemanticTag(x)
              case x: Status => descriptions.addNewestStatus(x)
              case Metadata.CreatedAt(created) => descriptions.withOlderCreatedTime(created)
              case Metadata.LastModified(modified) => descriptions.withNewerModifiedTime(modified)
              case Note.Text(_, body, _, _, _) if body.trim.nonEmpty => descriptions.addNote(body.trim)
              case _ => descriptions
            }
            })
          }.runFold(emptyDescriptions)(_ + _).map { descriptions =>
            val labelsStrings = labels.map(_.value.trim).toJson
            val owners = graphs.iterator.map(_.owner.name).toSet
            val viewers = graphs.iterator.flatMap(_.viewers).map(_.email).toSet
            val workspaces = graphs.iterator.flatMap(_.workspace).map(_.name).toSet
            val folders = graphs.iterator.flatMap(_.folders).map(_.name).toSet
            val isPrivate = graphs.iterator.map(_.isPrivate).reduceOption(_ && _).getOrElse(true)
            val timestampFields = descriptions.created.map(x => "created" -> x.toEpochMilli.toJson).toList ++ descriptions.modified.map(x => "modified" -> x.toEpochMilli.toJson)
            val basicFields = List(
              "labelMain" -> labels.map(_.toString).toJson,
              "label" -> labelsStrings,
              "labelExact" -> labelsStrings,
              "labelWords" -> labelsStrings,
              "private" -> isPrivate.toJson,
              "owners" -> owners.toJson,
              "viewers" -> viewers.toJson,
              "workspaces" -> workspaces.toJson,
              "folders" -> folders.toJson,
              "tags" -> descriptions.userTags.view.map(_.name).asInstanceOf[Iterable[String]].toJson,
              "stags" -> descriptions.semanticTags.view.map(_.name).asInstanceOf[Iterable[String]].toJson,
              "relevance" -> graphs.length.toJson,
              "status" -> descriptions.statusKeywords.toJson,
              "uri" -> resource.label.toJson
            ) ++ timestampFields
            //val nlpFields = Locale.Fulltext.supportedLocales.iterator.map(x => s"label${x.code.capitalize}" -> labelsStrings).toList
            val data = JsObject(
              "index" -> JsObject("_index" -> JsString(labelsIndexName), "_id" -> JsString(resourceId(resource)))
            ) -> Option(JsObject(basicFields: _*))
            //println(s"----------------\n${data._1.compactPrint}\n${data._2.map(_.compactPrint).getOrElse("")}")
            //_bulkRequestor ! BulkRequestor.AddMsg(data)
            val mlData = UpdateResourceRequest(
              resource.label,
              UpdateResourceRequest.State.Updated(
                DataUpdateResourceRequest(
                  labels = labels.map(_.value.trim),
                  notes = descriptions.notes.toList,
                  tags = (descriptions.userTags ++ descriptions.semanticTags).toProto,
                  statuses = descriptions.statusesModel.toProto,
                  createdAt = descriptions.created.map(_.toProto[Timestamp]),
                  lastModified = descriptions.modified.map(_.toProto[Timestamp]),
                  graphs = graphs.map(_.id.name),
                  owners = owners.toList,
                  viewers = viewers.toList,
                  workspaces = workspaces.toList,
                  folders = folders.toList,
                  `private` = isPrivate
                )
              )
            )
            data -> mlData
          }
        }.logFailed().map(Option(_)).recover(_ => None)
      }.mapOption(x => x)

      val fulltextSinkFuture = if (forced) {
        implicit val timeout: Timeout = 5.seconds
        _bulkRequestor.ask(BulkRequestor.CreateSink[BulkData]).map { sink =>
          sink.contramap[(BulkData, UpdateResourceRequest)](_._1)
        }
      } else {
        Future.successful(
          Sink.foreach[(BulkData, UpdateResourceRequest)] { case (data, _) =>
            _bulkRequestor ! BulkRequestor.AddMsg(data)
          }
        )
      }

      fulltextSinkFuture.flatMap { fulltextSink =>
        val mlSink = Flow[(BulkData, UpdateResourceRequest)]
          .watchTermination()(Keep.right)
          .idleTimeout(1 minute)
          .initialTimeout(1 minute)
          .toMat(Sink.asPublisher(false))(Keep.both)

        val ((fulltextResult, (mlResult, mlPublisher)), streamResult) = source
          .alsoToMat(fulltextSink)(Keep.right)
          .alsoToMat(mlSink)(Keep.both)
          .toMat(Sink.ignore)(Keep.both)
          .run()

        val mlGrpcResult = ml.updateResources(Source.fromPublisher(mlPublisher).map(_._2))

        mlGrpcResult.zip(streamResult).zip(mlResult).zip(fulltextResult).map(_ => ())
      }
    }
  }

}
