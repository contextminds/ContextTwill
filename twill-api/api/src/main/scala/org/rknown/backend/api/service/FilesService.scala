package org.rknown.backend.api.service

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.headers
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.attachmentNameRegexp
import org.rknown.backend.api.operations.GraphOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.FilesService.{compressionRequestTimeout, fileMutationLockEnvironment}
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.Conf
import org.rknown.backend.core.http.Server
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.BasicExceptions.ExclusiveAccessException
import org.rknown.backend.core.http.util.HttpValidation.nur2HttpValidation
import org.rknown.backend.core.http.util.Trimmed._string2TNR
import org.rknown.backend.core.models.{Graph, Scope, User}
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.util.KeyLock

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.language.postfixOps

class FilesService(optimizationRequestTimeout: FiniteDuration = 2.minutes)
                  (implicit ec: ExecutionContext, system: ActorSystem[_], graphToGraphOps: Graph => GraphOps) {
  /** Tie release to the operation Future, which remains active after an HTTP request timeout. */
  private def mutationLock[T](graph: Graph, fileName: String)(operation: => Future[T]): Future[T] = {
    val key = s"${graph.id}/$fileName"
    KeyLock.tryLockFuture(fileMutationLockEnvironment, key)(operation).flatMap {
      case Some(value) => Future.successful(value)
      case None => Future.failed(ExclusiveAccessException(fileMutationLockEnvironment, key))
    }
  }

  val route: Route = namedPathPrefix("files", "files") {
    attributes[Graph].apply { graph =>
      pathEnd {
        get(complete(graph.getFiles))
      } ~ pathPrefix(attachmentNameRegexp) { fileName =>
        pathEnd {
          Files.downloadRoute(
            range => graph.downloadFile(fileName, range),
            Some(() => graph.getFileInfo(fileName)),
            withRanges = true,
            List(headers.`Cache-Control`(headers.CacheDirectives.`max-age`(604800)))
          ) ~ writeRoute(graph, fileName)
        } ~ namedPath("create-graph", "ml") {
          post {
            withRequestTimeout(1 minute) {
              formFields("scope".vtrim.validate(CommonValidators.NonEmptyDefaultLength).*, "mapping".as[Boolean].?, "options".?) { (scopes, mapping, options) =>
                attributes[User].apply { user =>
                  user.mustBeLogged {
                    complete(graph.createGraphFromFile(user, fileName, scopes.iterator.flatMap(Scope(_)).toSet, mapping.getOrElse(true), options.getOrElse("")))
                  }
                }
              }
            }
          }
        } ~ optimizedPdfRoute(graph, fileName) ~ compressedRoute(graph, fileName)
      }
    }
  }

  private def optimizedPdfRoute(graph: Graph, fileName: String): Route = namedPath("optimized-pdf", "files") {
    get {
      complete(graph.getOptimizedPdfFiles(fileName))
    } ~ delete {
      attributes[User].apply { user =>
        user.mustBeEditor(graph) {
          complete(mutationLock(graph, fileName)(graph.deleteAllOptimizedFiles(fileName)))
        }
      }
    } ~ post {
      withRequestTimeout(optimizationRequestTimeout) {
        formFields("maxDocSize".as[Long], "maxPages".as[Int], "overlappingPages".as[Int].?) { (maxDocSize, maxPages, overlappingPages) =>
          attributes[User].apply { user =>
            user.mustBeEditor(graph) {
              complete(mutationLock(graph, fileName)(graph.optimizeFileToPdf(fileName, maxDocSize, maxPages, overlappingPages)))
            }
          }
        }
      }
    }
  }

  private def compressedRoute(graph: Graph, fileName: String): Route = namedPath("compressed", "files") {
    get {
      rejectEmptyResponseWith404(complete(graph.getCompressedFile(fileName)))
    } ~ delete {
      attributes[User].apply { user =>
        user.mustBeEditor(graph) {
          complete(mutationLock(graph, fileName)(graph.deleteCompressedFile(fileName)))
        }
      }
    } ~ post {
      withRequestTimeout(compressionRequestTimeout) {
        formFields("maxOutputTokens".as[Int], "maxOutputTokensPerChunk".as[Int], "options".?) { (maxOutputTokens, maxOutputTokensPerChunk, options) =>
          attributes[User].apply { user =>
            user.mustBeEditor(graph) {
              complete(mutationLock(graph, fileName)(graph.compressFile(fileName, maxOutputTokens, maxOutputTokensPerChunk, options.getOrElse(""))))
            }
          }
        }
      }
    }

  }

  private def writeRoute(graph: Graph, fileName: String): Route = put {
    attributes[User].apply { user =>
      user.mustBeEditor(graph) {
        withSizeLimit(Server.maxUploadingFileSize) {
          withoutRequestTimeout {
            Files.uploadRoute((entity, _) => mutationLock(graph, fileName) {
              graph.deleteFile(fileName).flatMap(_ => graph.uploadFile(fileName, entity.contentType, entity.contentLengthOption.get, entity.dataBytes))
            })
          }
        }
      }
    }
  } ~ delete {
    attributes[User].apply { user =>
      user.mustBeEditor(graph) {
        rejectEmptyResponseWith404(complete(mutationLock(graph, fileName)(graph.deleteFile(fileName))))
      }
    }
  }
}

object FilesService {
  private val fileMutationLockEnvironment = "graph-file-mutation"
  private val compressionRequestTimeout = Conf[FiniteDuration]("cm.compression.request-timeout").value
}
