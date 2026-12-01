package org.rknown.backend.data.fulltext

import org.rknown.backend.core.models
import org.rknown.backend.core.models.data.Tag
import org.rknown.backend.core.models._
import org.rknown.backend.core.rdf.TripleItem
import spray.json.DefaultJsonProtocol._
import spray.json._

/**
  * Created by Vaclav Zeman on 5. 12. 2018.
  */
object CompanionFulltextResultItem {

  class JsonReaders(user: User, scopes: Set[Scope], permissions: Permissions) {
    implicit val fulltextResultItemSeqJsonReader: RootJsonReader[(Int, IndexedSeq[models.FulltextResultItem])] = (json: JsValue) => json.asJsObject.fields.get("hits").collect {
      case JsObject(fields) => fields.get("total").flatMap(_.asJsObject.fields.get("value").map(_.convertTo[Int])).getOrElse(0) -> fields.get("hits").collect {
        case JsArray(items) => items.map(_.convertTo[models.FulltextResultItem])
      }.getOrElse(Vector.empty)
    }.getOrElse(0 -> Vector.empty)

    private def getLabel(x: String): TripleItem.Text = {
      val TextPattern = "\"(.*)\"(?:@(.+))?".r
      x match {
        case TextPattern(text, lang) => TripleItem.Text(text, Option(lang))
        case _ => TripleItem.Text(x, None)
      }
    }

    private def arrayOrString(jsValue: JsValue): Vector[String] = {
      jsValue match {
        case JsString(x) => Vector(x)
        case x: JsArray => x.elements.map(_.convertTo[String])
        case _ => Vector.empty
      }
    }

    implicit val fulltextResultItemJsonReader: RootJsonReader[models.FulltextResultItem] = (json: JsValue) => {
      val fields = json.asJsObject.fields
      val sourceFields = fields("_source").asJsObject.fields
      val resource = TripleItem(fields("_id").convertTo[String]).asInstanceOf[TripleItem.Uri].decoded
      //val lang = fields("_index").convertTo[String].stripPrefix(Fulltext.labelsIndexName).stripPrefix("_")
      val labels = arrayOrString(sourceFields("labelMain")).map(getLabel)
      val workspaces = sourceFields.get("workspaces").map(arrayOrString).iterator.flatten.map(Id.Name).toSet
      val folders = sourceFields.get("folders").map(arrayOrString).iterator.flatten.map(Id.Name).toSet
      //tags are returned only for dbpedia, for others it is unsafe (secret tag)
      //val tags = sourceFields.get("tags").map(arrayOrString).getOrElse(Vector.empty).iterator.map(Tag.Simple).toSet
      val semanticTags = sourceFields.get("stags").map(arrayOrString).getOrElse(Vector.empty).iterator.map(Tag.Semantic(_)).toSet
      val coveredScopes: Set[Scope] = Iterator(
        sourceFields.get("private").iterator.map(_.convertTo[Boolean]).filter(x => !x).map(_ => Scope.Public),
        sourceFields.get("owners").iterator.map(arrayOrString).filter(x => user.optId1.map(_.name).exists(x.contains(_))).map(_ => Scope.User),
        sourceFields.get("viewers").iterator.map(arrayOrString).filter(_.contains(user.email.email)).map(_ => Scope.User),
        scopes.iterator.filter {
          case Scope.Workspace(id) => workspaces(id) && permissions.workspaces.get(id).exists(workspace =>
            workspace.role >= Role.Admin || folders.exists(x => workspace.folders.contains(x))
          )
          case _ => false
        },
        scopes.iterator.filter {
          case Scope.Folder(workspace, id) => folders(id) && workspaces(workspace) && permissions.workspaces.get(workspace).exists { workspace =>
            workspace.role >= Role.Admin || workspace.folders.contains(id)
          }
          case _ => false
        }
      ).flatten.filter(scopes).toSet
      models.FulltextResultItem(
        resource.toPrefixed(),
        labels,
        coveredScopes,
        semanticTags.asInstanceOf[Set[Tag]],
        sourceFields.get("relevance").map(_.convertTo[Double]).getOrElse(0.0)
        /*Functor(fields("_score")).map {
          case JsNumber(x) => x.toDouble
          case JsNumber(x) => x.toDouble
          case _ => sourceFields.get("relevance").map(_.convertTo[Double]).getOrElse(0.0)
        }()*/
      )
    }
  }

}
