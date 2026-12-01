package org.rknown.backend.core.models

import org.rknown.backend.core.models.data.Tag
import org.rknown.backend.core.rdf.TripleItem

case class FulltextResultItem(resource: TripleItem.PrefixedUri, labels: Seq[TripleItem.Text], scopes: Set[Scope], tags: Set[Tag], score: Double) {
  def +(x: FulltextResultItem): FulltextResultItem = FulltextResultItem(resource, (labels ++ x.labels).distinct, scopes ++ x.scopes, tags ++ x.tags, score + x.score)
}

object FulltextResultItem {

  case class Wiki(uri: String, title: String, snippet: String)

}