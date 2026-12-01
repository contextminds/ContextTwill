package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.maxMapContentLength
import org.rknown.backend.api.operations.DataOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.utils.CustomDirectives.revision
import org.rknown.backend.api.utils.CustomMarshalling._
import org.rknown.backend.core.http.formats.RdfFormats._
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.marshaller.RdfMarshallers._
import org.rknown.backend.core.http.marshaller.RdfUnmarshallers._
import org.rknown.backend.core.http.util.BasicDirectives.{attributes, namedPath}
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.{Graph, User}

import scala.concurrent.duration.DurationInt
import scala.language.postfixOps

/**
 * Created by Vaclav Zeman on 14. 11. 2017.
 */
class DataService(implicit userToDataOps: User => DataOps) {

  val route: Route = namedPath("data", "data") {
    attributes[User, Graph].apply { (user, graph) =>
      get {
        complete(user.getData(graph))
      } ~ post {
        user.mustBeEditor(graph) {
          withSizeLimit(maxMapContentLength) {
            withRequestTimeout(3 minutes) {
              revision { rev =>
                parameter("waitForIndexing".as[Boolean].?(false)) { waitForIndexing =>
                  entity(as[ImmutableModel]) { model =>
                    complete(user.insertData(graph, model, rev.getOrElse(-1L), rev.isEmpty, waitForIndexing))
                  }
                }
              }
            }
          }
        }
      }
    }
  }

}