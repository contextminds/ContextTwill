package org.rknown.backend.core.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.core.util.HowLong

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.util.Try
import scala.language.implicitConversions

object SourceOps {

  implicit def trySourceToSource[T, M](x: Try[Source[T, M]])(implicit mapMat: NotUsed => M): Source[T, M] = x.fold(th => Source.failed[T](th).mapMaterializedValue(mapMat), x => x)

  implicit class PimpedAnySource[T, M](val x: Source[T, M]) extends AnyVal {
    def howLong(msg: String, logThreshold: FiniteDuration = Duration.Zero)(implicit ec: ExecutionContext): Source[T, M] = x.wireTap(Sink.ignore.mapMaterializedValue { res =>
      HowLong.measureAsyncProcess(msg, logThreshold)(res)
    })
  }

}
