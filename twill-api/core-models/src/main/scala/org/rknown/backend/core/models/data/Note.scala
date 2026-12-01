package org.rknown.backend.core.models.data

import org.rknown.backend.core.rdf.TripleItem

import java.time.Instant

/**
  * Created by Vaclav Zeman on 11. 8. 2020.
  */
sealed trait Note extends Description

object Note {

  case class Text(subject: Option[Text.SubjectWithUri], body: String, lang: Option[String], timestamp: Option[Instant], metadata: Set[String]) extends Note with Description.WithTimestamp {
    def fieldsWithoutTimestamp: Iterator[Any] = Iterator(subject, body, lang)

    def singleMetadata: String = metadata.headOption.getOrElse("")
  }

  object Text {
    case class SubjectWithUri(uri: TripleItem.Uri, label: Option[String] = None)
  }

  case class Image(url: String) extends Note

}
