package org.rknown.backend.api.operations.remote

import org.apache.jena.riot.Lang
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.{StringOps, UserOps}
import org.rknown.backend.core.models._
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.MLFormats.docToGraphStatusProtoFormat
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.proto.RdfFormats.triplesToKgProtoReader
import org.rknown.backend.core.protobuf.models.ml.Kg
import org.rknown.backend.core.protobuf.services._
import org.rknown.backend.core.rdf.Triple.PimpedRawData
import spray.json.JsValue

import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 21. 11. 2017.
  */
class DefaultStringOps(text: String)(implicit userToUserOps: User => UserOps, ec: ExecutionContext, services: Services) extends StringOps {

  def createGraph(user: User, scopes: Set[Scope], mapping: Boolean, options: String): Future[String] = {
    user.getPermissions.flatMap { permissions =>
      services.ml.api.docToGraph(DocToGraphRequest(
        DocToGraphRequest.Source.Text(text),
        Option(user).toProto,
        Option(permissions).toProto,
        scopes.toProto,
        mapping,
        options
      )).map(_.taskId)
    }
  }

  def createGraphStatus: Future[TaskStatus[DocToGraphResult, JsValue]] = {
    services.ml.api.docToGraphStatus(DocToGraphStatusRequest(text)).map(_.fromProto[TaskStatus[DocToGraphResult, JsValue]])
  }

  def alternativeGraphs(user: User, graphId: Option[Id.Name], scopes: Set[Scope], options: String): Future[MapResourcesReply] = {
    user.getPermissions.flatMap { permissions =>
      val kg = text.getBytes("UTF-8").triples(Lang.TURTLE).toProto[Kg]
      services.ml.api.mapResources(MapResourcesRequest(
        Some(kg),
        Option(user).toProto,
        Option(permissions).toProto,
        scopes.toProto,
        graphId.map(_.name).getOrElse(""),
        Nil,
        options = options
      ))
    }




//      services.ml.mapResources(MapResourcesRequest(
//
//      ))
//      col.iterator.flatMap(x =>
//        x.mainLabels.iterator.map(x.resource.toTriple) ++
//          x.scopes.iterator.map(scope => x.resource.toTriple(Ontology.`cm:scope`, TripleItem.Text(scope.value))) ++
//          sameAs.iterator.filter(x => x._1 != x._2).zipWithIndex.flatMap(x => x._1._1.toTriple(Ontology.`owl:sameAs`, x._1._2).annotate(Ontology.`cm:order` -> TripleItem.Number(x._2)))
//      ).toSet[RdfTripleStar].data(format, true)
//    }
//    user match {
//      case UserSession.Logged(user, accessToken) =>
//        user.getPermissions.flatMap(permissions => services.nlp.alternativeGraph().addHeader("Authorization", OAuth2BearerToken(accessToken.id).value).invoke(
//          AlternativeGraphRequest(UnsafeByteOperations.unsafeWrap(text.getBytes("utf-8")), Option(user).toProto, Option(permissions).toProto, scopes.toProto, locales.map(_.toString), options.toSeq)
//        ))
//      case _: UserSession.Anon =>
//        services.nlp.alternativeGraph(AlternativeGraphRequest(UnsafeByteOperations.unsafeWrap(text.getBytes("utf-8")), Option.empty[User].toProto, Option(Permissions.empty).toProto, scopes.toProto, locales.map(_.toString), options.toSeq))
//    }
  }
}