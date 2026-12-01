package org.rknown.backend.api.actor

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, Behavior, PostStop}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.rknown.backend.api.s3._

import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

object S3Uploads {
  sealed trait Command
  final case class Create(bucket: String, key: String, contentType: String, condition: Option[String], reply: ActorRef[Try[String]]) extends Command
  final case class Lookup(id: String, bucket: String, key: String, reply: ActorRef[Try[ActorRef[SessionCommand]]]) extends Command
  final case class Stop(reply: ActorRef[Done]) extends Command
  private final case class Removed(id: String) extends Command
  private final case class Invalidated(id: String) extends Command
  private final case class Published(id: String, value: S3Object, reply: ActorRef[Try[S3Object]]) extends Command
  private final case class Aborted(id: String, reply: ActorRef[Try[Done]]) extends Command

  sealed trait SessionCommand
  final case class Begin(number: Int, transfer: S3Transfer, reply: ActorRef[Try[Attempt]]) extends SessionCommand
  final case class Register(token: String, result: Try[S3Staged], reply: ActorRef[Try[S3Part]]) extends SessionCommand
  final case class Progress(token: String) extends SessionCommand
  final case class Complete(parts: Vector[(Int, String)], condition: Option[String], reply: ActorRef[Try[S3Object]], cancelled: AtomicBoolean = new AtomicBoolean(false)) extends SessionCommand
  case object CancelCompletion extends SessionCommand
  final case class Abort(reply: ActorRef[Try[Done]]) extends SessionCommand
  private case object Shutdown extends SessionCommand
  private case object Expire extends SessionCommand
  private case object CompletionExpired extends SessionCommand
  private final case class AttemptExpired(token: String) extends SessionCommand
  private final case class PathReady(token: String, result: Try[Path], reply: ActorRef[Try[Attempt]]) extends SessionCommand
  private final case class Completed(result: Try[S3Object], reply: ActorRef[Try[S3Object]]) extends SessionCommand

  final case class Attempt(token: String, path: Path)
  private final case class InFlight(number: Int, transfer: S3Transfer, release: () => Unit)

  private sealed trait SessionState
  private case object Active extends SessionState
  private final case class Completing(transfer: S3Transfer, release: () => Unit) extends SessionState
  private final case class Closing(completion: Option[Completing] = None) extends SessionState

  def apply(storage: S3Storage, transfers: S3Transfers)(implicit ec: ExecutionContext): Behavior[Command] = Behaviors.setup { context =>
    val sessions = mutable.Map.empty[String, (String, String, ActorRef[SessionCommand])]
    val children = mutable.Map.empty[String, ActorRef[SessionCommand]]
    var stopped = false
    val stopReplies = mutable.ArrayBuffer.empty[ActorRef[Done]]
    def notifyStopped(): Unit = if (stopped && children.isEmpty) {
      val replies = stopReplies.toVector
      stopReplies.clear()
      replies.foreach(_ ! Done)
    }
    Behaviors.receiveMessage {
      case Create(bucket, key, ct, condition, reply) =>
        if (stopped) reply ! Failure(S3Error(503, "ServiceUnavailable", "S3 is shutting down"))
        else if (sessions.size >= storage.settings.maxActiveUploads) reply ! Failure(S3Error(503, "SlowDown", "Too many active uploads"))
        else {
          val uploadId = S3Protocol.id()
          val actor = context.spawn(session(uploadId, bucket, key, ct, condition, storage, transfers, context.self), "upload-" + uploadId)
          context.watchWith(actor, Removed(uploadId))
          sessions.update(uploadId, (bucket, key, actor))
          children.update(uploadId, actor)
          reply ! Success(uploadId)
        }
        Behaviors.same
      case Lookup(id, bucket, key, reply) =>
        sessions.get(id).filter(s => s._1 == bucket && s._2 == key) match {
          case Some((_, _, actor)) if !stopped => reply ! Success(actor)
          case _ => reply ! Failure(S3Protocol.noSuchUpload)
        }
        Behaviors.same
      case Removed(id) =>
        sessions.remove(id)
        children.remove(id)
        notifyStopped()
        Behaviors.same
      case Invalidated(id) => sessions.remove(id); Behaviors.same
      case Published(id, value, reply) =>
        sessions.remove(id)
        reply ! Success(value)
        Behaviors.same
      case Aborted(id, reply) =>
        sessions.remove(id)
        reply ! Success(Done)
        Behaviors.same
      case Stop(reply) =>
        stopped = true
        stopReplies.addOne(reply)
        children.values.foreach(_ ! Shutdown)
        notifyStopped()
        Behaviors.same
    }
  }

  private def session(uploadId: String, bucket: String, key: String, ct: String,
                      condition: Option[String], storage: S3Storage, transfers: S3Transfers, manager: ActorRef[Command])
                     (implicit ec: ExecutionContext): Behavior[SessionCommand] = Behaviors.withTimers { timers =>
    Behaviors.setup { context =>
      import S3Protocol._
      val accepted = mutable.Map.empty[Int, S3Part]
      val attempts = mutable.Map.empty[String, InFlight]
      var state: SessionState = Active

      def pendingCompletion: Option[Completing] = state match {
        case completion: Completing => Some(completion)
        case Closing(completion) => completion
        case Active => None
      }
      def isClosing: Boolean = state match {
        case Closing(_) => true
        case _ => false
      }
      def activity(): Unit = if (state == Active) timers.startSingleTimer("idle", Expire, storage.settings.uploadIdleTimeout)
      def finishAttempt(token: String): Unit = {
        timers.cancel(token)
        attempts.remove(token).foreach(_.release())
      }
      def stopIfIdle(): Behavior[SessionCommand] = state match {
        case Closing(None) if attempts.isEmpty => Behaviors.stopped
        case _ => Behaviors.same
      }
      def invalidate(): Unit = {
        state = Closing(pendingCompletion)
        manager ! Invalidated(uploadId)
        timers.cancel("idle")
        attempts.values.foreach(_.transfer.cancel())
        pendingCompletion.foreach(_.transfer.cancel())
        storage.closeSession(uploadId)
      }
      def validateParts(selection: Vector[(Int, String)], cancelled: AtomicBoolean): Vector[S3Part] = {
        if (cancelled.get()) throw operationAborted
        if (selection.isEmpty || selection.size > 10000 || selection.exists(p => p._1 < 1 || p._1 > 10000)) throw invalid("Invalid part count or number")
        if (selection.map(_._1) != selection.map(_._1).distinct.sorted) throw S3Error(400, "InvalidPartOrder", "Parts must be in ascending order")
        val parts = selection.map { case (number, etag) =>
          accepted.get(number).filter(_.etag == etag).getOrElse(throw S3Error(400, "InvalidPart", "A part is missing or its ETag does not match"))
        }
        if (parts.dropRight(1).exists(_.size < 5L * 1024 * 1024)) throw S3Error(400, "EntityTooSmall", "A nonfinal part is smaller than 5 MiB")
        parts
      }
      def publishCompletion(staged: S3Staged, transfer: S3Transfer, etag: String,
                            completionCondition: Option[String], cancelled: AtomicBoolean): Future[S3Object] = {
        // Until publish returns its future, this session owns the assembled file.
        Try {
          transfer.check()
          storage.publish(bucket, key, staged, ct, condition.toVector ++ completionCondition.toVector, Some(etag), () => {
            if (cancelled.get()) throw operationAborted
            transfer.check()
          })
        } match {
          case Success(publication) => publication
          case Failure(error) => storage.discard(staged.path).flatMap(_ => Future.failed(error))
        }
      }
      def startCompletion(parts: Vector[S3Part], completionCondition: Option[String],
                          reply: ActorRef[Try[S3Object]], cancelled: AtomicBoolean): Unit = {
        Try(transfers.acquire()) match {
          case Failure(error) => reply ! Failure(error)
          case Success(transfer) =>
            val release = storage.reserveSession(uploadId)
            state = Completing(transfer, release)
            timers.cancel("idle")
            timers.startSingleTimer("completion", CompletionExpired, storage.settings.requestTimeout)
            val etagDigest = MessageDigest.getInstance("MD5")
            parts.foreach(p => etagDigest.update(unhex(p.etag)))
            val etag = hex(etagDigest.digest()) + "-" + parts.size
            val operation = storage.assemble(uploadId, parts, transfer)
              .flatMap(staged => publishCompletion(staged, transfer, etag, completionCondition, cancelled))
              .andThen { case _ => release(); transfer.release() }
            context.pipeToSelf(operation)(result => Completed(result, reply))
        }
      }
      activity()
      Behaviors.receiveMessage[SessionCommand] {
        case Begin(number, transfer, reply) =>
          state match {
            case Closing(_) => reply ! Failure(noSuchUpload)
            case _: Completing => reply ! Failure(operationAborted)
            case Active if number < 1 || number > 10000 => reply ! Failure(invalid("Part number must be between 1 and 10000"))
            case Active =>
              val token = id()
              val release = storage.reserveSession(uploadId)
              attempts.update(token, InFlight(number, transfer, release))
              timers.startSingleTimer(token, AttemptExpired(token), storage.settings.requestTimeout)
              activity()
              context.pipeToSelf(storage.temporary(uploadId))(result => PathReady(token, result, reply))
          }
          Behaviors.same
        case PathReady(token, result, reply) =>
          if (isClosing || !attempts.contains(token)) {
            result.foreach(storage.discard)
            finishAttempt(token)
            reply ! Failure(noSuchUpload)
          } else result match {
            case Success(path) => reply ! Success(Attempt(token, path))
            case Failure(error) => finishAttempt(token); reply ! Failure(error)
          }
          stopIfIdle()
        case Register(token, result, reply) =>
          attempts.get(token) match {
            case None =>
              result.foreach(s => if (!accepted.valuesIterator.exists(_.path == s.path)) storage.discard(s.path))
              reply ! Failure(noSuchUpload)
            case Some(attempt) =>
              result match {
                case Success(staged) if state == Active =>
                  val total = accepted.valuesIterator.map(_.size).sum - accepted.get(attempt.number).map(_.size).getOrElse(0L)
                  if (staged.size > storage.settings.maxObjectSize - total) {
                    storage.discard(staged.path)
                    reply ! Failure(S3Error(400, "EntityTooLarge", "Accepted parts exceed the configured object size"))
                  } else {
                    val part = S3Part(attempt.number, staged.path, staged.size, staged.md5)
                    accepted.put(part.number, part).foreach(old => storage.discard(old.path))
                    reply ! Success(part)
                  }
                case Success(staged) => storage.discard(staged.path); reply ! Failure(noSuchUpload)
                case Failure(error) => reply ! Failure(error)
              }
              finishAttempt(token)
              activity()
          }
          stopIfIdle()
        case Progress(token) =>
          if (attempts.contains(token)) activity()
          Behaviors.same
        case AttemptExpired(token) =>
          attempts.get(token).foreach(_.transfer.cancel())
          finishAttempt(token)
          stopIfIdle()
        case CompletionExpired =>
          pendingCompletion.foreach(_.transfer.cancel())
          Behaviors.same
        case CancelCompletion =>
          pendingCompletion.foreach(_.transfer.cancel())
          Behaviors.same
        case Complete(selection, completionCondition, reply, cancelled) =>
          state match {
            case Closing(_) => reply ! Failure(noSuchUpload)
            case _: Completing => reply ! Failure(operationAborted)
            case Active if attempts.nonEmpty => reply ! Failure(operationAborted)
            case Active => Try(validateParts(selection, cancelled)) match {
              case Failure(error) => reply ! Failure(error); activity()
              case Success(parts) => startCompletion(parts, completionCondition, reply, cancelled)
            }
          }
          Behaviors.same
        case Completed(result, reply) =>
          timers.cancel("completion")
          result match {
            case Success(value) => state = Closing(); storage.closeSession(uploadId); manager ! Published(uploadId, value, reply)
            case Failure(error) if isClosing => state = Closing(); reply ! Failure(error); storage.closeSession(uploadId)
            case Failure(error) => state = Active; reply ! Failure(error); activity()
          }
          stopIfIdle()
        case Abort(reply) =>
          state match {
            case Closing(_) => reply ! Failure(noSuchUpload)
            case _: Completing => reply ! Failure(operationAborted)
            case Active => invalidate(); manager ! Aborted(uploadId, reply)
          }
          stopIfIdle()
        case Shutdown => invalidate(); stopIfIdle()
        case Expire => invalidate(); stopIfIdle()
      }.receiveSignal {
        case (_, PostStop) =>
          attempts.values.foreach { attempt => attempt.transfer.cancel(); attempt.release() }
          pendingCompletion.foreach { completion => completion.transfer.cancel(); completion.release() }
          storage.closeSession(uploadId)
          Behaviors.same
      }
    }
  }
}
