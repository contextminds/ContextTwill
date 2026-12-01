package org.rknown.backend.api.service

import com.typesafe.scalalogging.Logger
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model._
import org.apache.pekko.http.scaladsl.model.headers.RawHeader
import org.apache.pekko.http.scaladsl.server.{Directives, Route}
import org.apache.pekko.http.scaladsl.settings.ServerSettings
import org.apache.pekko.stream.{KillSwitches, Materializer, UniqueKillSwitch}
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source}
import org.apache.pekko.util.{ByteString, Timeout}
import org.rknown.backend.api.S3Background
import org.rknown.backend.api.actor.S3Uploads
import org.rknown.backend.api.s3._
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.pekko.actor.AsyncActorBuilder

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration._
import scala.util.{Failure, Success, Try}
import scala.util.control.NonFatal

/** A separate S3 wire protocol boundary, independent of REST authentication and marshalling. */
final class S3Service(storage: S3Storage, uploads: ActorRef[S3Uploads.Command], transfers: S3Transfers)
                     (implicit system: ActorSystem[_], ec: ExecutionContext) extends Directives {
  import S3Protocol._
  import S3Service._
  private val settings = storage.settings
  private val auth = new S3Authentication(settings)
  private val logger = Logger[S3Service]
  private implicit val mat: Materializer = Materializer(system)
  private implicit val timeout: Timeout = Timeout(settings.requestTimeout)
  private val stopping = new AtomicBoolean(false)

  private def objectContentType(request: HttpRequest): String =
    if (request.entity.contentType == ContentTypes.NoContentType) ContentTypes.`application/octet-stream`.toString()
    else request.entity.contentType.toString()

  def stop(): Unit = stopping.set(true)

  private final class Body(request: HttpRequest) {
    private val used = new AtomicBoolean(false)
    private val expired = new AtomicBoolean(false)
    def cancellationToken: AtomicBoolean = expired
    private var stream: Option[UniqueKillSwitch] = None
    private var expiration: () => Unit = () => ()
    def isExpired: Boolean = expired.get()
    def check(): Unit = if (isExpired) throw S3Error(503, "RequestTimeout", "The request timed out")
    def onExpiration(action: () => Unit): Unit = synchronized {
      expiration = action
      if (isExpired) action()
    }
    def expire(): Unit = synchronized {
      expired.set(true)
      stream.foreach(_.abort(S3Error(503, "RequestTimeout", "The request timed out")))
      expiration()
    }
    def source: Source[ByteString, Any] = {
      check()
      if (!used.compareAndSet(false, true)) throw new IllegalStateException("S3 entity already consumed")
      request.entity.withoutSizeLimit().dataBytes.viaMat(KillSwitches.single)(Keep.right).mapMaterializedValue { kill =>
        synchronized { stream = Some(kill); if (isExpired) kill.abort(S3Error(503, "RequestTimeout", "The request timed out")) }
        kill
      }
    }
    def cancelUnused(): Unit = if (used.compareAndSet(false, true)) {
      // Cancel immediately instead of draining an unbounded rejected request.
      request.entity.withoutSizeLimit().dataBytes.take(0).runWith(Sink.ignore)
    }
    def control(expected: S3ExpectedPayload, empty: Boolean = false): Future[ByteString] =
      source.runFold(ByteString.empty) { (bytes, chunk) =>
        if (chunk.length.toLong > settings.maxControlBodySize - bytes.length)
          throw S3Error(400, "EntityTooLarge", "The control document exceeds the configured limit")
        bytes ++ chunk
      }.map { bytes =>
        check()
        auth.verifyBytes(expected, bytes.toArray)
        if (empty && bytes.nonEmpty) throw invalid("This operation requires an empty request body")
        bytes
      }
  }

  val route: Route = extractRequest { request =>
    val requestId = id()
    val body = new Body(request)
    withRequestTimeout(settings.requestTimeout, _ => {
      body.expire()
      error(S3Error(503, "RequestTimeout", "The request timed out"), requestId, request.method == HttpMethods.HEAD)
    }) {
      val result = Try {
        if (stopping.get()) throw S3Error(503, "ServiceUnavailable", "S3 is shutting down")
        dispatch(request, body)
      }.fold(e => Future.failed[HttpResponse](e), value => value).recover {
        case e: S3Error => error(e, requestId, request.method == HttpMethods.HEAD)
        case _: EntityStreamSizeException => error(S3Error(400, "EntityTooLarge", "The request exceeds the configured limit"), requestId, request.method == HttpMethods.HEAD)
        case NonFatal(e) =>
          logger.error("S3 request failed; request ID " + requestId, e)
          error(S3Error(500, "InternalError", "The request could not be completed"), requestId, request.method == HttpMethods.HEAD)
      }.map { response =>
        body.cancelUnused()
        response.withHeaders(response.headers.filterNot(_.is("x-amz-request-id")) :+ RawHeader("x-amz-request-id", requestId))
      }
      complete(result)
    }
  }

  private def decoded(value: String): String = Try(URLDecoder.decode(value.replace("+", "%2B"), UTF_8.name()))
    .getOrElse(throw invalid("Invalid URL encoding"))
  private def identityPath(path: String): (String, Option[String]) = {
    val value = decoded(path.stripPrefix("/"))
    splitIdentity(value)
  }
  private def splitIdentity(value: String): (String, Option[String]) = {
    val index = value.indexOf('/')
    if (index < 0) value -> None
    else value.substring(0, index) -> Option(value.substring(index + 1)).filter(_.nonEmpty)
  }
  private def ask[A](actor: ActorRef[S3Uploads.SessionCommand])(message: ActorRef[Try[A]] => S3Uploads.SessionCommand): Future[A] =
    actor.ask[Try[A]](message).flatMap(Future.fromTry)
  private def session(uploadId: String, bucket: String, key: String): Future[ActorRef[S3Uploads.SessionCommand]] =
    uploads.ask[Try[ActorRef[S3Uploads.SessionCommand]]](S3Uploads.Lookup(uploadId, bucket, key, _)).flatMap(Future.fromTry)
  private def transfer[A](operation: S3Transfer => Future[A]): Future[A] = transfers.use { active =>
    val deadline = system.scheduler.scheduleOnce(settings.requestTimeout, new Runnable { def run(): Unit = active.cancel() })(ec)
    val result = Try(operation(active)).fold(e => Future.failed[A](e), value => value)
    result.andThen { case _ => deadline.cancel() }
  }

  private def dispatch(request: HttpRequest, body: Body): Future[HttpResponse] = {
    val (bucket, keyOption) = identityPath(request.uri.path.toString())
    val query = request.uri.query().toVector
    val names = query.map(_._1).toSet
    if (query.map(_._1).distinct.size != query.size) throw invalid("Duplicate operation parameters")
    val publicRead = settings.buckets.get(bucket).exists(_.publicRead) && keyOption.isDefined && names.isEmpty &&
      (request.method == HttpMethods.GET || request.method == HttpMethods.HEAD)
    val expected = auth.authenticate(request, publicRead)
    if (request.headers.exists(h => Set("x-amz-acl", "x-amz-tagging", "x-amz-storage-class", "x-amz-website-redirect-location", "if-none-match")(h.lowercaseName()) ||
      Vector("x-amz-grant-", "x-amz-server-side-encryption", "x-amz-object-lock-").exists(h.lowercaseName().startsWith))) throw notImplemented
    if (!settings.buckets.contains(bucket)) throw S3Error(404, "NoSuchBucket", "The specified bucket does not exist")
    val operation = classify(request, keyOption, query.toMap)
    if (auth.header(request, "x-amz-checksum-mode").isDefined) operation match {
      case _: GetObject | _: HeadObject => ()
      case _ => throw notImplemented
    }
    execute(operation, bucket, request, body, expected)
  }

  private def classify(request: HttpRequest, keyOption: Option[String], params: Map[String, String]): Operation = {
    val names = params.keySet
    def only(allowed: Set[String]): Unit = if (!names.subsetOf(allowed)) throw notImplemented
    def number: Int = Try(params("partNumber").toInt).getOrElse(throw invalid("Invalid part number"))
    keyOption match {
      case None =>
        only(Set("list-type", "prefix", "max-keys", "continuation-token", "start-after", "delimiter", "encoding-type"))
        if (request.method != HttpMethods.GET || !params.get("list-type").contains("2")) throw notImplemented
        if (params.get("encoding-type").exists(_ != "url")) throw invalid("Unsupported encoding-type")
        ListObjects(S3ListRequest(params.getOrElse("prefix", ""),
          params.get("max-keys").map(v => Try(v.toInt).getOrElse(throw invalid("Invalid max-keys"))).getOrElse(1000),
          params.get("continuation-token"), params.get("start-after"), params.get("delimiter"), params.contains("encoding-type")))
      case Some(key) =>
        storage.validateKey(key)
        if (names.contains("uploadId")) {
          only(Set("uploadId", "partNumber"))
          val uploadId = params("uploadId")
          request.method match {
            case HttpMethods.PUT if names.contains("partNumber") =>
              val partNumber = number
              val source = auth.header(request, "x-amz-copy-source")
              if (source.isEmpty && auth.header(request, "x-amz-copy-source-range").isDefined) throw notImplemented
              source match {
                case Some(value) => UploadPartCopy(key, uploadId, partNumber, value)
                case None => UploadPart(key, uploadId, partNumber)
              }
            case HttpMethods.POST if !names.contains("partNumber") => CompleteMultipartUpload(key, uploadId)
            case HttpMethods.DELETE if !names.contains("partNumber") => AbortMultipartUpload(key, uploadId)
            case _ => throw notImplemented
          }
        } else if (names.contains("uploads")) {
          only(Set("uploads"))
          if (request.method != HttpMethods.POST || params("uploads").nonEmpty || auth.header(request, "x-amz-copy-source").isDefined) throw notImplemented
          CreateMultipartUpload(key)
        } else {
          only(Set.empty)
          if (auth.header(request, "x-amz-copy-source").isDefined || auth.header(request, "x-amz-copy-source-range").isDefined) throw notImplemented
          request.method match {
            case HttpMethods.GET => GetObject(key)
            case HttpMethods.HEAD => HeadObject(key)
            case HttpMethods.DELETE => DeleteObject(key)
            case HttpMethods.PUT => PutObject(key)
            case _ => throw notImplemented
          }
        }
    }
  }

  private def execute(operation: Operation, bucket: String, request: HttpRequest,
                      body: Body, expected: S3ExpectedPayload): Future[HttpResponse] = {
    def emptyThen[A](action: => Future[A]): Future[A] = body.control(expected, empty = true).flatMap(_ => action)
    operation match {
      case ListObjects(listRequest) => emptyThen(storage.list(bucket, listRequest).map(page => listing(bucket, listRequest, page)))
      case GetObject(key) => emptyThen(read(bucket, key, request, head = false))
      case HeadObject(key) => emptyThen(read(bucket, key, request, head = true))
      case DeleteObject(key) => emptyThen(storage.delete(bucket, key).map(_ => HttpResponse(StatusCodes.NoContent)))
      case PutObject(key) => put(bucket, key, request, body, expected)
      case CreateMultipartUpload(key) => emptyThen(initiate(bucket, key, request))
      case UploadPart(key, uploadId, number) => uploadPart(bucket, key, uploadId, number, None, request, body, expected)
      case UploadPartCopy(key, uploadId, number, source) => uploadPart(bucket, key, uploadId, number, Some(source), request, body, expected)
      case CompleteMultipartUpload(key, uploadId) => completeUpload(bucket, key, uploadId, request, body, expected)
      case AbortMultipartUpload(key, uploadId) => emptyThen(abort(bucket, key, uploadId))
    }
  }

  private def put(bucket: String, key: String, request: HttpRequest, body: Body, expected: S3ExpectedPayload): Future[HttpResponse] = {
    val sessionId = id()
    transfer { active =>
      val release = storage.reserveSession(sessionId)
      val operation = storage.temporary(sessionId).flatMap(path => storage.stage(sessionId, path, body.source, settings.maxObjectSize, expected, active))
        .flatMap(staged => storage.publish(bucket, key, staged, objectContentType(request), auth.header(request, "if-match").toVector,
          beforeCommit = () => { body.check(); active.check() }))
      operation.andThen { case _ => release(); storage.closeSession(sessionId) }
    }.map(metadata => HttpResponse(headers = List(RawHeader("ETag", quote(metadata.etag)))))
  }

  private def initiate(bucket: String, key: String, request: HttpRequest): Future[HttpResponse] =
    uploads.ask[Try[String]](S3Uploads.Create(bucket, key, objectContentType(request), auth.header(request, "if-match"), _)).flatMap(Future.fromTry)
      .map(uploadId => response(document("InitiateMultipartUploadResult", element("Bucket", bucket) + element("Key", key) + element("UploadId", uploadId))))

  private def uploadPart(bucket: String, key: String, uploadId: String, number: Int, source: Option[String],
                         request: HttpRequest, body: Body, expected: S3ExpectedPayload): Future[HttpResponse] =
    transfer { active =>
      session(uploadId, bucket, key).flatMap { actor =>
        ask(actor)(S3Uploads.Begin(number, active, _)).flatMap { attempt =>
          val staged = Try {
            source match {
              case Some(value) => body.control(expected, empty = true).flatMap(_ => copy(uploadId, attempt.path, value, request, active))
              case None => storage.stage(uploadId, attempt.path, body.source, settings.maxPartSize, expected, active, () => actor ! S3Uploads.Progress(attempt.token))
            }
          }.fold(e => Future.failed[S3Staged](e), value => value)
          staged.transformWith(result => ask(actor)(S3Uploads.Register(attempt.token, result, _)))
        }
      }
    }.map { part => source match {
      case Some(_) => response(document("CopyPartResult", element("LastModified", java.time.Instant.now().toString) + element("ETag", quote(part.etag))))
      case None => HttpResponse(headers = List(RawHeader("ETag", quote(part.etag))))
    } }

  private def completeUpload(bucket: String, key: String, uploadId: String, request: HttpRequest,
                             body: Body, expected: S3ExpectedPayload): Future[HttpResponse] =
    body.control(expected).flatMap { bytes =>
      Future(parseCompletion(bytes.toArray))(system.dispatchers.lookup(org.apache.pekko.actor.typed.DispatcherSelector.fromConfig("s3-emulator-blocking-dispatcher")))
    }.flatMap { selection =>
      session(uploadId, bucket, key).flatMap { actor =>
        body.onExpiration(() => actor ! S3Uploads.CancelCompletion)
        body.check()
        ask(actor)(S3Uploads.Complete(selection, auth.header(request, "if-match"), _, body.cancellationToken))
      }
    }.map { metadata => response(document("CompleteMultipartUploadResult",
      element("Location", request.uri.withQuery(Uri.Query.Empty).toString()) + element("Bucket", bucket) + element("Key", key) + element("ETag", quote(metadata.etag)))) }

  private def abort(bucket: String, key: String, uploadId: String): Future[HttpResponse] =
    session(uploadId, bucket, key).flatMap(actor => ask(actor)(S3Uploads.Abort(_))).map(_ => HttpResponse(StatusCodes.NoContent))

  private def copy(uploadId: String, path: java.nio.file.Path, value: String, request: HttpRequest, active: S3Transfer): Future[S3Staged] = {
    if (value.contains("?")) throw notImplemented
    // Pekko's copy header uses form encoding: '+' is a space and '%2B' is a literal plus.
    val source = Try(URLDecoder.decode(value.stripPrefix("/"), UTF_8.name()))
      .getOrElse(throw invalid("Invalid copy source encoding"))
    val (bucket, key) = splitIdentity(source)
    if (!settings.buckets.contains(bucket)) throw S3Error(404, "NoSuchBucket", "The source bucket does not exist")
    val sourceKey = key.getOrElse(throw invalid("Invalid copy source"))
    // The authenticated shared credential authorizes both configured buckets.
    storage.lease(bucket, sourceKey).flatMap { lease =>
      val operation = Try {
        val (start, length, _) = range(auth.header(request, "x-amz-copy-source-range"), lease.metadata.size)
        storage.stage(uploadId, path, storage.bytes(lease, start, length), settings.maxPartSize, S3ExpectedPayload(None, None), active)
      }.fold(e => Future.failed[S3Staged](e), value => value)
      operation.andThen { case _ => lease.release() }
    }
  }

  private def range(value: Option[String], size: Long): (Long, Long, Boolean) = value match {
    case None => (0L, size, false)
    case Some(header) =>
      val pattern = "bytes=([0-9]*)-([0-9]*)".r
      val result = Try { header match {
        case pattern(first, last) if first.nonEmpty || last.nonEmpty =>
          if (size == 0) throw invalid("Empty object")
          if (first.isEmpty) {
            val suffix = last.toLong
            if (suffix <= 0) throw invalid("Invalid suffix range")
            (math.max(0L, size - suffix), math.min(size, suffix), true)
          } else {
            val start = first.toLong
            val end = if (last.isEmpty) size - 1 else math.min(last.toLong, size - 1)
            if (start >= size || end < start) throw invalid("Unsatisfiable range")
            (start, end - start + 1, true)
          }
        case _ => throw invalid("Only one byte range is supported")
      } }
      result.getOrElse(throw S3Error(416, "InvalidRange", "The requested range is not satisfiable"))
  }

  private def read(bucket: String, key: String, request: HttpRequest, head: Boolean): Future[HttpResponse] = storage.lease(bucket, key).map { lease =>
    val metadata = lease.metadata
    Try {
      val (start, length, partial) = range(if (head) None else auth.header(request, "range"), metadata.size)
      // Full-object checksums must not be validated against a partial range body.
      val checksumHeaders = if (!partial && auth.header(request, "x-amz-checksum-mode").contains("ENABLED"))
        metadata.checksumCRC32.toList.flatMap(value => List(RawHeader("x-amz-checksum-crc32", value), RawHeader("x-amz-checksum-type", "FULL_OBJECT")))
      else Nil
      val headers = List(RawHeader("ETag", quote(metadata.etag)), RawHeader("Last-Modified", DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.ENGLISH).withZone(ZoneOffset.UTC).format(metadata.lastModified)), RawHeader("Accept-Ranges", "bytes")) ++ checksumHeaders ++
        Option.when(partial)(RawHeader("Content-Range", s"bytes $start-${start + length - 1}/${metadata.size}"))
      val source = if (head) { lease.release(); Source.empty[ByteString] } else storage.bytes(lease, start, length)
      val entity = if (length == 0) { lease.release(); HttpEntity(contentType(metadata.contentType), ByteString.empty) }
        else HttpEntity.Default(contentType(metadata.contentType), length, source)
      HttpResponse(if (partial) StatusCodes.PartialContent else StatusCodes.OK, headers, entity)
    } match {
      case Success(response) => response
      case Failure(e: S3Error) if e.status == 416 =>
        lease.release()
        error(e, id(), head).withHeaders(RawHeader("Content-Range", s"bytes */${metadata.size}"))
      case Failure(e) => lease.release(); throw e
    }
  }

  private def listing(bucket: String, request: S3ListRequest, page: S3ListPage): HttpResponse = {
    def key(value: String): String = if (request.encoded) encode(value) else value
    val entries = page.entries.map { entry => entry.metadata match {
      case None => "<CommonPrefixes>" + element("Prefix", key(entry.key)) + "</CommonPrefixes>"
      case Some(metadata) => "<Contents>" + element("Key", key(entry.key)) + element("LastModified", metadata.lastModified.toString) +
        element("ETag", quote(metadata.etag)) + element("Size", metadata.size.toString) + element("StorageClass", "STANDARD") + "</Contents>"
    } }.mkString
    response(document("ListBucketResult", element("Name", bucket) + element("Prefix", key(request.prefix)) + element("KeyCount", page.entries.size.toString) +
      element("MaxKeys", request.maxKeys.toString) + element("IsTruncated", page.nextToken.isDefined.toString) +
      request.delimiter.map(v => element("Delimiter", key(v))).getOrElse("") + request.startAfter.map(v => element("StartAfter", key(v))).getOrElse("") +
      request.token.map(element("ContinuationToken", _)).getOrElse("") + page.nextToken.map(element("NextContinuationToken", _)).getOrElse("") +
      (if (request.encoded) element("EncodingType", "url") else "") + entries))
  }
}

object S3Service {
  private sealed trait Operation
  private final case class ListObjects(listRequest: S3ListRequest) extends Operation
  private final case class GetObject(key: String) extends Operation
  private final case class HeadObject(key: String) extends Operation
  private final case class DeleteObject(key: String) extends Operation
  private final case class PutObject(key: String) extends Operation
  private final case class CreateMultipartUpload(key: String) extends Operation
  private final case class UploadPart(key: String, uploadId: String, number: Int) extends Operation
  private final case class UploadPartCopy(key: String, uploadId: String, number: Int, source: String) extends Operation
  private final case class CompleteMultipartUpload(key: String, uploadId: String) extends Operation
  private final case class AbortMultipartUpload(key: String, uploadId: String) extends Operation

  final class Listener(val binding: Http.ServerBinding, val service: S3Service, storage: S3Storage,
                       uploads: ActorRef[S3Uploads.Command], transfers: S3Transfers)
                      (implicit system: ActorSystem[_], ec: ExecutionContext) {
    private implicit val timeout: Timeout = Timeout(10.seconds)
    private val stopped = new AtomicBoolean(false)
    private val cleanup = system.scheduler.scheduleWithFixedDelay(storage.settings.cleanupInterval, storage.settings.cleanupInterval)(
      new Runnable { def run(): Unit = storage.cleanup().failed.foreach(e => Logger[S3Service].warn("S3 cleanup failed", e)) })(ec)
    private var termination: Future[Done] = _
    def stop(): Future[Done] = synchronized {
      if (stopped.compareAndSet(false, true)) {
        service.stop()
        cleanup.cancel()
        termination = binding.unbind().flatMap(_ => binding.terminate(10.seconds)).flatMap { _ =>
          transfers.stop()
          uploads.ask[Done](S3Uploads.Stop(_)).recover { case _: java.util.concurrent.TimeoutException => Done }
        }.flatMap { _ =>
          import org.apache.pekko.actor.typed.scaladsl.adapter._
          system.toClassic.stop(uploads.toClassic)
          storage.releaseReaders()
          storage.cleanup()
        }.map(_ => Done)
      }
      termination
    }
  }

  def start(config: com.typesafe.config.Config)(implicit system: ActorSystem[_], ecs: ExecutionContexts, ec: ExecutionContext, asyncActorBuilder: AsyncActorBuilder): Future[Option[Listener]] =
    Future.fromTry(Try(S3Settings.load(config))).flatMap {
      case None => Future.successful(None)
      case Some(settings) => bind(settings).map(Some(_))
    }

  def bind(settings: S3Settings)(implicit system: ActorSystem[_], ecs: ExecutionContexts, ec: ExecutionContext, asyncActorBuilder: AsyncActorBuilder): Future[Listener] = {
    val blocking = ecs(S3Background)
    val storage = new S3Storage(settings, blocking)
    storage.initialize().flatMap { _ =>
      val transfers = new S3Transfers(settings.maxConcurrentTransfers)
      asyncActorBuilder.spawn(S3Uploads(storage, transfers), "s3-uploads-" + S3Protocol.id()).flatMap { uploads =>
        val service = new S3Service(storage, uploads, transfers)
        val defaults = ServerSettings(system)
        // Generic modeled Authorization parsing cannot represent SigV4's unquoted credential scope.
        // The S3 authentication boundary validates the retained raw header itself.
        val parserSettings = defaults.parserSettings.withMaxContentLength(Long.MaxValue).withMaxUriLength(16384)
          // Boto3 includes comma-separated feature flags in its User-Agent value.
          .withIgnoreIllegalHeaderFor((defaults.parserSettings.ignoreIllegalHeaderFor ++ Set("authorization", "user-agent")).toList)
        val serverSettings = defaults.withTimeouts(defaults.timeouts.withRequestTimeout(settings.requestTimeout).withIdleTimeout(settings.requestTimeout))
          .withParserSettings(parserSettings)
          .withTransparentHeadRequests(false)
        Http().newServerAt(settings.host, settings.port).withSettings(serverSettings).bind(service.route).map { binding =>
          val listener = new Listener(binding, service, storage, uploads, transfers)
          CoordinatedShutdown(system).addTask(CoordinatedShutdown.PhaseServiceUnbind, "s3-emulator-" + S3Protocol.id())(() => listener.stop())
          println(s"S3 emulator online at http://${settings.host}:${settings.port}/")
          listener
        }.recoverWith { case NonFatal(error) =>
          import org.apache.pekko.actor.typed.scaladsl.adapter._
          transfers.stop()
          implicit val timeout: Timeout = Timeout(10.seconds)
          uploads.ask[Done](S3Uploads.Stop(_)).recover { case _: java.util.concurrent.TimeoutException => Done }.flatMap { _ =>
            system.toClassic.stop(uploads.toClassic)
            storage.cleanup()
          }.flatMap(_ => Future.failed(error))
        }
      }
    }
  }
}
