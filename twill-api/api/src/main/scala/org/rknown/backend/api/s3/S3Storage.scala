package org.rknown.backend.api.s3

import com.typesafe.scalalogging.Logger
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.Cancellable
import org.apache.pekko.stream.{IOOperationIncompleteException, KillSwitches, Materializer}
import org.apache.pekko.stream.scaladsl.{FileIO, Keep, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.core.util.KeyLock
import spray.json._

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, FileVisitResult, LinkOption, NoSuchFileException, Path, SimpleFileVisitor, StandardCopyOption, StandardOpenOption}
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.zip.CRC32
import java.util.concurrent.atomic.AtomicBoolean
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters._
import scala.util.Try
import scala.util.control.NonFatal

trait S3StorageHooks {
  def beforeAtomicProbe(): Unit = ()
  def beforeGenerationMove(): Unit = ()
  def beforeManifestMove(): Unit = ()
  def afterManifestMove(): Unit = ()
  def afterAssembly(): Unit = ()
  def beforeListingManifest(path: Path): Unit = ()
  def beforeCleanup(): Unit = ()
}

final class S3Lease private[s3](val metadata: S3Object, val path: Path, releaseAction: () => Unit) {
  private val released = new AtomicBoolean(false)
  private var claimed = false
  private var deadline: Option[Cancellable] = None
  private[s3] def arm(system: ActorSystem[_], timeout: FiniteDuration)(implicit ec: ExecutionContext): Unit = synchronized {
    if (!claimed && !released.get()) deadline = Some(system.scheduler.scheduleOnce(timeout, new Runnable { def run(): Unit = expireUnclaimed() }))
  }
  private def expireUnclaimed(): Unit = synchronized { if (!claimed) release() }
  private[s3] def beginRead(): Unit = synchronized {
    if (released.get()) throw S3Protocol.operationAborted
    claimed = true
    deadline.foreach(_.cancel())
  }
  def release(): Unit = if (released.compareAndSet(false, true)) {
    synchronized { deadline.foreach(_.cancel()) }
    releaseAction()
  }
}

final class S3Storage(val settings: S3Settings, blocking: ExecutionContext,
                      hooks: S3StorageHooks = new S3StorageHooks {})(implicit system: ActorSystem[_], ec: ExecutionContext) {
  import S3Protocol._
  private implicit val mat: Materializer = Materializer(system)
  private val logger = Logger[S3Storage]
  @volatile private var root = settings.root
  private val references = mutable.Map.empty[Path, Int]
  private val leases = mutable.Set.empty[S3Lease]
  private val reserved = mutable.Set.empty[Path]
  private val retired = mutable.Map.empty[(String, String), mutable.Set[Path]]
  private val pendingObjects = mutable.Set.empty[(String, String)]
  private val stageUsers = mutable.Map.empty[String, Int]
  private val canceledSessions = mutable.Set.empty[String]
  private val pendingFiles = mutable.Set.empty[Path]
  private val pendingSessions = mutable.Set.empty[String]
  private var sessionCleanup: Future[Unit] = Future.successful(())

  private def io[A](f: => A): Future[A] = Future(f)(blocking)
  private def lock[A](bucket: String, key: String)(f: => Future[A]): Future[A] =
    KeyLock.synchronizeFuture("s3-emulator:" + root.toString, hash(bucket) + ":" + hash(key))(f)
  private def checked(path: Path): Path = {
    val absolute = path.toAbsolutePath.normalize()
    if (!absolute.startsWith(root)) throw new IllegalStateException("S3 path escaped its root")
    var current = root
    root.relativize(absolute).iterator().asScala.foreach { part =>
      current = current.resolve(part)
      if (Files.isSymbolicLink(current)) throw new IllegalStateException("S3 storage contains a symbolic link")
    }
    absolute
  }
  private def directory(path: Path): Path = {
    checked(path)
    Files.createDirectories(path)
    checked(path)
  }
  private def objectDir(bucket: String, key: String): Path = root.resolve("buckets").resolve(hash(bucket)).resolve("objects").resolve(hash(key))
  private def manifestPath(bucket: String, key: String): Path = objectDir(bucket, key).resolve("current.json")
  def validateKey(key: String): Unit = {
    if (key.isEmpty || !UTF_8.newEncoder().canEncode(key) || key.getBytes(UTF_8).length > 1024 || key.exists(c => c < ' ' || c == '\u007f' || c == '\uFFFE' || c == '\uFFFF'))
      throw invalid("Invalid object key")
  }
  private def validateId(id: String): Unit = if (!id.matches("[a-f0-9-]{36}")) throw invalid("Invalid storage identifier")
  private def stageDir(session: String): Path = { validateId(session); checked(root.resolve("staging").resolve(session)) }
  def temporary(session: String): Future[Path] = {
    val release = reserveSession(session)
    io {
      synchronized { if (canceledSessions(session)) throw noSuchUpload }
      directory(stageDir(session)).resolve(id() + ".part")
    }.andThen { case _ => release() }
  }

  private def writeForced(path: Path, bytes: Array[Byte]): Unit = {
    checked(path)
    val channel = FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
    try {
      val buffer = ByteBuffer.wrap(bytes)
      while (buffer.hasRemaining) channel.write(buffer)
      channel.force(true)
    } finally channel.close()
  }
  private def forceFile(path: Path): Unit = {
    val channel = FileChannel.open(checked(path), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
    try channel.force(true) finally channel.close()
  }
  private def forceDirectory(path: Path): Unit = {
    // Directory fsync is not available on every provider, including Windows.
    Try {
      val channel = FileChannel.open(checked(path), StandardOpenOption.READ)
      try channel.force(true) finally channel.close()
    }
    ()
  }
  private def encodeManifest(bucket: String, key: String, metadata: Option[S3Object]): Array[Byte] = {
    val fields = Map[String, JsValue]("format" -> JsNumber(1), "bucket" -> JsString(bucket), "key" -> JsString(key), "deleted" -> JsBoolean(metadata.isEmpty)) ++
      metadata.map(m => Map[String, JsValue]("generation" -> JsString(m.generation), "size" -> JsNumber(m.size),
        "contentType" -> JsString(m.contentType), "etag" -> JsString(m.etag), "lastModified" -> JsString(m.lastModified.toString)) ++
        m.checksumCRC32.map(value => Map[String, JsValue]("checksumCRC32" -> JsString(value))).getOrElse(Map.empty)).getOrElse(Map.empty)
    JsObject(fields).compactPrint.getBytes(UTF_8)
  }
  private def readManifest(path: Path): (String, String, Option[S3Object]) = {
    checked(path)
    if (Files.size(path) > 16384) throw new IllegalStateException("Invalid S3 manifest size")
    val fields = new String(Files.readAllBytes(path), UTF_8).parseJson.asJsObject.fields
    def string(name: String): String = fields(name) match {
      case JsString(value) => value
      case _ => throw new IllegalStateException("Invalid S3 manifest field")
    }
    require(fields("format") == JsNumber(1), "Unsupported S3 manifest format")
    val bucket = string("bucket")
    val key = string("key")
    validateKey(key)
    require(path == manifestPath(bucket, key), "S3 manifest identity does not match its location")
    val metadata = fields("deleted") match {
      case JsBoolean(true) => None
      case JsBoolean(false) =>
        val generation = string("generation")
        validateId(generation)
        val size = fields("size") match {
          case JsNumber(n) if n.isValidLong && n >= 0 => n.toLong
          case _ => throw new IllegalStateException("Invalid S3 object length")
        }
        val ct = string("contentType")
        contentType(ct)
        val etag = string("etag")
        require(etag.matches("[a-f0-9]{32}(-[1-9][0-9]{0,4})?"), "Invalid S3 ETag")
        // Existing format-1 manifests have no checksum field and remain readable.
        val checksum = fields.get("checksumCRC32").map {
          case JsString(value) =>
            val bytes = Base64.getDecoder.decode(value)
            require(bytes.length == 4 && Base64.getEncoder.encodeToString(bytes) == value, "Invalid S3 CRC32 checksum")
            value
          case _ => throw new IllegalStateException("Invalid S3 CRC32 checksum")
        }
        Some(S3Object(bucket, key, generation, size, ct, etag, Instant.parse(string("lastModified")), checksum))
      case _ => throw new IllegalStateException("Invalid S3 tombstone")
    }
    (bucket, key, metadata)
  }
  private def current(bucket: String, key: String): Option[S3Object] = {
    val path = manifestPath(bucket, key)
    if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) readManifest(path)._3 else None
  }
  private def dataPath(metadata: S3Object): Path = objectDir(metadata.bucket, metadata.key).resolve("versions").resolve(metadata.generation + ".data")
  private def walk(path: Path)(f: Path => Unit): Unit = if (Files.exists(checked(path), LinkOption.NOFOLLOW_LINKS)) {
    val entries = Files.walk(path)
    try entries.iterator().asScala.foreach(p => f(checked(p))) finally entries.close()
  }
  private def manifests(bucket: String)(f: S3Object => Unit): Unit = {
    val objects = checked(root.resolve("buckets").resolve(hash(bucket)).resolve("objects"))
    val entries = try Some(Files.newDirectoryStream(objects)) catch { case _: NoSuchFileException => None }
    entries.foreach { directories =>
      try directories.iterator().asScala.foreach { entry =>
        val attributes = try Some(Files.readAttributes(checked(entry), classOf[BasicFileAttributes], LinkOption.NOFOLLOW_LINKS))
          catch { case _: NoSuchFileException => None }
        if (attributes.exists(_.isDirectory)) {
          val path = checked(entry.resolve("current.json"))
          hooks.beforeListingManifest(path)
          // A new object directory may not have a committed manifest yet.
          val metadata = try readManifest(path)._3 catch { case _: NoSuchFileException => None }
          metadata.foreach(f)
        }
      } finally directories.close()
    }
  }
  def initialize(): Future[Unit] = io {
    Files.createDirectories(root)
    root = root.toRealPath()
    directory(root.resolve("buckets"))
    directory(root.resolve("staging"))
    val source = root.resolve(id() + ".probe")
    val target = root.resolve(id() + ".probe")
    try {
      writeForced(source, Array[Byte](1))
      writeForced(target, Array[Byte](2))
      hooks.beforeAtomicProbe()
      Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
      require(java.util.Arrays.equals(Files.readAllBytes(target), Array[Byte](1)), "Atomic manifest replacement is unavailable")
    } finally { Files.deleteIfExists(source); Files.deleteIfExists(target) }
    // Validate every reference before deleting any abandoned data.
    walk(root.resolve("buckets")) { path =>
      if (path.getFileName.toString == "current.json") {
        readManifest(path)._3.foreach { metadata =>
          require(Files.isRegularFile(checked(dataPath(metadata)), LinkOption.NOFOLLOW_LINKS) && Files.size(checked(dataPath(metadata))) == metadata.size,
            "A committed S3 generation is missing or has an invalid size")
        }
      }
    }
    walk(root.resolve("buckets")) { path =>
      val name = path.getFileName.toString
      if (name.endsWith(".data") && path.getParent.getFileName.toString == "versions") {
        val manifest = path.getParent.getParent.resolve("current.json")
        val referenced = Files.exists(manifest) && readManifest(manifest)._3.exists(m => dataPath(m) == path)
        if (!referenced) Files.delete(path)
      } else if (name.endsWith(".manifest.tmp")) Files.delete(path)
    }
    val staging = root.resolve("staging")
    deleteTree(staging, keepRoot = true)
  }
  private def deleteTree(path: Path, keepRoot: Boolean = false): Unit = {
    checked(path)
    if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
      Files.walkFileTree(path, new SimpleFileVisitor[Path] {
        override def visitFile(p: Path, attributes: BasicFileAttributes): FileVisitResult = {
          Files.deleteIfExists(checked(p))
          FileVisitResult.CONTINUE
        }
        override def visitFileFailed(p: Path, error: java.io.IOException): FileVisitResult = error match {
          // A concurrent discard may have already removed this entry.
          case _: NoSuchFileException => FileVisitResult.CONTINUE
          case _ => throw error
        }
        override def postVisitDirectory(p: Path, error: java.io.IOException): FileVisitResult = {
          if (error != null && !error.isInstanceOf[NoSuchFileException]) throw error
          if (!keepRoot || p != path) Files.deleteIfExists(checked(p))
          FileVisitResult.CONTINUE
        }
      })
    }
  }
  private def cleanupFile(path: Path): Unit = {
    try { hooks.beforeCleanup(); Files.deleteIfExists(checked(path)); synchronized { pendingFiles.remove(path) }; () }
    catch { case NonFatal(e) => synchronized { pendingFiles.add(path) }; logger.warn("S3 temporary cleanup will be retried", e) }
  }
  def discard(path: Path): Future[Unit] = io { cleanupFile(path) }
  private def retainStage(session: String): Unit = synchronized {
    if (canceledSessions(session)) throw noSuchUpload
    stageUsers.update(session, stageUsers.getOrElse(session, 0) + 1)
  }
  def reserveSession(session: String): () => Unit = {
    retainStage(session)
    val released = new AtomicBoolean(false)
    () => if (released.compareAndSet(false, true)) releaseStage(session)
  }
  private def releaseStage(session: String): Unit = {
    synchronized {
      val count = stageUsers(session) - 1
      if (count == 0) stageUsers.remove(session) else stageUsers.update(session, count)
    }
    cleanCanceledSessions()
  }
  def closeSession(session: String): Future[Unit] = {
    synchronized { canceledSessions.add(session); pendingSessions.add(session) }
    cleanCanceledSessions()
  }
  private def cleanCanceledSessions(): Future[Unit] = synchronized {
    // Queue cleanup passes so repeated close/release calls cannot walk the same tree concurrently.
    // Each returned future also waits for the previously scheduled pass.
    sessionCleanup = sessionCleanup.transformWith { _ => io {
      val sessions = synchronized { pendingSessions.iterator.filter(s => !stageUsers.contains(s)).toVector }
      sessions.foreach { session =>
        try {
          hooks.beforeCleanup()
          deleteTree(stageDir(session))
          synchronized { pendingSessions.remove(session); canceledSessions.remove(session) }
        } catch { case NonFatal(e) => logger.warn(s"S3 session cleanup will be retried for session $session", e) }
      }
    } }
    sessionCleanup
  }

  def stage(session: String, path: Path, source: Source[ByteString, _], limit: Long,
            expected: S3ExpectedPayload, transfer: S3Transfer, progress: () => Unit = () => ()): Future[S3Staged] = {
    retainStage(session)
    val md5 = MessageDigest.getInstance("MD5")
    val sha = MessageDigest.getInstance("SHA-256")
    val crc32 = new CRC32()
    var length = 0L
    var lastProgress = System.nanoTime()
    val stream = source.map { bytes =>
      transfer.check()
      if (bytes.length.toLong > limit - length) throw S3Error(400, "EntityTooLarge", "The object or part exceeds the configured limit")
      length += bytes.length
      md5.update(bytes.asByteBuffer)
      sha.update(bytes.asByteBuffer)
      crc32.update(bytes.asByteBuffer)
      val now = System.nanoTime()
      if (now - lastProgress >= 1000000000L) { lastProgress = now; progress() }
      bytes
    }
    val result = io { transfer.check(); checked(path) }.flatMap { _ =>
      val (kill, written) = stream.viaMat(KillSwitches.single)(Keep.right)
        .toMat(FileIO.toPath(path, Set(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)))(Keep.both).run()
      transfer.attach(kill)
      written.recoverWith {
        case error: IOOperationIncompleteException if error.getCause.isInstanceOf[S3Error] =>
          Future.failed(error.getCause)
      }.flatMap { ioResult =>
        ioResult.status.get
        val md5Bytes = md5.digest()
        val shaHex = hex(sha.digest())
        if (expected.sha256.exists(_ != shaHex) || expected.md5.exists(_ != Base64.getEncoder.encodeToString(md5Bytes)))
          throw S3Error(400, "BadDigest", "The payload checksum does not match")
        val checksum = Base64.getEncoder.encodeToString(ByteBuffer.allocate(4).putInt(crc32.getValue.toInt).array())
        io { forceFile(path); S3Staged(path, length, hex(md5Bytes), shaHex, Some(checksum)) }
      }
    }
    result.transformWith {
      case scala.util.Success(value) => releaseStage(session); Future.successful(value)
      case scala.util.Failure(error) => discard(path).map { _ => releaseStage(session); throw error }
    }
  }
  def assemble(session: String, parts: Vector[S3Part], transfer: S3Transfer): Future[S3Staged] = {
    retainStage(session)
    val result = temporary(session).flatMap { path =>
      val source = Source(parts).flatMapConcat(p => FileIO.fromPath(p.path))
      stage(session, path, source, settings.maxObjectSize, S3ExpectedPayload(None, None), transfer)
    }
    result.flatMap { staged =>
      Try(hooks.afterAssembly()) match {
        case scala.util.Success(_) => Future.successful(staged)
        case scala.util.Failure(error) => discard(staged.path).flatMap(_ => Future.failed(error))
      }
    }.andThen { case _ => releaseStage(session) }
  }
  def metadata(bucket: String, key: String): Future[Option[S3Object]] = { validateKey(key); lock(bucket, key) { io { current(bucket, key) } } }
  def lease(bucket: String, key: String): Future[S3Lease] = {
    validateKey(key)
    lock(bucket, key) { io {
      val metadata = current(bucket, key).getOrElse(throw S3Error(404, "NoSuchKey", "The specified key does not exist"))
      val path = checked(dataPath(metadata))
      synchronized { references.update(path, references.getOrElse(path, 0) + 1) }
      var lease: S3Lease = null
      lease = new S3Lease(metadata, path, () => {
        synchronized {
          leases.remove(lease)
          val count = references(path) - 1
          if (count == 0) references.remove(path) else references.update(path, count)
        }
        collect(bucket, key)
        ()
      })
      synchronized { leases.add(lease) }
      lease.arm(system, settings.requestTimeout)
      lease
    } }
  }
  /** Only called after the listener has terminated response streams. */
  def releaseReaders(): Unit = synchronized { leases.toVector }.foreach(_.release())
  def bytes(lease: S3Lease, start: Long = 0L, length: Long = -1L): Source[ByteString, _] = {
    val count = if (length < 0) lease.metadata.size else length
    Source.lazySource(() => {
      lease.beginRead()
      FileIO.fromPath(lease.path, chunkSize = 8192, startPosition = start)
    }).statefulMapConcat { () =>
      var remaining = count
      bytes => {
        val value = bytes.take(math.min(remaining, bytes.length.toLong).toInt)
        remaining -= value.length
        value :: Nil
      }
    }.takeWhile(_.nonEmpty).watchTermination() { (_, done) =>
      done.onComplete(_ => lease.release())
      done
    }
  }
  private def replaceManifest(bucket: String, key: String, metadata: Option[S3Object]): Unit = {
    directory(objectDir(bucket, key))
    val temp = objectDir(bucket, key).resolve(id() + ".manifest.tmp")
    try {
      writeForced(temp, encodeManifest(bucket, key, metadata))
      hooks.beforeManifestMove()
      Files.move(temp, manifestPath(bucket, key), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
      forceDirectory(objectDir(bucket, key))
      try hooks.afterManifestMove() catch { case NonFatal(e) => logger.warn("S3 post-publication hook failed", e) }
    } finally cleanupFile(temp)
  }
  private def retire(metadata: S3Object): Unit = synchronized {
    retired.getOrElseUpdate(metadata.bucket -> metadata.key, mutable.Set.empty).add(dataPath(metadata))
  }
  def publish(bucket: String, key: String, staged: S3Staged, ct: String,
              conditions: Vector[String] = Vector.empty, etag: Option[String] = None,
              beforeCommit: () => Unit = () => ()): Future[S3Object] = {
    validateKey(key)
    contentType(ct)
    val generation = id()
    val metadata = S3Object(bucket, key, generation, staged.size, ct, etag.getOrElse(staged.md5), Instant.now(), staged.checksumCRC32)
    val target = dataPath(metadata)
    synchronized { reserved.add(target) }
    val prepare = io {
      directory(target.getParent)
      hooks.beforeGenerationMove()
      Files.move(checked(staged.path), target, StandardCopyOption.ATOMIC_MOVE)
      forceDirectory(target.getParent)
    }
    val result = prepare.flatMap { _ => lock(bucket, key) { io {
      val previous = current(bucket, key)
      conditions.foreach { condition =>
        val accepted = condition.split(',').iterator.map(_.trim).exists(e => e == "*" || e.stripPrefix("\"").stripSuffix("\"") == previous.map(_.etag).getOrElse(""))
        if (previous.isEmpty || !accepted) throw S3Error(412, "PreconditionFailed", "The current ETag does not match")
      }
      beforeCommit()
      replaceManifest(bucket, key, Some(metadata))
      previous.foreach(retire)
      metadata
    } } }
    result.transformWith {
      case scala.util.Success(value) =>
        synchronized { reserved.remove(target) }
        collect(bucket, key)
        Future.successful(value)
      case scala.util.Failure(error) =>
        synchronized { reserved.remove(target) }
        discard(target).flatMap(_ => discard(staged.path)).map(_ => throw error)
    }
  }
  def delete(bucket: String, key: String): Future[Unit] = {
    validateKey(key)
    lock(bucket, key) { io {
      val previous = current(bucket, key)
      if (previous.nonEmpty) { replaceManifest(bucket, key, None); previous.foreach(retire) }
      synchronized { pendingObjects.add(bucket -> key) }
      ()
    } }.flatMap(_ => collect(bucket, key))
  }
  private def collect(bucket: String, key: String): Future[Unit] = lock(bucket, key) { io {
    val candidates = synchronized { retired.get(bucket -> key).map(_.toVector).getOrElse(Vector.empty) }
    val committed = current(bucket, key).map(dataPath)
    candidates.foreach { path =>
      val canDelete = synchronized { !committed.contains(path) && !references.contains(path) && !reserved(path) }
      if (canDelete) {
        try { hooks.beforeCleanup(); Files.deleteIfExists(checked(path)); synchronized {
          retired.get(bucket -> key).foreach { values => values.remove(path); if (values.isEmpty) retired.remove(bucket -> key) }
        } } catch { case NonFatal(e) => logger.warn("S3 generation cleanup will be retried", e) }
      }
    }
    collectObjectDirectory(bucket, key, deleted = committed.isEmpty)
  } }
  private def collectObjectDirectory(bucket: String, key: String, deleted: Boolean): Unit = {
    if (!deleted) synchronized { pendingObjects.remove(bucket -> key) }
    else if (synchronized { pendingObjects(bucket -> key) && !retired.contains(bucket -> key) }) {
      try {
        hooks.beforeCleanup()
        synchronized {
          val dir = checked(objectDir(bucket, key))
          // Publication reserves its generation before creating directories outside the key lock.
          // Keep reservation checks and directory removal atomic with respect to new preparations.
          if (!reserved.exists(_.startsWith(dir)) && !references.keysIterator.exists(_.startsWith(dir))) {
            Files.deleteIfExists(checked(dir.resolve("versions")))
            Files.deleteIfExists(checked(manifestPath(bucket, key)))
            Files.deleteIfExists(dir)
            pendingObjects.remove(bucket -> key)
          }
        }
      } catch { case NonFatal(e) => logger.warn("S3 object directory cleanup will be retried", e) }
    }
  }
  def cleanup(): Future[Unit] = {
    val keys = synchronized { (retired.keySet ++ pendingObjects).toVector }
    val files = synchronized { pendingFiles.toVector }
    Future.sequence(keys.map { case (bucket, key) => collect(bucket, key) })
      .flatMap(_ => io { files.foreach(cleanupFile) }).flatMap(_ => cleanCanceledSessions())
  }
  def list(bucket: String, request: S3ListRequest): Future[S3ListPage] = io {
    if (request.maxKeys < 0 || request.maxKeys > 1000) throw invalid("max-keys must be between 0 and 1000")
    val cursor = request.token.map(decodeToken(bucket, request, _)).orElse(request.startAfter)
    val values = mutable.TreeMap.empty[String, S3ListEntry](utf8Ordering)
    if (request.maxKeys > 0) manifests(bucket) { metadata =>
      if (metadata.key.startsWith(request.prefix)) {
        val grouped = request.delimiter.filter(_.nonEmpty).flatMap { delimiter =>
          val index = metadata.key.indexOf(delimiter, request.prefix.length)
          Option.when(index >= 0)(metadata.key.substring(0, index + delimiter.length))
        }
        val key = grouped.getOrElse(metadata.key)
        if (cursor.forall(utf8Ordering.lt(_, key))) {
          values.update(key, S3ListEntry(key, if (grouped.isDefined) None else Some(metadata)))
          if (values.size > request.maxKeys + 1) values.remove(values.lastKey)
        }
      }
    }
    val entries = values.valuesIterator.take(request.maxKeys).toVector
    val next = Option.when(values.size > request.maxKeys)(encodeToken(bucket, request, entries.last.key))
    S3ListPage(entries, next)
  }
}
