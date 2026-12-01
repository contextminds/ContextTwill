package org.rknown.backend.core.proto

import com.google.protobuf.timestamp.{Timestamp => ProtoTimestamp}
import org.rknown.backend.core.models
import org.rknown.backend.core.models.Path.{RelatedNodeSingle, RelatedNodeTo, RelatedTag}
import org.rknown.backend.core.models.data.StatusFilter
import org.rknown.backend.core.models.data.StatusFilter.{GroupCondition, HasGroup, HasValue}
import org.rknown.backend.core.models.{Path, Score, data}
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.{ProtoFormat, _}
import org.rknown.backend.core.proto.RdfFormats._
import org.rknown.backend.core.protobuf.models.BoostedString
import org.rknown.backend.core.protobuf.models.data._
import org.rknown.backend.core.protobuf.models.id.Id
import org.rknown.backend.core.protobuf.models.rdf.TripleItemUri
import org.rknown.backend.core.protobuf.services.{FulltextResultItem, FulltextSortBy, FulltextSortByType, RelatedNodesSortBy, RelatedNodesSortByType, WorkspaceOrFolder}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.Boosted
import spray.json.deserializationError

import java.time.Instant

object DataFormats {

  /*implicit val graphFulltextReplyProtoFormat: ProtoFormat[GraphFulltextReply, IndexedSeq[models.Graph.Fulltext]] = new ProtoFormat[GraphFulltextReply, IndexedSeq[models.Graph.Fulltext]] {
    def read(proto: GraphFulltextReply): IndexedSeq[models.Graph.Fulltext] = proto.graphs.fromProto[IndexedSeq[models.Graph.Fulltext]](indexedSeqProtoFormat)

    def write(model: IndexedSeq[models.Graph.Fulltext]): GraphFulltextReply = GraphFulltextReply(model.toProto[Seq[GraphFulltext]])
  }*/

  implicit val fulltextResultItemProtoFormat: ProtoFormat[FulltextResultItem, models.FulltextResultItem] = new ProtoFormat[FulltextResultItem, models.FulltextResultItem] {
    def read(proto: FulltextResultItem): models.FulltextResultItem = models.FulltextResultItem(
      proto.resource.fromProto[TripleItem.PrefixedUri],
      proto.labels.fromProto[Seq[TripleItem.Text]],
      proto.scopes.fromProto[Set[models.Scope]],
      proto.tags.fromProto[Set[models.data.Tag]],
      proto.score
    )

    def write(model: models.FulltextResultItem): FulltextResultItem = FulltextResultItem(
      Option(model.resource).toProto,
      model.labels.toProto,
      model.scopes.toProto,
      model.tags.toProto,
      model.score
    )
  }

  implicit val subjectWithUriProtoFormat: ProtoFormat[SubjectWithUri, models.data.Note.Text.SubjectWithUri] = new ProtoFormat[SubjectWithUri, models.data.Note.Text.SubjectWithUri] {
    def read(proto: SubjectWithUri): models.data.Note.Text.SubjectWithUri = models.data.Note.Text.SubjectWithUri(proto.uri.fromProto[TripleItem.Uri], if (proto.label.isEmpty) None else Some(proto.label))

    def write(model: models.data.Note.Text.SubjectWithUri): SubjectWithUri = SubjectWithUri(Option(model.uri).toProto, model.label.getOrElse(""))
  }

  implicit val noteProtoFormat: ProtoFormat[Note, models.data.Note] = new ProtoFormat[Note, models.data.Note] {
    def read(proto: Note): models.data.Note = proto match {
      case Note.Empty => deserializationError("Empty note is not defined.")
      case x: NoteText => models.data.Note.Text(x.subject.fromProto, x.body, if (x.lang.isEmpty) None else Some(x.lang), x.timestamp.fromProto[Option[Instant]], x.metadata.toSet)
      case x: NoteImage => models.data.Note.Image(x.url)
    }

    def write(model: models.data.Note): Note = model match {
      case x: models.data.Note.Text => NoteText(subject = x.subject.toProto, body = x.body, lang = x.lang.getOrElse(""), timestamp = x.timestamp.toProto[Option[ProtoTimestamp]], metadata = x.metadata.toProto)
      case x: models.data.Note.Image => NoteImage(x.url)
    }
  }

  implicit val scoNoteProtoFormat: ProtoFormat[ScoNote, models.data.DescribedConcept.ScoNote] = new ProtoFormat[ScoNote, models.data.DescribedConcept.ScoNote] {
    def read(proto: ScoNote): models.data.DescribedConcept.ScoNote = models.data.DescribedConcept.ScoNote(proto.note.fromProto, proto.score, proto.scopes.fromProto(setProtoReader))

    def write(model: models.data.DescribedConcept.ScoNote): ScoNote = ScoNote(model.note.toProto, model.score, model.scopes.toProto)
  }

  implicit val stagProtoFormat: ProtoFormat[SemanticTag, models.data.Tag.Semantic] = new ProtoFormat[SemanticTag, models.data.Tag.Semantic] {
    def read(proto: SemanticTag): models.data.Tag.Semantic = models.data.Tag.Semantic(proto.name)

    def write(model: models.data.Tag.Semantic): SemanticTag = SemanticTag(model.name)
  }

  implicit val tagProtoFormat: ProtoFormat[Tag, models.data.Tag] = new ProtoFormat[Tag, models.data.Tag] {
    def read(proto: Tag): models.data.Tag = proto match {
      case x: SimpleTag => models.data.Tag.Simple(x.name)
      case x: UriTag => models.data.Tag.WithUri(x.name, x.uri.fromProto[TripleItem.Uri])
      case x: SemanticTag => x.fromProto[models.data.Tag.Semantic]
      case Tag.Empty => deserializationError("Empty tag is not defined.")
    }

    def write(model: models.data.Tag): Tag = model match {
      case x: models.data.Tag.Simple => SimpleTag(x.name)
      case x: models.data.Tag.WithUri => UriTag(x.name, Some(x.uri.toProto))
      case x: models.data.Tag.Semantic => x.toProto
    }
  }

  implicit val statusProtoFormat: ProtoFormat[Status, models.data.Status] = new ProtoFormat[Status, models.data.Status] {
    def read(proto: Status): models.data.Status = models.data.Status(proto.value, proto.group, proto.timestamp.fromProto[Option[Instant]], proto.metadata.toSet)

    def write(model: data.Status): Status = Status(value = model.value, group = model.group, timestamp = model.timestamp.toProto[Option[ProtoTimestamp]], metadata = model.metadata.toProto)
  }

  implicit val boostedStringProtoFormat: ProtoFormat[BoostedString, Boosted[String]] = new ProtoFormat[BoostedString, Boosted[String]] {
    def read(proto: BoostedString): Boosted[String] = Boosted(proto.value, proto.boost)

    def write(model: Boosted[String]): BoostedString = BoostedString(model.value, model.boost)
  }

  implicit val boostingResourceProtoFormat: ProtoFormat[BoostingResource, models.data.BoostingResource[String]] = new ProtoFormat[BoostingResource, models.data.BoostingResource[String]] {
    def read(proto: BoostingResource): models.data.BoostingResource[String] = models.data.BoostingResource(proto.resource.fromProto[Boosted[String]], proto.exclude)

    def write(model: models.data.BoostingResource[String]): BoostingResource = BoostingResource(Some(model.resource.toProto[BoostedString]), model.exclude)
  }

  implicit val scoTagProtoFormat: ProtoFormat[ScoTag, models.data.DescribedConcept.ScoTag] = new ProtoFormat[ScoTag, models.data.DescribedConcept.ScoTag] {
    def read(proto: ScoTag): models.data.DescribedConcept.ScoTag = models.data.DescribedConcept.ScoTag(proto.tag.fromProto[models.data.Tag], proto.score, proto.scopes.fromProto(setProtoReader))

    def write(model: models.data.DescribedConcept.ScoTag): ScoTag = ScoTag(model.tag.toProto, model.score, model.scopes.toProto)
  }

  implicit val describedConceptProtoFormat: ProtoFormat[DescribedConcept, models.data.DescribedConcept] = new ProtoFormat[DescribedConcept, models.data.DescribedConcept] {
    def read(proto: DescribedConcept): models.data.DescribedConcept = models.data.DescribedConcept(
      proto.id.fromProto[TripleItem.PrefixedUri],
      proto.labels.fromProto[Seq[TripleItem.Text]],
      proto.notes.fromProto[Seq[models.data.DescribedConcept.ScoNote]],
      proto.tags.fromProto[Seq[models.data.DescribedConcept.ScoTag]],
      proto.statuses.fromProto[Seq[models.data.Status]],
      proto.createdAt.fromProto[Option[Instant]],
      proto.lastModified.fromProto[Option[Instant]]
    )

    def write(model: models.data.DescribedConcept): DescribedConcept = DescribedConcept(
      Option(model.id).toProto,
      model.labels.toProto,
      model.notes.toProto,
      model.tags.toProto,
      model.statuses.toProto,
      model.createdAt.toProto[Option[ProtoTimestamp]],
      model.lastModified.toProto[Option[ProtoTimestamp]]
    )
  }

  implicit val relationTypeProtoFormat: ProtoFormat[RelationType, models.data.ResourceRelation.Type.Type] = new ProtoFormat[RelationType, models.data.ResourceRelation.Type.Type] {
    def read(proto: RelationType): models.data.ResourceRelation.Type.Type = proto.asRecognized match {
      case Some(value) => value match {
        case RelationType.DIRECT => models.data.ResourceRelation.Type.Direct
        case RelationType.TWO_HOPS => models.data.ResourceRelation.Type.TwoHops
        case RelationType.WEAK => models.data.ResourceRelation.Type.Weak
      }
      case None => deserializationError(s"Unrecognized relation type: ${proto.value}")
    }

    def write(model: models.data.ResourceRelation.Type.Type): RelationType = model match {
      case org.rknown.backend.core.models.data.ResourceRelation.Type.Direct => RelationType.DIRECT
      case org.rknown.backend.core.models.data.ResourceRelation.Type.TwoHops => RelationType.TWO_HOPS
      case org.rknown.backend.core.models.data.ResourceRelation.Type.Weak => RelationType.WEAK
    }
  }

  implicit val relatedNodeAdditionalDataFormat: ProtoFormat[AdditionalData, models.Path.AdditionalData] = new ProtoFormat[AdditionalData, models.Path.AdditionalData] {
    def write(model: models.Path.AdditionalData): AdditionalData = model match {
      case models.Path.GraphAdditionalData(owner, workspace) => GraphAdditionalData(owner.toProto[Id], workspace.toProto[Id])
      case models.Path.SemanticTypesAdditionalData(stags) => SemanticTypesAdditionalData(stags.toProto[Seq[SemanticTag]])
      case models.Path.RelationTypeAdditionalData(relationType) => RelationTypeAdditionalData(relationType.toProto[RelationType])
      case model: models.Path.CombAdditionalData => CombAdditionalData(
        model.getByType[models.Path.GraphAdditionalData].map(x => GraphAdditionalData(x.owner.toProto[Id], x.workspace.toProto[Id])),
        model.getByType[models.Path.SemanticTypesAdditionalData].map(x => SemanticTypesAdditionalData(x.stags.toProto[Seq[SemanticTag]])),
        model.getByType[models.Path.RelationTypeAdditionalData].map(x => RelationTypeAdditionalData(x.relationType.toProto[RelationType]))
      )
    }

    def read(proto: AdditionalData): models.Path.AdditionalData = proto match {
      case AdditionalData.Empty => deserializationError("Empty data are not defined.")
      case GraphAdditionalData(owner, workspace, _) => models.Path.GraphAdditionalData(owner.fromProto[models.Id], workspace.fromProto[Option[models.Id]])
      case SemanticTypesAdditionalData(stags, _) => models.Path.SemanticTypesAdditionalData(stags.fromProto[Seq[models.data.Tag.Semantic]])
      case RelationTypeAdditionalData(relationType, _) => models.Path.RelationTypeAdditionalData(relationType.fromProto[models.data.ResourceRelation.Type.Type])
      case CombAdditionalData(graphData, stagsData, relationTypeData, _) => Iterator[Option[AdditionalData]](graphData, stagsData, relationTypeData).flatten.map(read).reduceLeftOption(_ :+ _).getOrElse(deserializationError("Empty Comb additional data."))
    }
  }

  private implicit object EmptyRelatedNodeAdditionalData extends Empty[AdditionalData] {
    def empty: AdditionalData = AdditionalData.Empty
  }

  implicit val relatedNodeSingleProtoFormat: ProtoFormat[PathRelatedNode, RelatedNodeSingle] = new ProtoFormat[PathRelatedNode, RelatedNodeSingle] {
    def read(proto: PathRelatedNode): RelatedNodeSingle = RelatedNodeSingle(proto.resource.fromProto[TripleItem.PrefixedUri], proto.labels.fromProto[Seq[TripleItem.Text]], proto.scopes.fromProto[Set[models.Scope]], proto.additionalData.fromProto[Option[models.Path.AdditionalData]])

    def write(model: RelatedNodeSingle): PathRelatedNode = PathRelatedNode(Option(model.resource).toProto, model.labels.toProto, model.scopes.toProto, model.data.toProto[AdditionalData], Nil)
  }

  implicit val relatedNodeToProtoFormat: ProtoFormat[PathRelatedNode, RelatedNodeTo] = new ProtoFormat[PathRelatedNode, RelatedNodeTo] {
    def read(proto: PathRelatedNode): RelatedNodeTo = RelatedNodeTo(proto.resource.fromProto[TripleItem.PrefixedUri], proto.relatedResources.fromProto[Set[TripleItem.PrefixedUri]], proto.labels.fromProto[Seq[TripleItem.Text]], proto.scopes.fromProto[Set[models.Scope]], proto.additionalData.fromProto[Option[models.Path.AdditionalData]])

    def write(model: RelatedNodeTo): PathRelatedNode = PathRelatedNode(Option(model.resource).toProto, model.labels.toProto, model.scopes.toProto, model.data.toProto[AdditionalData], model.relatedResource.toProto)
  }

  implicit val relatedTagToProtoFormat: ProtoFormat[PathRelatedType, RelatedTag] = new ProtoFormat[PathRelatedType, RelatedTag] {
    def read(proto: PathRelatedType): RelatedTag = RelatedTag(proto.tag.fromProto[models.data.Tag], proto.freq)

    def write(model: RelatedTag): PathRelatedType = PathRelatedType(model.tag.toProto, model.freq)
  }

  implicit val directPathProtoFormat: ProtoFormat[DirectPath, Path.DirectPath] = new ProtoFormat[DirectPath, Path.DirectPath] {
    def read(proto: DirectPath): Path.DirectPath = {
      val source = proto.source.fromProto[TripleItem.Uri]
      val target = proto.target.fromProto[TripleItem.Uri]
      Path(
        source,
        target,
        Vector(Path.Edge(
          Path.UriWithLabels(proto.edgeUri.fromProto[TripleItem.Uri], List(TripleItem.Text(proto.edgeLabel))),
          source,
          target
        )),
        Score.MaxScore(0)
      )
    }

    def write(model: Path.DirectPath): DirectPath = {
      val edgeUriWithLabel = model.edges.headOption.map(_.value)
      DirectPath(
        Some(model.source.toProto[TripleItemUri]),
        Some(model.target.toProto[TripleItemUri]),
        edgeUriWithLabel.map(_.uri).toProto[Option[TripleItemUri]],
        edgeUriWithLabel.flatMap(_.labels.headOption).map(_.value).toProto[Option[String]].getOrElse("")
      )
    }
  }

  //  implicit val relatedNodeProtoWriter2: ProtoWriter[RelatedNode, PathRelatedNode] = {
  //    case x: RelatedNodeSingle => x.toProto
  //    case x: RelatedNodeTo => RelatedNodeSingle(x.resource, x.labels, x.scopes, x.resourceScopes, x.data).toProto
  //  }

  implicit val workspaceOrFolderFormat: ProtoFormat[WorkspaceOrFolder, Either[models.Workspace, models.Folder]] = new ProtoFormat[WorkspaceOrFolder, Either[models.Workspace, models.Folder]] {
    def read(proto: WorkspaceOrFolder): Either[models.Workspace, models.Folder] = proto.value match {
      case WorkspaceOrFolder.Value.Workspace(x) => Left(x.fromProto[models.Workspace])
      case WorkspaceOrFolder.Value.Folder(x) => Right(x.fromProto[models.Folder])
      case WorkspaceOrFolder.Value.Empty => deserializationError("Workspace or folder can not be empty.")
    }

    def write(model: Either[models.Workspace, models.Folder]): WorkspaceOrFolder = model match {
      case Left(workspace) => WorkspaceOrFolder(WorkspaceOrFolder.Value.Workspace(workspace.toProto))
      case Right(folder) => WorkspaceOrFolder(WorkspaceOrFolder.Value.Folder(folder.toProto))
    }
  }

  implicit val groupConditionStatusFilterFormat: ProtoFormat[GroupConditionStatusFilter, GroupCondition] = new ProtoFormat[GroupConditionStatusFilter, GroupCondition] {
    def read(proto: GroupConditionStatusFilter): GroupCondition = {
      if (proto.value.isEmpty) HasGroup(proto.include) else HasValue(proto.value, proto.include)
    }

    def write(model: GroupCondition): GroupConditionStatusFilter = model match {
      case HasGroup(inc) => GroupConditionStatusFilter("", inc)
      case HasValue(value, inc) => GroupConditionStatusFilter(value, inc)
    }
  }

  implicit val statusFilterFormat: ProtoFormat[Seq[GroupStatusFilter], StatusFilter] = new ProtoFormat[Seq[GroupStatusFilter], StatusFilter] {
    def read(proto: Seq[GroupStatusFilter]): StatusFilter = {
      StatusFilter(proto.iterator.map(x => x.group -> x.conditions.fromProto[Set[GroupCondition]]).toMap)
    }

    def write(model: StatusFilter): Seq[GroupStatusFilter] = {
      model.groups.iterator.map(x => GroupStatusFilter(x._1, x._2.toProto)).toSeq
    }
  }

  implicit val timestampFilterTypeFormat: ProtoFormat[TimestampFilterComparisonType, models.data.TimestampFilter.Type.Value] = new ProtoFormat[TimestampFilterComparisonType, models.data.TimestampFilter.Type.Value] {
    def read(proto: TimestampFilterComparisonType): models.data.TimestampFilter.Type.Value = proto match {
      case TimestampFilterComparisonType.LT => models.data.TimestampFilter.Type.LT
      case _ => models.data.TimestampFilter.Type.GT
    }

    def write(model: models.data.TimestampFilter.Type.Value): TimestampFilterComparisonType = model match {
      case org.rknown.backend.core.models.data.TimestampFilter.Type.LT => TimestampFilterComparisonType.LT
      case org.rknown.backend.core.models.data.TimestampFilter.Type.GT => TimestampFilterComparisonType.GT
    }
  }

  implicit val timestampFilterFormat: ProtoFormat[TimestampFilter, models.data.TimestampFilter] = new ProtoFormat[TimestampFilter, models.data.TimestampFilter] {
    def read(proto: TimestampFilter): models.data.TimestampFilter = models.data.TimestampFilter(proto.timestamp.map(_.fromProto[Instant]).getOrElse(deserializationError("Timestamp filter value is not defined.")), proto.comparisonType.fromProto)

    def write(model: models.data.TimestampFilter): TimestampFilter = TimestampFilter(Some(model.timestamp.toProto[ProtoTimestamp]), model.comparisonType.toProto)
  }

  implicit val fulltextOrderByFormat: ProtoFormat[FulltextSortBy, models.data.FulltextSortBy] = new ProtoFormat[FulltextSortBy, models.data.FulltextSortBy] {
    def read(proto: FulltextSortBy): models.data.FulltextSortBy = models.data.FulltextSortBy(
      proto.`type` match {
        case FulltextSortByType.FULLTEXT_SORT_BY_SCORE => models.data.FulltextSortBy.Type.SCORE
        case FulltextSortByType.FULLTEXT_SORT_BY_RELEVANCE => models.data.FulltextSortBy.Type.RELEVANCE
        case FulltextSortByType.FULLTEXT_SORT_BY_CREATED => models.data.FulltextSortBy.Type.CREATED
        case FulltextSortByType.FULLTEXT_SORT_BY_MODIFIED => models.data.FulltextSortBy.Type.MODIFIED
        case _ => models.data.FulltextSortBy.Type.SCORE
      },
      proto.desc
    )

    def write(model: models.data.FulltextSortBy): FulltextSortBy = FulltextSortBy(
      model.`type` match {
        case models.data.FulltextSortBy.Type.SCORE => FulltextSortByType.FULLTEXT_SORT_BY_SCORE
        case models.data.FulltextSortBy.Type.RELEVANCE => FulltextSortByType.FULLTEXT_SORT_BY_RELEVANCE
        case models.data.FulltextSortBy.Type.CREATED => FulltextSortByType.FULLTEXT_SORT_BY_CREATED
        case models.data.FulltextSortBy.Type.MODIFIED => FulltextSortByType.FULLTEXT_SORT_BY_MODIFIED
      },
      model.desc
    )
  }

  implicit val relatedNodesOrderByFormat: ProtoFormat[RelatedNodesSortBy, models.data.RelatedNodesSortBy] = new ProtoFormat[RelatedNodesSortBy, models.data.RelatedNodesSortBy] {
    def read(proto: RelatedNodesSortBy): models.data.RelatedNodesSortBy = models.data.RelatedNodesSortBy(
      proto.`type` match {
        case RelatedNodesSortByType.RELATED_NODES_SORT_BY_SCORE => models.data.RelatedNodesSortBy.Type.SCORE
        case RelatedNodesSortByType.RELATED_NODES_SORT_BY_CREATED => models.data.RelatedNodesSortBy.Type.CREATED
        case RelatedNodesSortByType.RELATED_NODES_SORT_BY_MODIFIED => models.data.RelatedNodesSortBy.Type.MODIFIED
        case _ => models.data.RelatedNodesSortBy.Type.SCORE
      },
      proto.desc
    )

    def write(model: models.data.RelatedNodesSortBy): RelatedNodesSortBy = RelatedNodesSortBy(
      model.`type` match {
        case models.data.RelatedNodesSortBy.Type.SCORE => RelatedNodesSortByType.RELATED_NODES_SORT_BY_SCORE
        case models.data.RelatedNodesSortBy.Type.CREATED => RelatedNodesSortByType.RELATED_NODES_SORT_BY_CREATED
        case models.data.RelatedNodesSortBy.Type.MODIFIED => RelatedNodesSortByType.RELATED_NODES_SORT_BY_MODIFIED
      },
      model.desc
    )
  }

}
