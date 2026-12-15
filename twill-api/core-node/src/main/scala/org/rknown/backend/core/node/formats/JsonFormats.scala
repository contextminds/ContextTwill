package org.rknown.backend.core.node.formats

import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshaller
import org.rknown.backend.core.http.formats.JsonSelector.PimpedJsValue
import org.rknown.backend.core.http.formats.{AdditionalJsonOps, CommonJsonFormats, NoReader, TripleItemJsonFormat}
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models.Path.{DirectPath, RelatedNodeSingle}
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.DescribedConcept.{ScoNote, ScoTag}
import org.rknown.backend.core.models.data.{DescribedConcept, Note, Status, Tag}
import org.rknown.backend.core.models.sla._
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.rdf.{Triple, TripleItem}
import spray.json._

import java.net.InetAddress
import java.util.UUID
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object JsonFormats extends CommonJsonFormats with TripleItemJsonFormat with AdditionalJsonOps {

  implicit object IdFormat extends RootJsonFormat[Id] {
    def read(json: JsValue): Id = json match {
      case JsObject(x) =>
        val name: Option[Id] = x.get("name").collect { case JsString(name) => Id.Name(name) }
        val sharedName: Option[Id] = x.get("sharedName").collect { case JsString(name) => Id.SharedName(name) }
        val email: Option[Id] = x.get("email").collect { case JsString(email) => Id.Email(email) }
        val uuid: Option[Id] = x.get("uuid").collect { case JsString(uuid) => Id.UUID(UUID.fromString(uuid)) }
        val uri: Option[Id] = x.get("uri").collect { case JsString(uri) => Id.Uri(uri) }
        val number: Option[Id] = x.get("number").collect { case JsNumber(number) => Id.Number(number.longValue) }
        val twoNumbers: Option[Id] = x.get("number1").zip(x.get("number2")).collect { case (JsNumber(number1), JsNumber(number2)) => Id.TwoNumbers(number1.longValue, number2.longValue) }
        val hashed: Option[Id] = x.get("hash").collect { case JsString(hash) => Id.Hashed(hash) }
        val ip: Option[Id] = x.get("ip").collect { case JsString(ip) => Id.Ip(InetAddress.getByName(ip)) }
        (name orElse sharedName orElse email orElse uuid orElse uri orElse number orElse twoNumbers orElse hashed orElse ip).getOrElse(deserializationError("Id is not parsable."))
      case JsArray(x) => Id.Composed(x.map(read))
      case JsNull => Id.Empty
      case _ => deserializationError("Id is not parsable.")
    }

    def write(obj: Id): JsValue = obj match {
      case Id.Name(name) => JsObject("name" -> name.toJson)
      case Id.SharedName(name) => JsObject("sharedName" -> name.toJson)
      case Id.Email(email) => JsObject("email" -> email.toJson)
      case Id.UUID(uuid) => JsObject("uuid" -> uuid.toString.toJson)
      case Id.Uri(uri) => JsObject("uri" -> uri.toJson)
      case Id.Number(number) => JsObject("number" -> number.toJson)
      case Id.TwoNumbers(number1, number2) => JsObject("number1" -> number1.toJson, "number2" -> number2.toJson)
      case Id.Hashed(hash) => JsObject("hash" -> hash.toJson)
      case Id.Ip(ip) => JsObject("ip" -> ip.getHostAddress.toJson)
      case Id.Empty => JsNull
      case Id.Composed(ids) => JsArray(ids.map(write): _*)
    }
  }

  implicit val emailFormat: RootJsonFormat[Email] = new RootJsonFormat[Email] {
    def read(json: JsValue): Email = json.convertTo[String]

    def write(obj: Email): JsValue = obj.email.toJson
  }

  implicit val idNameFormat: RootJsonFormat[Id.Name] = byJson[Id.Name, Id](x => x, x => x.extract[Id.Name].get)

  implicit val idUuidFormat: RootJsonFormat[Id.UUID] = byJson[Id.UUID, Id](x => x, x => x.extract[Id.UUID].get)

  implicit def localeFormat[T <: Locale.Type](implicit localeType: T): RootJsonFormat[Locale] = new RootJsonFormat[Locale] {
    def read(json: JsValue): Locale = Locale[T](json.convertTo[String])

    def write(obj: Locale): JsValue = obj.toString.toJson
  }

  implicit val userFormat: RootJsonFormat[User] = {
    implicit val localeType: Locale.Localization = Locale.Localization
    jsonFormat4(User.apply)
  }

  implicit val graphFormat: RootJsonFormat[Graph] = jsonFormat10(Graph.apply)

  implicit val organizationFormat: RootJsonFormat[Workspace] = jsonFormat3(Workspace.apply)

  implicit val teamFormat: RootJsonFormat[Team] = jsonFormat4(Team.apply)

  implicit val subscriptionIdFormat: RootJsonFormat[Subscription.Id] = new RootJsonFormat[Subscription.Id] {
    def read(json: JsValue): Subscription.Id = json.convertTo[String]

    def write(obj: Subscription.Id): JsValue = obj.toString.toJson
  }

  implicit val restrictionIdFormat: RootJsonFormat[Restriction.Id] = new RootJsonFormat[Restriction.Id] {
    def read(json: JsValue): Restriction.Id = json.convertTo[String]

    def write(obj: Restriction.Id): JsValue = obj.toString.toJson
  }

  implicit val restrictionFormat: RootJsonFormat[Restriction] = new RootJsonFormat[Restriction] with NoReader[Restriction] {
    def write(obj: Restriction): JsValue = obj match {
      case x: Restriction.FixedLimit => JsObject("type" -> "fixedLimit".toJson, "limit" -> x.limit.toJson)
      case x: Restriction.Time => JsObject("type" -> "time".toJson, "duration" -> x.duration.toSeconds.toJson, "per" -> x.per.toSeconds.toJson)
      case x: Restriction.Credit => JsObject("type" -> "credit".toJson, "limit" -> x.limit.toJson)
      case x: Restriction.TimeCredit => JsObject("type" -> "timeCredit".toJson, "limit" -> x.limit.toJson, "per" -> x.per.toSeconds.toJson)
    }
  }

  implicit val usedUnitsFormat: RootJsonFormat[UsedUnits] = new RootJsonFormat[UsedUnits] with NoReader[UsedUnits] {
    def write(obj: UsedUnits): JsValue = obj match {
      case x: UsedUnits.Credit => JsObject("type" -> "credit".toJson, "value" -> x.value.toJson)
      case x: UsedUnits.Time => JsObject("type" -> "time".toJson, "start" -> x.start.toJson)
      case x: UsedUnits.TimeCredit => JsObject("type" -> "timeCredit".toJson, "value" -> x.value.toJson, "start" -> x.start.toJson)
    }
  }

  implicit val subscriptionFormat: RootJsonFormat[Subscription] = jsonFormat4(Subscription.apply)

  implicit val entityCountersFormat: RootJsonFormat[EntityCounters] = jsonFormat(EntityCounters.apply, "subscription", "counters")

  implicit val recurrenceFormat: RootJsonFormat[Recurrence] = new RootJsonFormat[Recurrence] {
    def read(json: JsValue): Recurrence = Recurrence(json.convertTo[String]).getOrElse(deserializationError("Recurrence is not parsable."))

    def write(obj: Recurrence): JsValue = obj.toString.toJson
  }

  implicit val entityFormat: RootJsonFormat[Entity] = new RootJsonFormat[Entity] {
    def write(obj: Entity): JsValue = {
      val (t, value) = obj match {
        case Entity.User(id) => "user" -> id.name
        case Entity.Workspace(id) => "workspace" -> id.name
        case Entity.Ip(ip) => "ip" -> ip.getHostAddress
      }
      JsObject(
        "type" -> t.toJson,
        "value" -> value.toJson
      )
    }

    def read(json: JsValue): Entity = {
      val fields = json.asJsObject.fields
      (fields.get("type"), fields.get("value")) match {
        case (Some(JsString("user")), Some(JsString(value))) => Entity.User(Id.Name(value))
        case (Some(JsString("workspace")), Some(JsString(value))) => Entity.Workspace(Id.Name(value))
        case (Some(JsString("ip")), Some(JsString(value))) => Entity.Ip(InetAddress.getByName(value))
        case _ => deserializationError("Entity is not parsable.")
      }
    }
  }

  implicit val subscriptionSourceFormat: RootJsonFormat[SubscriptionSource] = new RootJsonFormat[SubscriptionSource] {
    def read(json: JsValue): SubscriptionSource = SubscriptionSource(json.convertTo[String]).getOrElse(deserializationError("Unparsable subscription source"))

    def write(obj: SubscriptionSource): JsValue = JsString(obj.name)
  }

  implicit val saleFormat: RootJsonFormat[Sale] = jsonFormat6(Sale.apply)

  implicit val teamMemberSimpleFormat: RootJsonFormat[Team.Member.Simple] = jsonFormat2(Team.Member.Simple.apply)

  implicit val teamMemberDetailedFormat: RootJsonFormat[Team.Member.Detailed] = jsonFormat3(Team.Member.Detailed.apply)

  implicit val teamMemberFormat: RootJsonFormat[Team.Member] = new RootJsonFormat[Team.Member] {
    def write(obj: Team.Member): JsValue = obj match {
      case x: Team.Member.Simple => x.toJson
      case _ => Team.Member.Simple(obj.user, obj.isEditor).toJson
    }

    def read(json: JsValue): Team.Member = json.convertTo[Team.Member.Simple]
  }

  implicit val folderFormat: RootJsonFormat[Folder] = jsonFormat4(Folder.apply)

  implicit val permissionLevelFormat: RootJsonFormat[PermissionLevel] = new RootJsonFormat[PermissionLevel] {
    def write(obj: PermissionLevel): JsValue = obj match {
      case PermissionLevel.CanRead => "canRead".toJson
      case PermissionLevel.CanAdd => "canAdd".toJson
      case PermissionLevel.CanRemove => "canRemove".toJson
    }

    def read(json: JsValue): PermissionLevel = json.convertTo[String] match {
      case "canRead" => PermissionLevel.CanRead
      case "canAdd" => PermissionLevel.CanAdd
      case "canRemove" => PermissionLevel.CanRemove
      case _ => deserializationError("Permission level is not parsable.")
    }
  }

  implicit val roleFormat: RootJsonFormat[Role] = new RootJsonFormat[Role] {
    def write(obj: Role): JsValue = obj.toString.toJson

    def read(json: JsValue): Role = Role(json.convertTo[String]).getOrElse(deserializationError("Permission level is not parsable."))
  }

  implicit val workspaceWithRole: RootJsonFormat[Workspace.WorkspaceWithRole] = jsonFormat2(Workspace.WorkspaceWithRole)

  implicit val graphRoleFormat: RootJsonFormat[GraphRole] = new RootJsonFormat[GraphRole] {
    def read(json: JsValue): GraphRole = json match {
      case JsString(value) => GraphRole(value).getOrElse(GraphRole.Viewer)
      case _ => GraphRole.Viewer
    }

    def write(obj: GraphRole): JsValue = obj match {
      case GraphRole.Viewer => JsString("viewer")
      case GraphRole.ContentEditor => JsString("contentEditor")
      case GraphRole.MetadataEditor => JsString("metadataEditor")
    }
  }

  implicit val graphWithRoleFormat: RootJsonFormat[GraphWithRole] = new RootJsonFormat[GraphWithRole] {
    def read(json: JsValue): GraphWithRole = GraphWithRole(json.convertTo[Graph], json.toSelector("role").to[GraphRole].getOrElse(GraphRole.Viewer))

    def write(obj: GraphWithRole): JsValue = JsObject(obj.graph.toJson.asJsObject.fields.updated("role", obj.role.toJson))
  }

  implicit val graphWithFolders: RootJsonFormat[Graph.GraphWithFolders] = jsonFormat2(Graph.GraphWithFolders)

  implicit val teamWithFolders: RootJsonFormat[Team.TeamWithFolders] = jsonFormat2(Team.TeamWithFolders)

  /*implicit val scoreNoneFormat: RootJsonFormat[Score.None.type] = byJsonWriter[Score.None.type, JsValue](_ => JsNull)

  implicit val scoreFrequencyFormat: RootJsonFormat[Score.Frequency] = byJsonWriter[Score.Frequency, JsObject](x => JsObject("frequency" -> x.value.toJson))

  implicit val scoreMaxMatchFormat: RootJsonFormat[Score.MaxMatch] = byJsonWriter[Score.MaxMatch, JsObject](x => JsObject("maxMatch" -> x.value.toJson))

  implicit val scoreLuceneScoreFormat: RootJsonFormat[Score.LuceneScore] = byJsonWriter[Score.LuceneScore, JsObject](x => JsObject("luceneScore" -> x.value.toJson))

  implicit def scoreCombScore2Format[T1 <: Score, T2 <: Score](implicit format1: RootJsonFormat[T1], format2: RootJsonFormat[T2]): RootJsonFormat[Score.CombScore2[T1, T2]] = jsonFormat2(Score.CombScore2[T1, T2])

  implicit def scoreCombScore3Format[T1 <: Score, T2 <: Score, T3 <: Score](implicit format1: RootJsonFormat[T1], format2: RootJsonFormat[T2], format3: RootJsonFormat[T3]): RootJsonFormat[Score.CombScore3[T1, T2, T3]] = jsonFormat3(Score.CombScore3[T1, T2, T3])

  implicit val scoreFormat: RootJsonFormat[Score] = new RootJsonFormat[Score] with NoReader[Score] {
    def write(obj: Score): JsValue = obj match {
      case x: Score.None.type => x.toJson
      case x: Score.Frequency => x.toJson
      case x: Score.MaxMatch => x.toJson
      case x: Score.LuceneScore => x.toJson
      case x@Score.CombScore2(_, _) => x.toJson(scoreCombScore2Format(this, this))
      case x@Score.CombScore3(_, _, _) => x.toJson(scoreCombScore3Format(this, this, this))
      case _ => JsNull
    }
  }*/

  implicit val graphFulltextSeqReader: RootJsonReader[IndexedSeq[Graph.Fulltext]] = (json: JsValue) => json.asJsObject.fields.get("hits").collect {
    case JsObject(fields) => fields.get("hits")
  }.flatten.toVector.collect {
    case JsArray(items) => items.map(_.convertTo[Graph.Fulltext])
  }.flatten

  implicit val graphFulltextFormat: RootJsonFormat[Graph.Fulltext] = new RootJsonFormat[Graph.Fulltext] {
    private val _jsonFormat = jsonFormat5(Graph.Fulltext)

    def write(obj: Graph.Fulltext): JsValue = _jsonFormat.write(obj)

    def read(json: JsValue): Graph.Fulltext = {
      val fields = json.asJsObject.fields
      if (fields.contains("_id")) {
        val idName = Id.Name(fields("_id").convertTo[String])
        val source = fields("_source").asJsObject.fields
        Graph.Fulltext(
          idName,
          source("name").convertTo[String],
          source("comment").convertTo[String],
          source("tags").convertTo[Set[String]],
          fields("_score").convertTo[Double]
        )
      } else {
        _jsonFormat.read(json)
      }
    }
  }

  implicit val scopeFormat: RootJsonFormat[Scope] = new RootJsonFormat[Scope] {
    def read(json: JsValue): Scope = Scope(json.convertTo[String]).getOrElse(deserializationError("Scope is not parsable."))

    def write(obj: Scope): JsValue = obj.value.toJson
  }

  implicit val relatedNodeGraphAdditionalData: RootJsonFormat[Path.GraphAdditionalData] = jsonFormat2(Path.GraphAdditionalData)

  implicit val semanticTypesAdditionalData: RootJsonFormat[Path.SemanticTypesAdditionalData] = new RootJsonFormat[Path.SemanticTypesAdditionalData] {
    def read(json: JsValue): Path.SemanticTypesAdditionalData = Path.SemanticTypesAdditionalData(json.convertTo[Seq[String]].map(Tag.Semantic(_)))

    def write(obj: Path.SemanticTypesAdditionalData): JsValue = obj.stags.map(_.name).toJson
  }

  implicit val relatedNodeAdditionalData: RootJsonFormat[Path.AdditionalData] = new RootJsonFormat[Path.AdditionalData] {
    def read(json: JsValue): Path.AdditionalData = {
      json.asJsObject.fields.head match {
        case ("graph", x) => x.convertTo[Path.GraphAdditionalData]
        case ("stags", x) => x.convertTo[Path.SemanticTypesAdditionalData]
        case _ => deserializationError("Invalid name of additional data")
      }
    }

    def write(obj: Path.AdditionalData): JsValue = obj match {
      case x: Path.GraphAdditionalData => JsObject("graph" -> x.toJson)
      case x: Path.SemanticTypesAdditionalData => JsObject("stags" -> x.toJson)
      case x: Path.RelationTypeAdditionalData => JsObject("relationType" -> x.relationType.toString.toJson)
      case x: Path.CombAdditionalData => JsObject(x.data.iterator.map(write).collect {
        case x: JsObject => x.fields
      }.foldLeft(Map.empty[String, JsValue])(_ ++ _))
    }
  }

  implicit val pathRelatedNodeFormat: RootJsonFormat[RelatedNodeSingle] = jsonFormat4(Path.RelatedNodeSingle.apply)

  implicit val pathRelatedNodeToFormat: RootJsonFormat[Path.RelatedNodeTo] = jsonFormat5(Path.RelatedNodeTo.apply)

  implicit val uriWithLabelsFormat: RootJsonFormat[Path.UriWithLabels] = jsonFormat2(Path.UriWithLabels.apply)

  implicit val subjectWithUriFormat: RootJsonFormat[Note.Text.SubjectWithUri] = jsonFormat2(Note.Text.SubjectWithUri.apply)

  implicit val noteTextFormat: RootJsonFormat[Note.Text] = jsonFormat5(Note.Text.apply)

  implicit val noteImageFormat: RootJsonFormat[Note.Image] = jsonFormat1(Note.Image.apply)

  implicit val noteFormat: RootJsonFormat[Note] = new RootJsonFormat[Note] with NoReader[Note] {
    def write(obj: Note): JsValue = obj match {
      case x: Note.Text => JsObject("type" -> JsString("text"), "value" -> x.toJson)
      case x: Note.Image => JsObject("type" -> JsString("image"), "value" -> x.toJson)
    }
  }

  implicit val scoNoteFormat: RootJsonFormat[ScoNote] = jsonFormat3(ScoNote.apply)

  implicit val tagFormat: RootJsonFormat[Tag] = new RootJsonFormat[Tag] {
    def write(obj: Tag): JsValue = obj match {
      case x: Tag.Simple => JsString(x.name)
      case x: Tag.WithUri => JsObject("name" -> x.name.toJson, "uri" -> x.uri.toLongUri.toJson)
      case x: Tag.Semantic => JsObject("type" -> JsString("semantic"), "name" -> x.name.toJson)
    }

    def read(json: JsValue): Tag = json match {
      case JsString(x) => Tag.Simple(x)
      case x =>
        val selector = x.toSelector
        (selector("name").to[String], selector("uri").to[TripleItem.Uri], selector("type").to[String]) match {
          case (Some(name), Some(uri), _) => Tag.WithUri(name, uri)
          case (Some(name), _, Some("semantic")) => Tag.Semantic(name)
          case (Some(name), _, _) => Tag.Simple(name)
          case _ => deserializationError("Invalid tag value.")
        }
    }
  }

  implicit val relatedTagFormat: RootJsonFormat[Path.RelatedTag] = jsonFormat2(Path.RelatedTag.apply)

  implicit val scoTagFormat: RootJsonFormat[ScoTag] = jsonFormat3(ScoTag.apply)

  implicit val statusFormat: RootJsonFormat[Status] = jsonFormat4(Status.apply)

  implicit val describedConceptFormat: RootJsonFormat[DescribedConcept] = jsonFormat7(DescribedConcept.apply)

  implicit val fulltextResultFormat: RootJsonFormat[FulltextResultItem] = new RootJsonFormat[FulltextResultItem] with NoReader[FulltextResultItem] {
    def write(obj: FulltextResultItem): JsValue = JsObject(
      "resource" -> obj.resource.toJson,
      "labels" -> obj.labels.toJson,
      "scopes" -> obj.scopes.toJson
    )
  }

  implicit val fulltextWikiResultFormat: RootJsonFormat[FulltextResultItem.Wiki] = jsonFormat3(FulltextResultItem.Wiki)

  implicit val accessTokenUnmarshaller: Unmarshaller[String, AccessToken] = Unmarshaller.strict(AccessToken.apply)

  implicit val accessTokenFormat: RootJsonFormat[AccessToken] = new RootJsonFormat[AccessToken] {
    def write(obj: AccessToken): JsValue = JsObject("token" -> obj.id.toJson)

    def read(json: JsValue): AccessToken = json.asJsObject.fields.get("token")
      .map(_.convertTo[String])
      .map(AccessToken.apply)
      .getOrElse(deserializationError("Access token is not parseable."))
  }

  implicit val graphViewerRoleFormat: RootJsonFormat[GraphViewer.Role] = new RootJsonFormat[GraphViewer.Role] {
    def read(json: JsValue): GraphViewer.Role = json match {
      case JsString("editor") => GraphViewer.Editor
      case _ => GraphViewer.Viewer
    }

    def write(obj: GraphViewer.Role): JsValue = obj match {
      case GraphViewer.Viewer => JsString("viewer")
      case GraphViewer.Editor => JsString("editor")
    }
  }

  implicit val graphViewerFormat: RootJsonFormat[GraphViewer] = jsonFormat2(GraphViewer.apply)

  implicit val graphChatSessionSummaryFormat: RootJsonFormat[GraphChatSession.Summary] = {
    implicit val tagSemanticFormat: RootJsonFormat[Tag.Semantic] = new RootJsonFormat[Tag.Semantic] {
      def read(json: JsValue): Tag.Semantic = Tag.Semantic(json.convertTo[String])

      def write(obj: Tag.Semantic): JsValue = JsString(obj.name)
    }
    jsonFormat3(GraphChatSession.Summary.apply)
  }

  implicit val graphChatSessionQuestionFormat: RootJsonFormat[GraphChatSession.Question] = jsonFormat3(GraphChatSession.Question.apply)

  implicit val graphChatSessionAnswerFormat: RootJsonFormat[GraphChatSession.Answer] = jsonFormat2(GraphChatSession.Answer.apply)

  implicit val graphChatSessionFormat: RootJsonFormat[GraphChatSession] = jsonFormat(GraphChatSession.apply, "id", "graph", "editedAt", "createdAt", "summary", "qaIds")

  implicit val graphChatSessionSimpleWriter: RootJsonFormat[GraphChatSession.Simple] = new RootJsonFormat[GraphChatSession.Simple] {
    def write(obj: GraphChatSession.Simple): JsValue = obj.asInstanceOf[GraphChatSession].toJson.toSelector.remove("qaIds").jsValue.getOrElse(deserializationError("Invalid state"))

    def read(json: JsValue): GraphChatSession.Simple = json.toSelector.add("qaIds", JsArray.empty).to[GraphChatSession].getOrElse(deserializationError("Invalid state"))
  }

  implicit val taskLogFormat: RootJsonFormat[TaskStatus.TaskLog] = jsonFormat3(TaskStatus.TaskLog)

  implicit def taskResultFormat[T](implicit resultFormat: JsonFormat[T]): RootJsonFormat[TaskStatus.Result[T]] = jsonFormat2(TaskStatus.Result[T])

  implicit def taskStatusFormat[T, P](implicit resultFormat: JsonFormat[T], partialResultFormat: JsonFormat[P]): RootJsonFormat[TaskStatus[T, P]] = jsonFormat5(TaskStatus[T, P])

  implicit val directPathFormat: RootJsonFormat[DirectPath] = new RootJsonFormat[DirectPath] {
    def read(json: JsValue): DirectPath = {
      val sel = json.toSelector
      (for {
        source <- sel("source").to[TripleItem.Uri]
        target <- sel("target").to[TripleItem.Uri]
        edgeUri <- sel("edgeUri").to[TripleItem.Uri]
        edgeLabel <- sel("edgeLabel").to[String]
      } yield {
        Path(
          source,
          target,
          Vector(Path.Edge(
            Path.UriWithLabels(edgeUri, Iterator(edgeLabel).map(_.trim).filter(_.nonEmpty).map(TripleItem.Text(_)).toList),
            source,
            target
          )),
          Score.MaxScore(0)
        )
      }).getOrElse(deserializationError("Path is not parsable."))
    }

    def write(obj: DirectPath): JsValue = JsObject(
      "source" -> obj.source.toJson,
      "target" -> obj.target.toJson,
      "edgeUri" -> obj.edges.head.value.uri.toJson,
      "edgeLabel" -> obj.edges.head.value.labels.iterator.map(_.value).mkString.toJson
    )
  }

  implicit val tripleFormat: RootJsonFormat[StringTriple] = new RootJsonFormat[StringTriple] {
    def read(json: JsValue): StringTriple = {
      val sel = json.toSelector
      (for {
        s <- sel("s").to[String]
        p <- sel("p").to[String]
        o <- sel("o").to[String]
      } yield {
        Triple(s, p, o)
      }).getOrElse(deserializationError("Triple is not parsable."))
    }

    def write(obj: StringTriple): JsValue = JsObject(
      "s" -> obj.subject.toJson,
      "p" -> obj.subject.toJson,
      "o" -> obj.subject.toJson
    )
  }

}
