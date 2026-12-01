package org.rknown.backend.core.http

import com.typesafe.config.ConfigMemorySize
import com.typesafe.scalalogging.Logger
import org.apache.pekko
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.ActorRef
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.StatusCodes._
import org.apache.pekko.http.scaladsl.model._
import org.apache.pekko.http.scaladsl.model.headers._
import org.apache.pekko.http.scaladsl.server.AuthenticationFailedRejection.{CredentialsMissing, CredentialsRejected}
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server._
import org.apache.pekko.stream.BufferOverflowException
import org.rknown.backend.core.Conf
import org.rknown.backend.core.http.Server.Command
import org.rknown.backend.core.http.Server.Command.{Started, Stop}
import org.rknown.backend.core.http.util.BasicDirectives.logResponseTime
import org.rknown.backend.core.http.util.{BasicRejections, ConcurrentRequestsCounter, BasicExceptions => RestExceptions}
import org.rknown.backend.core.util.BasicExceptions.ServiceUnavailable
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.util.{BasicExceptions => CoreExceptions}
import spray.json.{DeserializationException, JsObject, JsString}

import java.util.concurrent.TimeoutException
import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.language.postfixOps
import scala.util.Try

/**
  * Created by Vaclav Zeman on 13. 8. 2017.
  */
class Server(system: ActorRef[Command], route: Route, serverConf: ServerConf)(implicit untypedSystem: pekko.actor.ActorSystem, ec: ExecutionContext, crc: ConcurrentRequestsCounter) {

  import serverConf._

  private val bindingPromise = Promise[Http.ServerBinding]()

  private final lazy val rootRoute: Route = Server.rootRoute(rootPath, route)

  def stop(): Unit = bindingPromise.future.foreach { serverBinding =>
    serverBinding.unbind().logFailed().foreach(_ => system ! Stop)
  }

  def bind(): Unit = try {
    val bindingFuture = Http().newServerAt(host, port).bind(rootRoute)
    bindingFuture.foreach { _ =>
      println(s"Server online at http://$host:$port/$rootPath")
    }
    bindingFuture.foreach { serverBinding =>
      bindingPromise.success(serverBinding)
      serverBinding.addToCoordinatedShutdown(hardTerminationDeadline = 10 seconds)
      system ! Started(rootRoute)
    }
    CoordinatedShutdown(untypedSystem).addTask(
      CoordinatedShutdown.PhaseServiceUnbind, "http_shutdown") { () =>
      println("Server shutting down started.")
      system ! Stop
      Future.successful(Done)
    }
  } catch {
    case th: Throwable =>
      system ! Stop
      throw th
  }

}

object Server {

  private val hasLogErrorResponse = Conf[Boolean]("cm.http.server.log-error-response").value
  val maxUploadingFileSize: Long = Conf[ConfigMemorySize]("cm.http.server.max-uploading-size").value.toBytes

  sealed trait Command

  object Command {

    case object Stop extends Command

    case class Started(route: Route) extends Command

  }

  def apply(system: ActorRef[Command], route: Route, serverConf: ServerConf)(implicit untypedSystem: pekko.actor.ActorSystem, ec: ExecutionContext, crc: ConcurrentRequestsCounter): Server = new Server(system, route, serverConf)

  private val logger = Logger[Server]

  private def logErrorResponse(code: String, msg: String, status: Int): Unit = {
    if (hasLogErrorResponse) logger.warn(s"[Error response] $status [$code] [$msg]")
  }

  private def completeErrorMessage(code: String, msg: String, status: Int = 400, headers: Seq[HttpHeader] = Nil): Route = ctx => {
    if (status != 404) logErrorResponse(code, msg, status)
    implicit val ec: ExecutionContext = ctx.executionContext
    Future.fromTry(Try(ctx.request.entity.withSizeLimit(maxUploadingFileSize).discardBytes(ctx.materializer).future()))
      .flatten
      .recover {
        case x: java.lang.IllegalStateException if x.getMessage.contains("cannot be materialized more than once") => Done
      }.flatMap { _ =>
        val jsObject = JsObject("code" -> JsString(code), "message" -> JsString(msg))
        if (headers.isEmpty) {
          ctx.complete((status, jsObject))
        } else {
          ctx.complete((status, headers, jsObject))
        }
      }
  }

  private def completeErrorMessage(code: StatusCode): Route = completeErrorMessage(code, code.reason())

  private def completeErrorMessage(code: StatusCode, msg: String): Route = completeErrorMessage(code.value, msg, code.intValue())

  private def completeErrorMessage(code: StatusCode, headers: Seq[HttpHeader], msg: String): Route = completeErrorMessage(code.value, msg, code.intValue(), headers)

  private val rejectionHandler = RejectionHandler.newBuilder().handle {
      case BasicRejections.NotFoundRejection => completeErrorMessage(NotFound.value, "The requested resource could not be found.", 404)
      case RestExceptions.ValidationException(code, msg) => completeErrorMessage(code, msg)
    }.handleAll[SchemeRejection] { rejections =>
      val schemes = rejections.map(_.supported).mkString(", ")
      completeErrorMessage(BadRequest, "Uri scheme not allowed, supported schemes: " + schemes)
    }.handleAll[MethodRejection] { rejections =>
      val (methods, names) = rejections.map(r => r.supported -> r.supported.name).unzip
      completeErrorMessage(MethodNotAllowed, List(Allow(methods)), "HTTP method not allowed, supported methods: " + names.mkString(", "))
    }.handle {
      case AuthorizationFailedRejection =>
        completeErrorMessage(Forbidden, "The supplied authentication is not authorized to access this resource")
    }.handle {
      case MalformedFormFieldRejection(name, msg, _) =>
        completeErrorMessage(BadRequest, "The form field '" + name + "' was malformed:\n" + msg)
    }.handle {
      case MalformedHeaderRejection(headerName, msg, _) =>
        completeErrorMessage(BadRequest, s"The value of HTTP header '$headerName' was malformed:\n" + msg)
    }.handle {
      case MalformedQueryParamRejection(name, msg, _) =>
        completeErrorMessage(BadRequest, "The query parameter '" + name + "' was malformed:\n" + msg)
    }.handle {
      case MalformedRequestContentRejection(msg, throwable) =>
        val rejectionMessage = "The request content was malformed:\n" + msg
        throwable match {
          case _: EntityStreamSizeException => completeErrorMessage(ContentTooLarge, rejectionMessage)
          case _ => completeErrorMessage(BadRequest, rejectionMessage)
        }
    }.handle {
      case MissingCookieRejection(cookieName) =>
        completeErrorMessage(BadRequest, "Request is missing required cookie '" + cookieName + '\'')
    }.handle {
      case MissingFormFieldRejection(fieldName) =>
        completeErrorMessage(BadRequest, "Request is missing required form field '" + fieldName + '\'')
    }.handle {
      case MissingHeaderRejection(headerName) =>
        completeErrorMessage(BadRequest, "Request is missing required HTTP header '" + headerName + '\'')
    }.handle {
      case MissingAttributeRejection(x) =>
        completeErrorMessage(InternalServerError, s"Missing attribute '${x.name}.''")
    }.handle {
      case InvalidOriginRejection(allowedOrigins) =>
        completeErrorMessage(Forbidden, s"Allowed `Origin` header values: ${allowedOrigins.mkString(", ")}")
    }.handle {
      case MissingQueryParamRejection(paramName) =>
        completeErrorMessage(NotFound, "Request is missing required query parameter '" + paramName + '\'')
    }.handle {
      case InvalidRequiredValueForQueryParamRejection(paramName, requiredValue, _) =>
        completeErrorMessage(NotFound, s"Request is missing required value '$requiredValue' for query parameter '$paramName'")
    }.handle {
      case RequestEntityExpectedRejection =>
        completeErrorMessage(BadRequest, "Request entity expected but not supplied")
    }.handle {
      case TooManyRangesRejection(_) =>
        completeErrorMessage(RangeNotSatisfiable, "Request contains too many ranges")
    }.handle {
      case CircuitBreakerOpenRejection(_) =>
        completeErrorMessage(ServiceUnavailable)
    }.handle {
      case UnsatisfiableRangeRejection(unsatisfiableRanges, actualEntityLength) =>
        completeErrorMessage(RangeNotSatisfiable, List(`Content-Range`(ContentRange.Unsatisfiable(actualEntityLength))),
          unsatisfiableRanges.mkString("None of the following requested Ranges were satisfiable:\n", "\n", ""))
    }.handleAll[AuthenticationFailedRejection] { rejections =>
      val rejectionMessage = rejections.head.cause match {
        case CredentialsMissing => "The resource requires authentication, which was not supplied with the request"
        case CredentialsRejected => "The supplied authentication is invalid"
      }
      // Multiple challenges per WWW-Authenticate header are allowed per spec,
      // however, it seems many browsers will ignore all challenges but the first.
      // Therefore, multiple WWW-Authenticate headers are rendered, instead.
      //
      // See https://code.google.com/p/chromium/issues/detail?id=103220
      // and https://bugzilla.mozilla.org/show_bug.cgi?id=669675
      val authenticateHeaders = rejections.map(r => `WWW-Authenticate`(r.challenge))
      completeErrorMessage(Unauthorized, authenticateHeaders, rejectionMessage)
    }.handleAll[UnacceptedResponseContentTypeRejection] { rejections =>
      val supported = rejections.flatMap(_.supported)
      val msg = supported.map(_.format).mkString("Resource representation is only available with these types:\n", "\n", "")
      completeErrorMessage(NotAcceptable, msg)
    }.handleAll[UnacceptedResponseEncodingRejection] { rejections =>
      val supported = rejections.flatMap(_.supported)
      completeErrorMessage(NotAcceptable, "Resource representation is only available with these Content-Encodings:\n" +
        supported.map(_.value).mkString("\n"))
    }.handleAll[UnsupportedRequestContentTypeRejection] { rejections =>
      val unsupported = rejections.find(_.contentType.isDefined).flatMap(_.contentType).fold("")(" [" + _ + "]")
      val supported = rejections.flatMap(_.supported).mkString(" or ")
      val expected =
        if (supported.isEmpty) ""
        else " Expected:\n" + supported

      completeErrorMessage(UnsupportedMediaType, s"The request's Content-Type$unsupported is not supported.$expected")
    }.handleAll[UnsupportedRequestEncodingRejection] { rejections =>
      val supported = rejections.map(_.supported.value).mkString(" or ")
      completeErrorMessage(BadRequest, "The request's Content-Encoding is not supported. Expected:\n" + supported)
    }.handle { case ExpectedWebSocketRequestRejection => completeErrorMessage(BadRequest, "Expected WebSocket Upgrade request") }
    .handleAll[UnsupportedWebSocketSubprotocolRejection] { rejections =>
      val supported = rejections.map(_.supportedProtocol)
      completeErrorMessage(
        BadRequest,
        s"None of the websocket subprotocols offered in the request are supported. Supported are ${supported.map("'" + _ + "'").mkString(",")}.")
    }
    .handle { case ValidationRejection(msg, _) => completeErrorMessage(BadRequest, msg) }
    .handle { case x => sys.error("Unhandled rejection: " + x) }
    .handleNotFound {
      completeErrorMessage(NotFound, "The requested resource could not be found.")
    }.result()
  //    .result().result().withFallback(RejectionHandler.default.mapRejectionResponse {
  //    case res@HttpResponse(status, _, ent: HttpEntity.Strict, _) =>
  //      val message = ent.data.utf8String.replaceAll("\"", """\"""")
  //      logErrorResponse(status.value, message, status.intValue())
  //      res.withEntity(HttpEntity(ContentTypes.`application/json`, s"""{ "code": "${status.value}", "message": "$message"}"""))
  //    case x => x
  //  })

  private val grpcExceptions = Set("GrpcServiceException", "StatusRuntimeException")


  private val exceptionHandler = ExceptionHandler {
    case CoreExceptions.ValidationException(code, msg) => completeErrorMessage(code, msg)
    case th@CoreExceptions.ServiceException(name, code, message, statusCode) =>
      if (statusCode.intValue() == 500) {
        logger.error(th.getMessage, th)
      }
      completeErrorMessage(name, s"$code: $message", statusCode)
    case x: CoreExceptions.QuotaExceeded => completeErrorMessage("QuotaExceeded", x.getMessage, 402)
    case x@CoreExceptions.Conflict(_, _, revision) => completeErrorMessage(StatusCodes.Conflict, List(RawHeader("Revision", revision)), x.getMessage)
    case RestExceptions.ValidationException(code, msg) => completeErrorMessage(code, msg)
    case x: RestExceptions.ExclusiveAccessException => completeErrorMessage(Conflict, x.getMessage)
    case th@RestExceptions.StatusCodeException(statusCode) =>
      if (statusCode.intValue() == 500) {
        logger.error(th.getMessage, th)
      }
      completeErrorMessage(statusCode.reason(), statusCode.defaultMessage(), statusCode.intValue())
    case BasicRejections.NotFoundRejection => completeErrorMessage("NotFound", BasicRejections.NotFoundRejection.getMessage, 404)
    case DeserializationException(msg, _, _) => completeErrorMessage(CoreExceptions.ValidationException.InvalidInputData.code, msg)
    case BufferOverflowException(msg) => completeErrorMessage("TooManyRequests", msg, 503)
    case th: TimeoutException => completeErrorMessage("Timeout", th.getMessage, 503)
    case th: ServiceUnavailable =>
      logger.error(th.getMessage, th)
      completeErrorMessage("ServiceUnavailable", th.getMessage, 503)
    case th: CoreExceptions.NotImplementedException => completeErrorMessage("NotImplemented", th.getMessage, 501)
    case th: IllegalArgumentException => completeErrorMessage(CoreExceptions.ValidationException.InvalidInputData.code, th.getMessage)
    case th if grpcExceptions(th.getClass.getSimpleName) && th.getMessage.startsWith("INVALID_ARGUMENT") => completeErrorMessage("InvalidArgument", th.getMessage)
    case th if grpcExceptions(th.getClass.getSimpleName) && th.getMessage.startsWith("UNAVAILABLE") =>
      logger.error(th.getMessage, th)
      completeErrorMessage("ServiceUnavailable", th.getMessage, 503)
    case th if grpcExceptions(th.getClass.getSimpleName) && th.getMessage.startsWith("RESOURCE_EXHAUSTED") => completeErrorMessage("QuotaExceeded", th.getMessage, 402)
    case th if grpcExceptions(th.getClass.getSimpleName) && th.getMessage.startsWith("NOT_FOUND") => completeErrorMessage("NotFound", BasicRejections.NotFoundRejection.getMessage, 404)
    case th if grpcExceptions(th.getClass.getSimpleName) && th.getMessage.startsWith("UNIMPLEMENTED") => completeErrorMessage("NotImplemented", th.getMessage, 501)
    case th =>
      logger.error(th.getMessage, th)
      completeErrorMessage(th.getClass.getSimpleName, th.getMessage, 500)
  }

  private def jsonToUtf8JsonEntity(responseEntity: ResponseEntity): ResponseEntity = if (responseEntity.contentType.mediaType == MediaTypes.`application/json`) {
    responseEntity.withContentType(ContentType.WithCharset(MediaType.applicationWithOpenCharset("json"), HttpCharsets.`UTF-8`))
  } else {
    responseEntity
  }

  private def rootRoute(rootPath: String, route: Route)(implicit crc: ConcurrentRequestsCounter, ec: ExecutionContext): Route = {
    pathPrefix(rootPath) {
      decodeRequest {
        encodeResponse {
          extractRequest { request =>
            respondWithHeaders(
              List(
                request.header[`Access-Control-Request-Headers`].map(x => `Access-Control-Allow-Headers`(x.headers)),
                request.header[`Access-Control-Request-Method`].map(x => `Access-Control-Allow-Methods`(x.method)),
                request.header[`Access-Control-Expose-Headers`].map(x => `Access-Control-Expose-Headers`(x.headers)),
                Some(`Access-Control-Allow-Credentials`(true)),
                Some(`Access-Control-Allow-Origin`.*)
              ).flatten
            ) {
              mapResponseEntity(jsonToUtf8JsonEntity) {
                extractClientIP { ip =>
                  logResponseTime(ip, crc) {
                    handleRejections(rejectionHandler) {
                      handleExceptions(exceptionHandler) {
                        extractMethod {
                          case HttpMethods.OPTIONS => complete("")
                          case _ => route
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
    }
  }

}
