package org.rknown.backend.core.models.data

import org.rknown.backend.core.models.Scope
import org.rknown.backend.core.models.data.DescribedConcept.{ScoNote, ScoTag}
import org.rknown.backend.core.rdf.TripleItem

import java.time.Instant

/**
  * Created by Vaclav Zeman on 11. 8. 2020.
  */
case class DescribedConcept(id: TripleItem.PrefixedUri, labels: Seq[TripleItem.Text], notes: Seq[ScoNote], tags: Seq[ScoTag], statuses: Seq[Status], createdAt: Option[Instant], lastModified: Option[Instant])

object DescribedConcept {

  def apply(id: TripleItem.PrefixedUri, labels: Seq[TripleItem.Text], descriptions: IterableOnce[(Description, Set[Scope])]): DescribedConcept = {
    val notes = collection.mutable.Map.empty[Description.WithoutTimestamp, ScoNote]
    val tags = collection.mutable.Map.empty[Tag, ScoTag]
    val statuses = collection.mutable.Map.empty[String, Status]
    var createdAt = Option.empty[Instant]
    var lastModified = Option.empty[Instant]
    for ((description, scopes) <- descriptions.iterator) {
      description match {
        case note: Note => notes.updateWith(Description.WithoutTimestamp(note))(
          _.map(_.added(note, scopes)).orElse(Some(ScoNote(note, 1, scopes)))
        )
        case tag: Tag => tags.updateWith(tag)(
          _.map(_.added(scopes)).orElse(Some(ScoTag(tag, 1, scopes)))
        )
        case status: Status => statuses.updateWith(status.group)(
          _.map(descriptionOrdering.max(_, status)).orElse(Some(status))
        )
        case Metadata.CreatedAt(timestamp) => createdAt = Some(createdAt.fold(timestamp)(current => if (timestamp.isBefore(current)) timestamp else current))
        case Metadata.LastModified(timestamp) => lastModified = Some(lastModified.fold(timestamp)(current => if (timestamp.isAfter(current)) timestamp else current))
        case _ =>
      }
    }
    new DescribedConcept(id, labels, notes.values.toList, tags.values.toList, statuses.values.toList, createdAt, lastModified)
  }

  private val instantOrdering: Ordering[Instant] = Ordering.fromLessThan[Instant](_.isBefore(_))
  private val optionalInstantOrdering: Ordering[Option[Instant]] = Ordering.Option(instantOrdering)

  private val descriptionOrdering: Ordering[Description] = Ordering.by[Description, Option[Instant]] {
    case x: Description.WithTimestamp => x.timestamp
    case _ => None
  }(optionalInstantOrdering)

  case class ScoNote(note: Note, score: Int, scopes: Set[Scope]) {
    def added(note: Note, scopes: Set[Scope]): ScoNote = {
      val mergedMetadata = Iterator(note, this.note).collect {
        case x: Note.Text => x.metadata
      }.foldLeft(Set.empty[String])(_ ++ _)
      ScoNote(descriptionOrdering.max(this.note, note) match {
        case x: Note.Text => x.copy(metadata = mergedMetadata)
        case x => x
      }, score + 1, this.scopes ++ scopes)
    }
  }

  case class ScoTag(tag: Tag, score: Int, scopes: Set[Scope]) {
    def added(scopes: Set[Scope]): ScoTag = ScoTag(tag, score + 1, scopes ++ scopes)
  }

}
