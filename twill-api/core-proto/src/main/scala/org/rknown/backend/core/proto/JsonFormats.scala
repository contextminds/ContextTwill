package org.rknown.backend.core.proto

import org.apache.jena.riot.RDFFormat
import org.rknown.backend.core.http.formats.NoReader
import org.rknown.backend.core.protobuf.models.data.RelationType
import org.rknown.backend.core.protobuf.models.ml.{Kg, KgEntity, KgId, KgMetadata, KgRelation}
import org.rknown.backend.core.protobuf.services.{DocToGraphResult, MapResourcesReply, ResourceMapping, SimilarResource}
import org.rknown.backend.core.rdf.Triple.RdfTripleStar
import org.rknown.backend.core.rdf.{Ontology, TripleItem}
import org.rknown.backend.core.util.IterableOps.PimpedIterableOnce
import spray.json.DefaultJsonProtocol._
import spray.json._

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object JsonFormats {

  implicit val KgIdJsonFormat: RootJsonFormat[KgId] = new RootJsonFormat[KgId] with NoReader[KgId] {
    def write(obj: KgId): JsValue = obj.value match {
      case KgId.Value.Empty => JsNull
      case KgId.Value.Number(value) => JsNumber(value)
      case KgId.Value.Uri(value) => JsString(value)
    }
  }

  implicit val RelationTypeJsonFormat: RootJsonFormat[RelationType] = new RootJsonFormat[RelationType] with NoReader[RelationType] {
    def write(obj: RelationType): JsValue = JsString(obj.name)
  }

  implicit val KgEntityMetadataJsonFormat: RootJsonFormat[Seq[KgMetadata]] = new RootJsonFormat[Seq[KgMetadata]] with NoReader[Seq[KgMetadata]] {
    def write(obj: Seq[KgMetadata]): JsValue = JsObject(obj.map(x => x.key -> (x.value match {
      case KgMetadata.Value.Empty => JsNull
      case KgMetadata.Value.Text(value) => value.toJson
      case KgMetadata.Value.Id(value) => value.toJson
    })): _*)
  }

  implicit val KgEntityJsonFormat: RootJsonFormat[KgEntity] = new RootJsonFormat[KgEntity] with NoReader[KgEntity] {
    def write(obj: KgEntity): JsValue = JsObject(
      "id" -> obj.id.toJson,
      "name" -> obj.name.toJson,
      "stags" -> obj.stags.toJson,
      "tags" -> obj.tags.toJson,
      "desc" -> obj.desc.toJson,
      "metadata" -> obj.metadata.toJson
    )
  }

  implicit val KgRelationJsonFormat: RootJsonFormat[KgRelation] = new RootJsonFormat[KgRelation] with NoReader[KgRelation] {
    def write(obj: KgRelation): JsValue = JsObject(
      "sourceId" -> obj.sourceId.toJson,
      "targetId" -> obj.targetId.toJson,
      "name" -> obj.name.toJson
    )
  }

  implicit val KgJsonFormat: RootJsonFormat[Kg] = new RootJsonFormat[Kg] with NoReader[Kg] {
    def write(obj: Kg): JsValue = JsObject(
      "entities" -> obj.entities.toJson,
      "relations" -> obj.relations.toJson
    )
  }

  implicit val DocToGraphResultJsonFormat: RootJsonFormat[DocToGraphResult] = new RootJsonFormat[DocToGraphResult] with NoReader[DocToGraphResult] {
    def write(obj: DocToGraphResult): JsValue = {
      val kgJson = obj.kg.toJson
      if (obj.summary.isEmpty) {
        kgJson
      } else {
        JsObject(kgJson.asJsObject.fields + ("summary" -> obj.summary.toJson))
      }
    }
  }

  val MapResourcesReplyJsonLdFormat: RootJsonFormat[MapResourcesReply] = new RootJsonFormat[MapResourcesReply] with NoReader[MapResourcesReply] {
    def write(obj: MapResourcesReply): JsValue = {
      val jsonld = obj.mappedResources.iterator.collect {
        case ResourceMapping(Some(KgId(KgId.Value.Uri(sourceUri), _)), targetUri, targetLabel, _) => (TripleItem.LongUri(sourceUri), TripleItem.LongUri(targetUri), targetLabel)
      }.groupByMap(_._1)(x => x._2 -> x._3).iterator.flatMap {
        case (source, targets) => targets.iterator.zipWithIndex.flatMap {
          case ((target, label), i) =>
            Iterator(target.toTriple(label)) ++
              source.toTriple(Ontology.`owl:sameAs`, target).annotate(Ontology.`cm:order` -> TripleItem.Number(i)).iterator
        }
      }.toSet[RdfTripleStar].data(RDFFormat.JSONLD_PRETTY, reification = true)
      JsonParser(ParserInput(jsonld))
    }
  }

  val MapResourcesReplyCompactFormat: RootJsonFormat[MapResourcesReply] = new RootJsonFormat[MapResourcesReply] with NoReader[MapResourcesReply] {
    def write(obj: MapResourcesReply): JsValue = {
      JsArray(obj.mappedResources.iterator.map(x => JsObject(
        "sourceId" -> x.sourceId.toJson,
        "targetUri" -> x.targetUri.toJson,
        "targetLabel" -> x.targetLabel.toJson
      )).toVector)
    }
  }

  implicit val SimilarResourceJsonFormat: RootJsonFormat[SimilarResource] = new RootJsonFormat[SimilarResource] with NoReader[SimilarResource] {
    def write(obj: SimilarResource): JsValue = JsObject(
      "resourceUri" -> obj.resourceUri.toJson,
      "snippet" -> obj.snippet.toJson,
      "similarity" -> obj.similarity.toJson,
      "rrfScore" -> obj.rrfScore.toJson
    )
  }

}