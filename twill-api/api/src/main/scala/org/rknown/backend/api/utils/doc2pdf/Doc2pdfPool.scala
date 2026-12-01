package org.rknown.backend.api.utils.doc2pdf

import com.typesafe.scalalogging.Logger
import org.apache.pekko.Done
import org.apache.pekko.actor.Cancellable
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior, PostStop}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.rknown.backend.api.utils.Doc2pdfService.ConversionRequest
import org.rknown.backend.api.utils.doc2pdf.DockerContainerClient.{ContainerCleanup, ConversionContainer, PreparedImage}
import org.rknown.backend.api.utils.doc2pdf.DockerConversionRuntime.{ConversionSession, Operations}
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.core.util.FutureOps.waitForAll

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.concurrent.duration._
import scala.util.{Failure, Success, Try}

object Doc2pdfPool {
  sealed trait Command
  private final case class Submit(job: Submission) extends Command
  private final case class Stop(reply: Promise[Done]) extends Command
  private case object Tick extends Command
  private final case class Connected(result: Try[DockerContainerClient]) extends Command
  private final case class Initialization(image: PreparedImage, containers: Vector[ConversionContainer])
  private final case class Initialized(result: Try[Initialization]) extends Command
  private final case class Validated(result: Try[Done]) extends Command
  private final case class Prepared(id: String, generation: Long, result: Try[Unit]) extends Command
  private final case class Created(id: String, generation: Long, result: Try[ConversionContainer]) extends Command
  private final case class Started(id: String, generation: Long, result: Try[ConversionSession]) extends Command
  private final case class Probed(id: String, generation: Long, result: Try[Boolean]) extends Command
  private final case class Probe(id: String, generation: Long) extends Command
  private final case class Invoked(id: String, generation: Long, result: Try[Seq[String]]) extends Command
  private final case class Cleaned(id: String, generation: Long, result: Try[ContainerCleanup]) extends Command
  private final case class Expired(id: String, generation: Long, phase: Phase) extends Command
  private final case class IdleExpired(id: String, generation: Long) extends Command
  private final case class Scanned(result: Try[Vector[ConversionContainer]]) extends Command
  private final case class DetachedCleaned(name: String, attempt: Long, container: ConversionContainer, result: Try[ContainerCleanup]) extends Command
  private final case class DetachedExpired(name: String, attempt: Long) extends Command
  private final case class SessionClosed(session: ConversionSession, result: Try[Done]) extends Command
  private case object ShutdownExpired extends Command
  private final case class Closed(result: Try[Done]) extends Command

  private sealed trait Phase
  private case object Preparing extends Phase
  private case object Creating extends Phase
  private case object Starting extends Phase
  private case object Probing extends Phase
  private case object Invoking extends Phase
  private case object Cleaning extends Phase
  private case object Quarantined extends Phase
  private case object Idle extends Phase
  private final case class PhaseTimer(id: String)
  private final case class IdleTimer(id: String)
  private final case class ProbeTimer(id: String)
  private final case class DetachedTimer(name: String)

  private def error(code: String, message: String, status: Int = 503): ServiceException =
    ServiceException("Doc2pdfDocker", code, message, status)

  /** The caller may expire pending admission, but cannot cancel an admitted lease by losing its response. */
  private final class Submission(val request: ConversionRequest, val prepare: () => Future[Unit]) {
    val id: String = UUID.randomUUID().toString
    val result: Promise[Seq[String]] = Promise()
    private val admission = new AtomicInteger(0)
    private val preparation = new AtomicInteger(0)
    @volatile private var timer: Option[Cancellable] = None
    def installTimer(value: Cancellable): Unit = {
      timer = Some(value)
      if (admission.get() != 0) value.cancel()
    }
    def admit(): Boolean = {
      val accepted = admission.compareAndSet(0, 1)
      if (accepted) timer.foreach(_.cancel())
      accepted
    }
    def reject(cause: Throwable): Unit = if (admit()) result.tryFailure(cause)
    def expire(): Unit = if (admission.compareAndSet(0, 2)) {
      result.tryFailure(error("AdmissionTimeout", "Conversion admission did not complete in time."))
    }
    def cancelPreparation(): Unit = { preparation.compareAndSet(0, 2); () }
    def startPreparation(): Future[Unit] = {
      if (preparation.compareAndSet(0, 1)) prepare()
      else Future.failed(error("PreparationCancelled", "Conversion preparation was cancelled before it started."))
    }
  }

  def submit(pool: ActorRef[Command], request: ConversionRequest, prepare: () => Future[Unit], timeout: FiniteDuration)
            (implicit system: ActorSystem[_], ec: ExecutionContext): Future[Seq[String]] = {
    val job = new Submission(request, prepare)
    job.installTimer(system.scheduler.scheduleOnce(timeout, () => job.expire()))
    pool ! Submit(job)
    job.result.future
  }

  def stop(pool: ActorRef[Command]): Future[Done] = {
    val reply = Promise[Done]()
    pool ! Stop(reply)
    reply.future
  }

  private final class Slot(val id: String, val name: String, val orphan: Boolean) {
    var generation = 0L
    var phase: Phase = Quarantined
    var job: Option[Submission] = None
    var container: Option[ConversionContainer] = None
    var session: Option[ConversionSession] = None
    var pending = false
    var aborted = false
    var requireRemoval = true
    var failure: Option[Throwable] = None
    var startupDeadline: Deadline = Deadline.now
  }

  /** Zombies and stopped disk leftovers do not consume conversion slots. */
  private final class DetachedContainer(val name: String, var container: ConversionContainer) {
    var attempt = 0L
    var pending = false
    var retryAfter: Deadline = Deadline.now
  }

  def apply(settings: Doc2pdfSettings.Docker, connectEngine: () => Future[DockerContainerClient], runtime: Operations, ready: Promise[Done])
           (implicit ec: ExecutionContext): Behavior[Command] = Behaviors.setup { context =>
    Behaviors.withTimers { timers =>
      val logger = Logger[Doc2pdfPool.type]
      val ownerId = UUID.randomUUID().toString
      val slots = mutable.Map.empty[String, Slot]
      val detached = mutable.Map.empty[String, DetachedContainer]
      val pendingCreates = mutable.Map.empty[(String, Long), String]
      val pendingStarts = mutable.Map.empty[(String, Long), Future[ConversionSession]]
      val unclosedSessions = mutable.Map.empty[String, ConversionSession]
      val pendingSessionCloses = mutable.Set.empty[String]
      val retiredDuringScan = mutable.Set.empty[String]
      val stopReplies = mutable.ArrayBuffer.empty[Promise[Done]]
      var engine: Option[DockerContainerClient] = None
      var image: Option[PreparedImage] = None
      var pendingConnection: Option[Future[DockerContainerClient]] = None
      var accepting = false
      var initializing = false
      var initialScanPending = false
      var validating = false
      var scanning = false
      var stopping = false
      var closingResources = false
      var closedResult: Option[Try[Done]] = None

      def logFailure(operation: String, cause: Throwable): Unit =
        logger.warn(s"[Doc2pdfDocker] $operation failed (${cause.getClass.getSimpleName}).")

      def completeStop(result: Try[Done]): Unit = if (closedResult.isEmpty) {
        closedResult = Some(result)
        stopReplies.foreach(_.tryComplete(result))
        stopReplies.clear()
        result.failed.foreach(cause => logFailure("Shutdown", cause))
      }

      def closeSdkResources(): Future[Done] = {
        // Snapshot actor-owned handles; the finalizers do not depend on future mailbox processing.
        val known = (slots.values.flatMap(_.session) ++ unclosedSessions.values).toVector.distinct
        val closes = known.map(runtime.closeSession) ++ pendingStarts.values.toVector.map(_.transformWith {
          case Success(session) => runtime.closeSession(session)
          case Failure(_) => Future.successful(Done)
        })
        closes.headOption.fold(Future.successful(Done))(first => waitForAll(first, closes.tail: _*).map(_ => Done))
      }

      def engineHandle: Option[Future[DockerContainerClient]] = engine.map(Future.successful).orElse(pendingConnection)

      def closeEngine(): Future[Done] = engineHandle.fold[Future[Done]](Future.successful(Done))(_.transformWith[Done] {
        case Success(client) => client.close()
        case Failure(_) => Future.successful(Done)
      })

      def closeResources(force: Boolean = false): Unit = if (!closingResources && stopping &&
        (force || slots.isEmpty && detached.isEmpty && pendingCreates.isEmpty && pendingStarts.isEmpty && pendingConnection.isEmpty && pendingSessionCloses.isEmpty && !initialScanPending && !validating && !scanning)) {
        closingResources = true
        timers.cancel(Tick)
        val incomplete = slots.nonEmpty || detached.nonEmpty || pendingCreates.nonEmpty || pendingStarts.nonEmpty || pendingConnection.nonEmpty || initialScanPending || validating || scanning
        runtime.stop()
        val runtimeClose = closeSdkResources()
        val engineClose = closeEngine()
        val close = waitForAll(runtimeClose, engineClose).map { _ =>
          if (incomplete) throw error("CleanupIncomplete", "Doc2pdf shutdown left resources for reconciliation on the next start.")
          Done
        }
        context.pipeToSelf(close)(Closed)
      }

      def closeSession(session: ConversionSession): Unit = {
        unclosedSessions.update(session.container.id, session)
        if (pendingSessionCloses.add(session.container.id))
          context.pipeToSelf(runtime.closeSession(session))(result => SessionClosed(session, result))
      }

      def validateReady(): Unit = if (!stopping && !accepting && initializing && !validating && !slots.values.exists(_.orphan)) {
        validating = true
        context.pipeToSelf(runtime.initialize())(Validated)
      }

      def registerDetached(ref: ConversionContainer): Unit = {
        val existing = detached.get(ref.name).orElse(detached.values.find(_.container.id == ref.id))
        existing match {
          case Some(value) if ref.id != ref.name && value.container != ref =>
            value.container = ref
            value.retryAfter = Deadline.now
          case Some(_) => ()
          case None => detached.update(ref.name, new DetachedContainer(ref.name, ref))
        }
      }

      def pumpDetached(): Unit = if (!closingResources && engine.isDefined) {
        val available = settings.maxContainers - detached.values.count(_.pending)
        detached.values.filter(value => !value.pending && value.retryAfter.timeLeft <= Duration.Zero)
          .take(available.max(0)).toVector.foreach { value =>
            value.pending = true
            value.attempt += 1
            val attempt = value.attempt
            val ref = value.container
            timers.startSingleTimer(DetachedTimer(value.name), DetachedExpired(value.name, attempt), settings.timeouts.cleanup)
            context.pipeToSelf(engine.get.cleanup(ref, requireRemoval = true))(result => DetachedCleaned(value.name, attempt, ref, result))
          }
      }

      def removeSlot(slot: Slot, cleanup: Option[ContainerCleanup] = None): Unit = {
        if (scanning) retiredDuringScan.add(slot.name)
        slots.remove(slot.id)
        timers.cancel(PhaseTimer(slot.id))
        timers.cancel(IdleTimer(slot.id))
        timers.cancel(ProbeTimer(slot.id))
        slot.failure.foreach(cause => slot.job.foreach(_.result.tryFailure(cause)))
        cleanup.filterNot(_.removed).foreach(_ => slot.container.foreach { ref =>
          registerDetached(ref)
          logger.warn(s"[Doc2pdfDocker] Stopped container ${ref.name} remains pending removal.")
        })
        validateReady()
        closeResources()
      }

      def releaseCreate(slot: Slot, cause: Throwable): Unit = {
        slot.aborted = true
        if (slot.failure.isEmpty) slot.failure = Some(cause)
        // Register before removal so shutdown cannot close the Engine between these operations.
        registerDetached(slot.container.getOrElse(ConversionContainer(slot.name, slot.name)))
        removeSlot(slot)
        pumpDetached()
      }

      def arm(slot: Slot, phase: Phase, timeout: FiniteDuration): Unit = {
        slot.phase = phase
        timers.startSingleTimer(PhaseTimer(slot.id), Expired(slot.id, slot.generation, phase), timeout)
      }

      def cleanup(slot: Slot): Unit = if (!closingResources && !slot.pending) {
        slot.session.foreach(closeSession)
        slot.pending = true
        arm(slot, Cleaning, settings.timeouts.cleanup)
        val ref = slot.container.getOrElse(ConversionContainer(slot.name, slot.name))
        val generation = slot.generation
        context.pipeToSelf(engine.get.cleanup(ref, slot.requireRemoval))(result => Cleaned(slot.id, generation, result))
      }

      def abort(slot: Slot, cause: Throwable): Unit = {
        slot.aborted = true
        if (slot.failure.isEmpty) slot.failure = Some(cause)
        timers.cancel(PhaseTimer(slot.id))
        timers.cancel(ProbeTimer(slot.id))
        if (slot.phase == Preparing) slot.job.foreach(_.cancelPreparation())
        if (slot.phase == Creating) releaseCreate(slot, cause)
        else {
          // Started preparation and start calls must settle; invocation can be terminated immediately.
          if (slot.phase == Invoking || slot.phase == Probing || slot.phase == Idle) slot.pending = false
          if (!slot.pending) {
            if (slot.container.isDefined || slot.phase == Starting) cleanup(slot)
            else removeSlot(slot)
          }
        }
      }

      def probe(slot: Slot): Unit = if (!slot.pending && !slot.aborted) {
        if (slot.startupDeadline.timeLeft <= Duration.Zero) abort(slot, error("StartupTimeout", "Conversion startup exceeded its deadline."))
        else {
          slot.pending = true
          arm(slot, Probing, slot.startupDeadline.timeLeft)
          val generation = slot.generation
          context.pipeToSelf(runtime.probe(engine.get, slot.container.get))(result => Probed(slot.id, generation, result))
        }
      }

      def invoke(slot: Slot): Unit = {
        slot.pending = true
        arm(slot, Invoking, settings.timeouts.invocation)
        val generation = slot.generation
        context.pipeToSelf(runtime.invoke(slot.session.get, slot.job.get.request))(result => Invoked(slot.id, generation, result))
      }

      def inspectEnvironment(client: DockerContainerClient): Unit = {
        initialScanPending = true
        context.pipeToSelf(client.preflight().flatMap(prepared => client.findOwned().map(refs => Initialization(prepared, refs))))(Initialized)
      }

      def initialize(): Unit = if (!initializing && !stopping) {
        initializing = true
        engine match {
          case Some(client) => inspectEnvironment(client)
          case None =>
            val connection = Future.fromTry(Try(connectEngine())).flatten
            pendingConnection = Some(connection)
            context.pipeToSelf(connection)(Connected)
        }
      }

      def isTracked(ref: ConversionContainer): Boolean =
        slots.values.exists(slot => slot.name == ref.name || slot.container.exists(_.id == ref.id))

      def adoptOrphans(containers: Vector[ConversionContainer]): Unit = containers.foreach { ref =>
        val tracked = slots.values.find(slot => slot.container.exists(_.id == ref.id) || slot.name == ref.name)
        if (tracked.isEmpty && !detached.values.exists(value => value.name == ref.name || value.container.id == ref.id)) {
          val slot = new Slot(UUID.randomUUID().toString, ref.name, orphan = true)
          slot.container = Some(ref)
          slots.update(slot.id, slot)
          accepting = false
          initializing = true
          cleanup(slot)
        }
      }

      def findZombies(containers: Vector[ConversionContainer]): Unit = {
        containers.filterNot(isTracked).foreach(registerDetached)
        pumpDetached()
      }

      def scanOwned(): Unit = if (!closingResources && engine.isDefined && !scanning && !initialScanPending) {
        scanning = true
        retiredDuringScan.clear()
        context.pipeToSelf(engine.get.findOwned())(Scanned)
      }

      timers.startTimerWithFixedDelay(Tick, settings.timeouts.reconciliationInterval)
      initialize()

      Behaviors.receiveMessage[Command] {
        case Submit(job) =>
          if (stopping || closingResources) job.reject(error("ServiceUnavailable", "Doc2pdf is shutting down."))
          else if (!accepting) job.reject(error("ServiceUnavailable", "Docker conversion initialization or reconciliation is incomplete."))
          else {
            val idle = slots.values.find(_.phase == Idle)
            if (idle.isEmpty && slots.size >= settings.maxContainers) job.reject(error("ServiceBusy", "Doc2pdf conversion capacity is fully occupied."))
            else if (job.admit()) {
              val slot = idle.getOrElse {
                val id = UUID.randomUUID().toString.replace("-", "")
                val name = s"twill-doc2pdf-${settings.installationId.take(16)}-$id"
                val value = new Slot(id, name, orphan = false)
                slots.update(id, value)
                value
              }
              timers.cancel(IdleTimer(slot.id))
              slot.generation += 1
              slot.job = Some(job)
              slot.failure = None
              slot.aborted = false
              slot.pending = true
              arm(slot, Preparing, settings.timeouts.preparation)
              val preparation = Future(job.startPreparation()).flatMap(identity)
              val generation = slot.generation
              context.pipeToSelf(preparation)(result => Prepared(slot.id, generation, result))
            }
          }
          Behaviors.same

        case Connected(result) =>
          pendingConnection = None
          if (!closingResources) result match {
            case Success(client) =>
              engine = Some(client)
              if (stopping) scanOwned() else inspectEnvironment(client)
            case Failure(cause) => initializing = false; logFailure("Docker connection", cause)
          }
          closeResources()
          Behaviors.same

        case Initialized(result) =>
          initialScanPending = false
          result match {
            case Success(value) => image = Some(value.image); adoptOrphans(value.containers); validateReady()
            case Failure(cause) => initializing = false; logFailure("Docker preflight", cause)
          }
          closeResources()
          Behaviors.same

        case Validated(result) =>
          validating = false
          if (!stopping) result match {
            case Success(_) =>
              if (!slots.values.exists(_.orphan)) { accepting = true; initializing = false; ready.trySuccess(Done) }
            case Failure(cause: ServiceException) if cause.code == "StorageConfigurationInvalid" =>
              initializing = false
              ready.tryFailure(cause)
              logFailure("S3 configuration (bucket, endpoint, region or fixed credentials)", cause)
            case Failure(cause) => initializing = false; logFailure("S3/runtime initialization", cause)
          }
          closeResources()
          Behaviors.same

        case Prepared(id, generation, result) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Preparing).foreach { slot =>
            slot.pending = false
            if (slot.aborted || stopping) abort(slot, slot.failure.getOrElse(error("ServiceUnavailable", "Conversion stopped during preparation.")))
            else result match {
              case Failure(cause) => abort(slot, cause)
              case Success(_) =>
                slot.startupDeadline = settings.timeouts.startup.fromNow
                if (slot.session.isDefined) probe(slot)
                else {
                  slot.pending = true
                  arm(slot, Creating, slot.startupDeadline.timeLeft.max(1.nanosecond))
                  pendingCreates.update((id, generation), slot.name)
                  context.pipeToSelf(runtime.create(engine.get, image.get, slot.name, ownerId, slot.job.get.id))(value => Created(id, generation, value))
                }
            }
          }
          Behaviors.same

        case Created(id, generation, result) =>
          pendingCreates.remove((id, generation))
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Creating) match {
            case Some(slot) =>
              slot.pending = false
              result match {
                case Success(ref) =>
                  slot.container = Some(ref)
                  if (slot.aborted || stopping || slot.startupDeadline.timeLeft <= Duration.Zero)
                    releaseCreate(slot, slot.failure.getOrElse(error("StartupTimeout", "Conversion startup exceeded its deadline.")))
                  else {
                    slot.pending = true
                    arm(slot, Starting, slot.startupDeadline.timeLeft.max(1.nanosecond))
                    val start = runtime.start(engine.get, ref)
                    pendingStarts.update((id, generation), start)
                    context.pipeToSelf(start)(value => Started(id, generation, value))
                  }
                case Failure(cause) =>
                  logFailure("Container creation", cause)
                  releaseCreate(slot, error("StartupFailed", "The conversion container could not be created."))
              }
            case None =>
              result match {
                case Success(ref) if !isTracked(ref) => registerDetached(ref); pumpDetached()
                case Success(_) => ()
                case Failure(cause) => logFailure("Late container creation", cause)
              }
          }
          closeResources()
          Behaviors.same

        case Started(id, generation, result) =>
          pendingStarts.remove((id, generation))
          if (!closingResources) slots.get(id).filter(slot => slot.generation == generation && slot.phase == Starting) match {
            case Some(slot) =>
              slot.pending = false
              result match {
                case Success(session) =>
                  slot.session = Some(session)
                  slot.requireRemoval = false
                  if (slot.aborted || stopping) cleanup(slot) else probe(slot)
                case Failure(cause) =>
                  logFailure("Container startup", cause)
                  abort(slot, error("StartupFailed", "The conversion container could not be started."))
              }
            case None => result.foreach { session =>
              if (!slots.values.exists(_.session.contains(session))) closeSession(session)
            }
          }
          closeResources()
          Behaviors.same

        case Probed(id, generation, result) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Probing).foreach { slot =>
            slot.pending = false
            if (slot.aborted || stopping) cleanup(slot)
            else result match {
              case Success(true) =>
                if (slot.startupDeadline.timeLeft <= Duration.Zero) abort(slot, error("StartupTimeout", "Conversion startup exceeded its deadline."))
                else invoke(slot)
              case Success(false) => timers.startSingleTimer(ProbeTimer(id), Probe(id, generation), 100.millis)
              case Failure(cause) =>
                logFailure("Container readiness", cause)
                abort(slot, error("StartupFailed", "The conversion endpoint could not become ready."))
            }
          }
          Behaviors.same

        case Probe(id, generation) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Probing).foreach(probe)
          Behaviors.same

        case Invoked(id, generation, result) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Invoking).foreach { slot =>
            slot.pending = false
            timers.cancel(PhaseTimer(id))
            result match {
              case Success(files) =>
                slot.job.foreach(_.result.trySuccess(files))
                slot.job = None
                if (settings.pool.enabled && !stopping) {
                  slot.phase = Idle
                  timers.startSingleTimer(IdleTimer(id), IdleExpired(id, generation), settings.pool.idleTimeout)
                } else cleanup(slot)
              case Failure(cause) => abort(slot, cause)
            }
          }
          Behaviors.same

        case Expired(id, generation, phase) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == phase).foreach { slot =>
            if (phase == Cleaning) {
              slot.phase = Quarantined
              logger.warn(s"[Doc2pdfDocker] Cleanup deadline exceeded for ${slot.name}; capacity remains reserved.")
            } else abort(slot, error(if (phase == Preparing) "PreparationTimeout" else if (phase == Invoking) "InvocationTimeout" else "StartupTimeout",
              "The conversion phase exceeded its configured deadline.", if (phase == Invoking || phase == Preparing) 504 else 503))
          }
          Behaviors.same

        case IdleExpired(id, generation) =>
          slots.get(id).filter(slot => slot.generation == generation && slot.phase == Idle).foreach(cleanup)
          Behaviors.same

        case Cleaned(id, generation, result) =>
          slots.get(id).filter(slot => slot.generation == generation && (slot.phase == Cleaning || slot.phase == Quarantined)).foreach { slot =>
            slot.pending = false
            timers.cancel(PhaseTimer(id))
            result match {
              case Success(value) if value.terminated => removeSlot(slot, Some(value)); pumpDetached()
              case Success(_) =>
                slot.phase = Quarantined
                logger.warn(s"[Doc2pdfDocker] Termination of ${slot.name} is unconfirmed; capacity remains reserved.")
              case Failure(cause) => slot.phase = Quarantined; logFailure("Container cleanup", cause)
            }
          }
          Behaviors.same

        case SessionClosed(session, result) =>
          pendingSessionCloses.remove(session.container.id)
          result match {
            case Success(_) => unclosedSessions.remove(session.container.id)
            case Failure(cause) => logFailure("SDK client close", cause)
          }
          closeResources()
          Behaviors.same

        case Scanned(result) =>
          scanning = false
          result match {
            case Success(refs) => findZombies(refs.filterNot(ref => retiredDuringScan.contains(ref.name)))
            case Failure(cause) => logFailure("Owned-container reconciliation", cause)
          }
          retiredDuringScan.clear()
          closeResources()
          Behaviors.same

        case DetachedExpired(name, attempt) =>
          detached.get(name).filter(value => value.pending && value.attempt == attempt).foreach { _ =>
            logger.warn(s"[Doc2pdfDocker] Detached cleanup deadline exceeded for $name; conversion capacity remains available.")
          }
          Behaviors.same

        case DetachedCleaned(name, attempt, ref, result) =>
          detached.get(name).filter(value => value.pending && value.attempt == attempt).foreach { value =>
            value.pending = false
            timers.cancel(DetachedTimer(name))
            result match {
              case Success(cleaned) if cleaned.removed && value.container == ref =>
                if (scanning) retiredDuringScan.add(ref.name)
                detached.remove(name)
              case Success(_) if value.container != ref => value.retryAfter = Deadline.now
              case Success(_) => value.retryAfter = settings.timeouts.reconciliationInterval.fromNow
              case Failure(cause) =>
                value.retryAfter = settings.timeouts.reconciliationInterval.fromNow
                logFailure(s"Detached cleanup of $name", cause)
            }
          }
          pumpDetached()
          closeResources()
          Behaviors.same

        case Tick =>
          if (!closingResources) {
            slots.values.filter(slot => slot.phase == Quarantined && !slot.pending).toVector.foreach(cleanup)
            unclosedSessions.values.toVector.foreach(closeSession)
            pumpDetached()
            if (!accepting && !initializing && !stopping && !ready.future.value.exists(_.isFailure)) initialize()
            else if (accepting || stopping) scanOwned()
            closeResources()
          }
          Behaviors.same

        case Stop(reply) =>
          closedResult match {
            case Some(result) => reply.tryComplete(result)
            case None => stopReplies += reply
          }
          if (!stopping) {
            stopping = true
            accepting = false
            runtime.stop()
            ready.tryFailure(error("ServiceUnavailable", "Doc2pdf stopped before initialization completed."))
            timers.startSingleTimer(ShutdownExpired, settings.timeouts.shutdown)
            scanOwned()
            slots.values.toVector.foreach { slot =>
              val cause = if (slot.phase == Invoking) error("InvocationUncertain", "Shutdown interrupted a started conversion.", 502)
              else error("ServiceUnavailable", "Doc2pdf is shutting down.")
              abort(slot, cause)
            }
            pumpDetached()
            closeResources()
          }
          Behaviors.same

        case ShutdownExpired =>
          slots.values.foreach(slot => logger.warn(s"[Doc2pdfDocker] Shutdown left ${slot.name} in ${slot.phase}; pending I/O: ${slot.pending}."))
          detached.values.foreach(value => logger.warn(s"[Doc2pdfDocker] Shutdown left detached container ${value.name}; pending I/O: ${value.pending}."))
          pendingCreates.values.foreach(name => logger.warn(s"[Doc2pdfDocker] Shutdown left an unresolved create for $name."))
          pendingStarts.keys.foreach { case (id, _) => logger.warn(s"[Doc2pdfDocker] Shutdown left an unresolved SDK startup for slot $id.") }
          if (pendingConnection.isDefined) logger.warn("[Doc2pdfDocker] Shutdown left an unresolved Engine connection.")
          closeResources(force = true)
          // Closing a transport is best effort; it cannot extend the coordinated shutdown deadline.
          completeStop(Failure(error("CleanupIncomplete", "Doc2pdf shutdown exceeded its deadline; remaining resources require reconciliation.")))
          Behaviors.same

        case Closed(result) =>
          timers.cancelAll()
          completeStop(result)
          Behaviors.same
      }.receiveSignal {
        case (_, PostStop) =>
          // Unexpected actor death causes the parent to stop; labels allow the next owner to reconcile.
          if (!closingResources) {
            runtime.stop()
            val sdkClose = closeSdkResources()
            val engineCleanup = engineHandle.fold[Future[Done]](Future.successful(Done))(_.transformWith[Done] {
              case Success(client) =>
                client.findOwned().flatMap { refs =>
                  val cleanup = refs.map(ref => client.cleanup(ref, requireRemoval = true))
                  cleanup.headOption.fold(Future.successful(Done))(first => waitForAll(first, cleanup.tail: _*).map(_ => Done))
                }.transformWith[Done](_ => client.close())
              case Failure(_) => Future.successful(Done)
            })
            waitForAll(sdkClose, engineCleanup).failed.foreach(cause => logFailure("Actor-stop cleanup", cause))
          }
          Behaviors.same
      }
    }
  }
}
