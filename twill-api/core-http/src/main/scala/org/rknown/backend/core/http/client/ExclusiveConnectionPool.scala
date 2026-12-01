package org.rknown.backend.core.http.client

import org.apache.pekko.actor.typed._
import org.apache.pekko.actor.typed.scaladsl.AskPattern.Askable
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model.{HttpRequest, HttpResponse, Uri}
import org.apache.pekko.stream.scaladsl.{Flow, Keep, Sink}
import org.apache.pekko.stream.typed.scaladsl.ActorSource
import org.apache.pekko.stream.{BufferOverflowException, CompletionStrategy, Materializer}
import org.apache.pekko.util.Timeout
import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.pekko.actor.ActorBuilder
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.{Command, Element, ExclusiveRequestor, GetStats, RootExclusiveRequestor, Stats}

import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future, Promise, duration}
import scala.language.postfixOps
import scala.reflect.ClassTag
import scala.util.{Failure, Success, Try}

class ExclusiveConnectionPool[+T <: TypedHost] private(sender: ActorRef[Command],
                                                       defaultStrategy: Option[Stats => Option[BufferOverflowException]],
                                                       defaultLimit: Int,
                                                       defaultCapacity: Int,
                                                       defaultTimeout: FiniteDuration)
                                                      (implicit timeout: Timeout, scheduler: Scheduler) extends RootExclusiveRequestor[T] {
  self =>

  private var counter = 0
  private val queue = collection.mutable.SortedSet.empty[(Int, Promise[Boolean])](Ordering.by(_._1))
  private lazy val safeRequestor = new ExclusiveRequestor[T] {
    def request(request: HttpRequest): Future[HttpResponse] = self.request(request)
  }

  def unsafeRequestor: ExclusiveRequestor[T] = safeRequestor

  def to[A <: TypedHost]: ExclusiveConnectionPool[A] = new ExclusiveConnectionPool[A](sender, defaultStrategy, defaultLimit, defaultCapacity, defaultTimeout)

  def request(request: HttpRequest): Future[HttpResponse] = {
    val response = Promise[HttpResponse]()
    sender ! Element(request, response)
    response.future
  }

  private def requestIf(request: HttpRequest, strategy: Option[Stats => Option[BufferOverflowException]])(implicit ec: ExecutionContext): Future[HttpResponse] = getExclusiveRequestor(strategy).flatMap(_.request(request))

  def requestIf(request: HttpRequest, strategy: Stats => Option[BufferOverflowException])(implicit ec: ExecutionContext): Future[HttpResponse] = requestIf(request, Some(strategy))

  def requestIf(request: HttpRequest)(implicit ec: ExecutionContext): Future[HttpResponse] = requestIf(request, None)

  private def borrowNext(): Unit = queue.synchronized {
    if (queue.nonEmpty) {
      val queuedItem = queue.head
      queue.remove(queuedItem)
      queuedItem._2.trySuccess(true)
    } else {
      counter -= 1
    }
  }

  def borrow[A](limit: Int, capacity: Int, timeout: FiniteDuration)(f: ExclusiveRequestor[T] => Future[A])(implicit ec: ExecutionContext): Future[A] = {
    queue.synchronized {
      if (counter >= limit) {
        //request queueing
        if (queue.size >= capacity) {
          //max queue capacity reached - throw exception
          val msg = if (capacity == 0) s"Max borrowed connections [$limit] reached." else s"Max borrowed connections queue capacity [$capacity] reached."
          ExclusiveConnectionPool.logger.warn(msg)
          Future.failed(BufferOverflowException(msg))
        } else {
          //new request item to queue
          val p = Promise[Boolean]()
          val id = queue.size + 1
          val item = id -> p
          queue += item
          //after timeout the request item is removed from queue and thrown exception
          scheduler.scheduleOnce(timeout, () => {
            queue.synchronized {
              if (queue.remove(item)) {
                val msg = s"Borrow connection timeout [$timeout] reached."
                ExclusiveConnectionPool.logger.warn(msg)
                p.tryFailure(BufferOverflowException(msg))
              }
            }
          })
          p.future.flatMap { _ =>
            val fut = f(safeRequestor)
            fut.onComplete(_ => borrowNext())
            fut
          }
        }
      } else {
        counter += 1
        val res = Future.fromTry(Try(f(safeRequestor))).flatten
        res.onComplete(_ => borrowNext())
        res
      }
    }
  }

  def borrow[A](limit: Int)(f: ExclusiveRequestor[T] => Future[A])(implicit ec: ExecutionContext): Future[A] = borrow(limit, defaultCapacity, defaultTimeout)(f)

  def borrow[A](f: ExclusiveRequestor[T] => Future[A])(implicit ec: ExecutionContext): Future[A] = borrow(defaultLimit)(f)

  private def getExclusiveRequestor(strategy: Option[Stats => Option[BufferOverflowException]])(implicit ec: ExecutionContext): Future[ExclusiveRequestor[T]] = {
    strategy.orElse(defaultStrategy) match {
      case Some(strategy) => (sender ? GetStats).flatMap(strategy(_).map(Future.failed[ExclusiveRequestor[T]]).getOrElse(Future.successful(safeRequestor)))
      case None => Future.successful(safeRequestor)
    }
  }

  def getExclusiveRequestor(strategy: Stats => Option[BufferOverflowException])(implicit ec: ExecutionContext): Future[ExclusiveRequestor[T]] = getExclusiveRequestor(Some(strategy))

  def getExclusiveRequestor(implicit ec: ExecutionContext): Future[ExclusiveRequestor[T]] = getExclusiveRequestor(None)

  private def useExclusiveRequestor[O](strategy: Option[Stats => Option[BufferOverflowException]], f: ExclusiveRequestor[T] => Future[O])(implicit ec: ExecutionContext): Future[O] = {
    getExclusiveRequestor(strategy).flatMap(f)
  }

  def useExclusiveRequestor[O](strategy: Stats => Option[BufferOverflowException], f: ExclusiveRequestor[T] => Future[O])(implicit ec: ExecutionContext): Future[O] = {
    useExclusiveRequestor(Some(strategy), f)
  }

  def useExclusiveRequestor[O](f: ExclusiveRequestor[T] => Future[O])(implicit ec: ExecutionContext): Future[O] = {
    useExclusiveRequestor(None, f)
  }

}

object ExclusiveConnectionPool {

  implicit class PimpedExclusiveConnectionPool[T <: TypedHost](val exclusiveConnectionPool: ExclusiveConnectionPool[T]) extends AnyVal {
    def ::[N <: TypedHost](exclusiveConnectionPool2: ExclusiveConnectionPool[N]): Multi[N, T, Single[T]] = new Multi(exclusiveConnectionPool2, new Single(exclusiveConnectionPool))
  }

  sealed trait Comb[T <: TypedHost] {
    type F[O]

    def useExclusiveRequestors[O](f: ExclusiveRequestor[T] => F[O])(implicit ec: ExecutionContext): Future[O]

    def ::[N <: TypedHost](ecp2: ExclusiveConnectionPool[N]): Comb[N]
  }

  class Single[T <: TypedHost] private[ExclusiveConnectionPool](val ecp: ExclusiveConnectionPool[T]) extends Comb[T] {
    type F[O] = Future[O]

    def useExclusiveRequestors[O](f: ExclusiveRequestor[T] => F[O])(implicit ec: ExecutionContext): Future[O] = {
      ecp.getExclusiveRequestor.flatMap(x => f(x))
    }

    def ::[N <: TypedHost](ecp2: ExclusiveConnectionPool[N]): Multi[N, T, this.type] = new Multi(ecp2, this)
  }

  class Multi[T1 <: TypedHost, T2 <: TypedHost, H <: Comb[T2]] private[ExclusiveConnectionPool](val ecp: ExclusiveConnectionPool[T1], val comb: H) extends Comb[T1] {
    type F[O] = ExclusiveRequestor[T2] => comb.F[O]

    def useExclusiveRequestors[O](f: ExclusiveRequestor[T1] => F[O])(implicit ec: ExecutionContext): Future[O] = {
      ecp.getExclusiveRequestor.flatMap(x => comb.useExclusiveRequestors[O](f(x)))
    }

    def ::[N <: TypedHost](ecp2: ExclusiveConnectionPool[N]): Multi[N, T1, this.type] = new Multi(ecp2, this)
  }

  private val logger = Logger[ExclusiveConnectionPool.type]

  private val counter = new AtomicInteger(0)

  private sealed trait Command

  private sealed trait Event

  private final case class Element(request: HttpRequest, response: Promise[HttpResponse]) extends Command with Event

  private case object Stop extends Event

  private case object Ack extends Command

  private final case class RequestDuration(duration: FiniteDuration) extends Command

  private final case class GetStats(replyTo: ActorRef[Stats]) extends Command

  //private final case class Host(host: String, port: Int, https: Boolean)

  final case class Stats(bufferSize: Int, maxConnections: Int, avgRequestDuration: FiniteDuration, estimatedNewRequestDuration: FiniteDuration)

  trait RootExclusiveRequestor[+T <: TypedHost] extends (HttpRequest => Future[HttpResponse]) with Requestor {
    final def apply(v1: HttpRequest): Future[HttpResponse] = request(v1)
  }

  trait ExclusiveRequestor[+T <: TypedHost] extends RootExclusiveRequestor[T]

  /*trait RequestFlowBuilder {
    def build[T]: Flow[(HttpRequest, T), (Try[HttpResponse], T), Http.HostConnectionPool]
  }*/

  case class MaxOpenRequestsStrategy(maxOpenRequests: Int) extends (Stats => Option[BufferOverflowException]) {
    def apply(v1: Stats): Option[BufferOverflowException] = if (v1.bufferSize > maxOpenRequests) {
      val msg = s"Max open requests [$maxOpenRequests] reached"
      logger.warn(s"$msg: $v1")
      Some(BufferOverflowException(s"$msg."))
    } else {
      None
    }
  }

  case class MaxRequestDurationStrategy(maxRequestDuration: FiniteDuration) extends (Stats => Option[BufferOverflowException]) {
    def apply(v1: Stats): Option[BufferOverflowException] = {
      if (v1.estimatedNewRequestDuration > maxRequestDuration && v1.bufferSize > v1.maxConnections) {
        val msg = s"Estimated request duration is higher than max request duration $maxRequestDuration"
        logger.warn(s"$msg: $v1")
        Some(BufferOverflowException(s"$msg."))
      } else {
        None
      }
    }
  }

  private def logRequest(uri: Uri, dur: FiniteDuration, failed: Boolean): Unit = {
    val msg = s"Request $uri ${if (failed) "failed" else "succeeded"} in $dur."
    if (dur >= Duration(1, duration.SECONDS)) {
      logger.warn(msg)
    } else {
      logger.debug(msg)
    }
  }

  private def sender(flow: Flow[(HttpRequest, (Promise[HttpResponse], (Long, Uri))), (Try[HttpResponse], (Promise[HttpResponse], (Long, Uri))), Http.HostConnectionPool])(implicit materializer: Materializer): Behavior[Command] = {
    Behaviors.setup[Command] { context =>
      val actorRef = context.self
      val (streamSource, hostConnectionPool) = ActorSource.actorRefWithBackpressure[Event, Ack.type](
        actorRef,
        Ack,
        {
          case Stop => CompletionStrategy.draining
        },
        PartialFunction.empty
      ).collect {
        case Element(request, response) => request -> (response -> (System.currentTimeMillis() -> request.uri))
      }.viaMat(flow)((x, y) => x -> y)
        .toMat(Sink.foreach({
          case (Success(resp), (p, (start, uri))) =>
            val dur = Duration(System.currentTimeMillis() - start, duration.MILLISECONDS)
            actorRef ! RequestDuration(dur)
            p.success(resp)
            logRequest(uri, dur, false)
          case (Failure(e), (p, (start, uri))) =>
            val dur = Duration(System.currentTimeMillis() - start, duration.MILLISECONDS)
            actorRef ! RequestDuration(dur)
            p.failure(e)
            logRequest(uri, dur, true)
        }))(Keep.left)
        .run()
      val connections = hostConnectionPool.setup.setup.settings.maxConnections
      val buffer = collection.mutable.Queue.empty[Element]
      val durationsBuffer = collection.mutable.Queue.empty[Long]
      var acked = true
      var durationsSum = 0.0

      Behaviors.receiveMessage[Command] {
        case Ack =>
          acked = true
          if (buffer.nonEmpty) {
            streamSource ! buffer.dequeue()
            acked = false
          }
          Behaviors.same
        case element: Element =>
          if (acked) {
            streamSource ! element
            acked = false
          } else {
            buffer.enqueue(element)
          }
          Behaviors.same
        case RequestDuration(duration) =>
          if (durationsBuffer.length >= 32) {
            durationsSum = durationsSum - durationsBuffer.dequeue()
          }
          val ms = duration.toMillis
          durationsSum = durationsSum + ms
          durationsBuffer.enqueue(ms)
          Behaviors.same
        case GetStats(replyTo) =>
          val avg = if (durationsBuffer.isEmpty) 0.0 else durationsSum / durationsBuffer.length
          val est = Duration((avg * (buffer.length / connections.toDouble).ceil).round, duration.MILLISECONDS)
          replyTo ! Stats(buffer.length, connections, Duration(avg.round, duration.MILLISECONDS), est)
          Behaviors.same
      }.receiveSignal {
        case (_, PostStop) =>
          streamSource ! Stop
          Behaviors.same
      }
    }
  }

  private def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, strategy: Option[Stats => Option[BufferOverflowException]], limit: Int, capacity: Int, timeout: FiniteDuration)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    implicit val _timeout: Timeout = 1 second
    implicit val scheduler: Scheduler = system.scheduler
    new ExclusiveConnectionPool(actorBuilder.spawn(sender(connectionPoolBuilder.build), "ExclusiveConnectionPool-Sender-" + counter.incrementAndGet()), strategy, limit, capacity, timeout)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, strategy: Stats => Option[BufferOverflowException])(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, Some(strategy), Int.MaxValue, 0, Duration.Zero)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, None, Int.MaxValue, 0, Duration.Zero)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, strategy: Stats => Option[BufferOverflowException], limit: Int)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, Some(strategy), limit, 0, Duration.Zero)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, limit: Int)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, None, limit, 0, Duration.Zero)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, strategy: Stats => Option[BufferOverflowException], limit: Int, capacity: Int, timeout: FiniteDuration)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, Some(strategy), limit, capacity, timeout)
  }

  def apply[T <: TypedHost](connectionPoolBuilder: ConnectionPoolBuilder, limit: Int, capacity: Int, timeout: FiniteDuration)(implicit actorBuilder: ActorBuilder, system: ActorSystem[_]): ExclusiveConnectionPool[T] = {
    apply(connectionPoolBuilder, None, limit, capacity, timeout)
  }

  //def getExclusiveRequestor[T1 <: TypedHost, T2 <: TypedHost](implicit ecp1: ExclusiveConnectionPool[T1], ecp2: ExclusiveConnectionPool[T2]): Future[(ExclusiveRequestor[T1], ExclusiveRequestor[T2])] = ecp1.getExclusiveRequestor.zip(ecp2.getExclusiveRequestor)

  class Container private[ExclusiveConnectionPool](connectionPools: Map[Class[_], ExclusiveConnectionPool[TypedHost]]) extends Iterable[ExclusiveConnectionPool[TypedHost]] {
    def iterator: Iterator[ExclusiveConnectionPool[TypedHost]] = connectionPools.valuesIterator

    def +[T <: TypedHost](exclusiveConnectionPool: ExclusiveConnectionPool[T])(implicit tag: ClassTag[T]): Container = {
      new Container(connectionPools + (tag.runtimeClass -> exclusiveConnectionPool))
    }

    def get[T <: TypedHost](implicit tag: ClassTag[T]): Option[ExclusiveConnectionPool[T]] = {
      connectionPools.get(tag.runtimeClass).map(_.asInstanceOf[ExclusiveConnectionPool[T]])
    }

    def apply[T <: TypedHost](implicit tag: ClassTag[T]): ExclusiveConnectionPool[T] = get[T].get

    //def use[T <: TypedHost, O](f: ExclusiveConnectionPool[T] => O)(implicit tag: ClassTag[T]): O = f(apply[T])

    //def useOpt[T <: TypedHost, O](f: ExclusiveConnectionPool[T] => O)(implicit tag: ClassTag[T]): Option[O] = get[T].map(f)
  }

  def newContainer: Container = new Container(Map.empty)

  /*implicit def connectionPoolBuilderToRequestFlowBuilder(connectionPoolBuilder: ConnectionPoolBuilder)(implicit system: ActorSystem[_]): RequestFlowBuilder = new RequestFlowBuilder {
    def build[T]: Flow[(HttpRequest, T), (Try[HttpResponse], T), Http.HostConnectionPool] = connectionPoolBuilder.build[T]
  }*/

}