package org.rknown.backend.core.util

import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.IterableOps.PimpedIterableOnce

import scala.collection.BuildFrom
import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions
import scala.util.{Failure, Success, Try}

/**
  * Created by Vaclav Zeman on 28. 8. 2017.
  */
object FutureOps {

  object AutoFuture {

    implicit def throwableToFuture[T](x: Throwable): Future[T] = Future.failed(x)

    implicit def anyToFuture[T](x: T): Future[T] = Future.successful(x)

    implicit def unitFutureToNoDataFuture(x: Future[Unit])(implicit ec: ExecutionContext): Future[NoData] = x.map(_ => NoData)

    implicit def tryToFuture[T](x: Try[T]): Future[T] = x match {
      case Success(x) => anyToFuture(x)
      case Failure(x) => throwableToFuture(x)
    }

    implicit def tryFutureToFuture[T](x: Try[Future[T]]): Future[T] = x match {
      case Success(x) => x
      case Failure(x) => throwableToFuture(x)
    }

    implicit def futureTryToFuture[T](x: Future[Try[T]])(implicit ec: ExecutionContext): Future[T] = x.transform(_.flatten)

  }

  private class FutureException extends Exception(s"Future exception")

  implicit class PimpedFuture[T](f: Future[T]) {
    def logFailed(logger: Logger = Logger(f.getClass))(implicit ec: ExecutionContext): Future[T] = {
      val traceableTh = new FutureException
      f.failed.foreach { x =>
        traceableTh.initCause(x)
        logger.error(s"${x.getClass.getName}: ${x.getMessage}", traceableTh)
      }
      f
    }

    def logFailedAndRecover(logger: Logger = Logger(f.getClass))(recover: Throwable => T)(implicit ec: ExecutionContext): Future[T] = {
      f.recover { th =>
        logger.error(th.getMessage, th)
        recover(th)
      }
    }

    def tap(g: T => Unit)(implicit ec: ExecutionContext): Future[T] = {
      f.map { x =>
        g(x)
        x
      }
    }

    def tapTry(g: Try[T] => Unit)(implicit ec: ExecutionContext): Future[T] = {
      f.transform { x =>
        g(x)
        x
      }
    }

    def howLong(msg: String, logThreshold: FiniteDuration = Duration.Zero)(implicit ec: ExecutionContext): Future[T] = {
      HowLong.measureAsyncProcess(msg, logThreshold)(f)
    }

    def collectSame[U >: T](pf: PartialFunction[T, U])(implicit ec: ExecutionContext): Future[U] = f.map(x => pf.applyOrElse(x, (x: T) => x))

    def flatCollectSame[U >: T](pf: PartialFunction[T, Future[U]])(implicit ec: ExecutionContext): Future[U] = f.flatMap(x => pf.applyOrElse(x, (_: T) => f))

    def flatCollect[U](pf: PartialFunction[T, Future[U]])(implicit ec: ExecutionContext): Future[U] = f.collect(pf).flatten
  }

  private final def foldNext[T, R](i: Iterator[T], prevValue: R, op: (R, T) => Future[R])(implicit executor: ExecutionContext): Future[R] =
    if (!i.hasNext) Future.successful(prevValue)
    else op(prevValue, i.next()).flatMap { value => foldNext(i, value, op) }

  def waitForAll(f1: Future[_], fx: Future[_]*)(implicit ec: ExecutionContext): Future[_] = {
    foldLeftSequentially((f1 +: fx.iterator).iterator.map(_.transform(Success(_))), Option.empty[Throwable])((th, x) => x.map(x => th.orElse(x.failed.toOption))).flatMap(_.map(Future.failed[NoData]).getOrElse(Future.successful(NoData)))
  }

  def foldLeftSequentially[A, B, M[X] <: IterableOnce[X]](in: M[A], start: B)(fn: (B, A) => Future[B])(implicit executor: ExecutionContext): Future[B] = {
    foldNext(in.iterator, start, fn)
  }

  def traverseSequentially[A, B, M[X] <: IterableOnce[X]](in: M[A])(fn: A => Future[B])(implicit cbf: BuildFrom[M[A], B, M[B]], executor: ExecutionContext): Future[M[B]] = {
    foldLeftSequentially(in, cbf.newBuilder(in))((r, a) => fn(a).map(r += _)).map(_.result())
  }

  def reduceSequentially[A, B, M[X] <: IterableOnce[X]](in: M[A])(fn: A => Future[B])(f: (B, B) => B)(implicit executor: ExecutionContext): Future[Option[B]] = {
    foldLeftSequentially(in, Option.empty[B])((r, a) => fn(a).map(x => r.map(f(_, x)).orElse(Some(x))))
  }

  def foreachSequentially[A, M[X] <: IterableOnce[X]](in: M[A])(fn: A => Future[_])(implicit executor: ExecutionContext): Future[NoData] = {
    foldLeftSequentially(in, NoData: Any)((_, a) => fn(a)).map(_ => NoData)
  }

  def reduce[A, B, M[X] <: IterableOnce[X]](in: M[A])(fn: A => Future[B])(f: (B, B) => B)(implicit executor: ExecutionContext): Option[Future[B]] = {
    in.iterator.foldLeft(Option.empty[Future[B]]) {
      (fr, a) => fr.map(_.zipWith(fn(a))(f)).orElse(Some(fn(a)))
    }
  }

  def foreach[A, M[X] <: IterableOnce[X]](in: M[A])(fn: A => Future[_])(implicit executor: ExecutionContext): Future[NoData] = {
    reduce(in)(fn(_))((_, _) => NoData).getOrElse(Future.successful(NoData)).map(_ => NoData)
  }

  class FutureOption[+A] private(val future: Future[Option[A]]) {
    self =>

    def getOrElse[B >: A](f: => B)(implicit ec: ExecutionContext): Future[B] = future.map(_.getOrElse(f))

    def getOrFailure(failure: Throwable)(implicit ec: ExecutionContext): Future[A] = future.flatMap {
      case Some(x) => Future.successful(x)
      case None => Future.failed(failure)
    }

    def flatMap[B](f: A => FutureOption[B])(implicit ec: ExecutionContext): FutureOption[B] = {
      val newFuture = future.flatMap {
        case Some(a) => f(a).future
        case None => Future.successful(None)
      }
      FutureOption(newFuture)
    }

    def map[B](f: A => B)(implicit ec: ExecutionContext): FutureOption[B] = {
      FutureOption(future.map(option => option map f))
    }

    def foreach[U](f: A => U)(implicit ec: ExecutionContext): Unit = future.foreach(_.foreach(f))

    def tapEach[U](f: A => U)(implicit ec: ExecutionContext): FutureOption[A] = {
      foreach(f)
      this
    }

    def filter(f: A => Boolean)(implicit ec: ExecutionContext): FutureOption[A] = FutureOption(future.map(_.filter(f)))

    def withFilter(p: A => Boolean)(implicit ec: ExecutionContext): WithFilter = new WithFilter(p)

    class WithFilter(p: A => Boolean)(implicit ec: ExecutionContext) {
      def map[B](f: A => B): FutureOption[B] = self filter p map f

      def flatMap[B](f: A => FutureOption[B]): FutureOption[B] = self filter p flatMap f

      def foreach[U](f: A => U): Unit = self filter p foreach f

      def withFilter(q: A => Boolean): WithFilter = new WithFilter(x => p(x) && q(x))
    }

  }

  object FutureOption {
    def apply[A](future: Future[Option[A]]): FutureOption[A] = new FutureOption(future)

    def some[A](future: Future[A])(implicit ec: ExecutionContext): FutureOption[A] = new FutureOption(future.map(Some(_)))

    def apply[A](future: Option[Future[Option[A]]]): FutureOption[A] = future match {
      case Some(future) => apply(future)
      case None => apply(Future.successful(None))
    }

    def opt[A](x: Option[A]): FutureOption[A] = apply(Future.successful(x))

    def some[A](future: Option[Future[A]])(implicit ec: ExecutionContext): FutureOption[A] = future.map(some(_)).getOrElse(apply(Future.successful(None)))
  }

  implicit class PimpedFutureOptions[T](val futureOption: FutureOption[FutureOption[T]]) extends AnyVal {
    def flatten(implicit ec: ExecutionContext): FutureOption[T] = futureOption.flatMap(x => x)
  }

  implicit def futureOptionToFuture[T](futureOption: FutureOption[T]): Future[Option[T]] = futureOption.future

  implicit def futureOptionNoDataToNoData(futureOption: FutureOption[NoData])(implicit ec: ExecutionContext): Future[NoData] = futureOption.future.flatMap {
    case Some(x) => Future.successful(x)
    case None => Future.failed(ValidationException("ItemNotFound", "Input item was not found."))
  }

  sealed trait NoData

  /**
    * It is for Future[Unit], but Unit is not serializable!
    */
  case object NoData extends NoData

}
