package org.rknown.backend.data.fulltext

import org.rknown.backend.core.http.formats.JsonSelector.PimpedJsValue
import org.rknown.backend.core.models.Path.RelatedTag
import org.rknown.backend.core.models.data.Tag
import spray.json.{JsValue, RootJsonReader, deserializationError}
import spray.json.DefaultJsonProtocol._

object CompanionFulltextRelatedTag {

  implicit val fulltextRelatedTagJsonReader: RootJsonReader[RelatedTag] = (json: JsValue) => {
    val sel = json.toSelector
    (for {
      tag <- sel("key").to[String]
      freq <- sel("doc_count").to[Int]
    } yield {
      RelatedTag(Tag.Simple(tag), freq)
    }).getOrElse(deserializationError(s"Related tag deserialization error:\n${json.prettyPrint}"))
  }

  implicit val fulltextRelatedTagSeqJsonReader: RootJsonReader[IndexedSeq[RelatedTag]] = (json: JsValue) => {
    json.toSelector("aggregations")("tags")("buckets").toTypedIterable[RelatedTag].toIndexedSeq
  }

}