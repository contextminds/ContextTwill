package org.rknown.backend.core.proto

import org.apache.pekko.grpc.scaladsl.SingleResponseRequestBuilder

import scala.concurrent.duration.Duration

object GrpcMetadata {

  implicit class PimpedSingleResponseRequestBuilder[Req, Res](val srrb: SingleResponseRequestBuilder[Req, Res]) extends AnyVal {
    def withRequestTimeout(dur: Duration): SingleResponseRequestBuilder[Req, Res] = srrb.addHeader("request-timeout", dur.toSeconds.toString)
  }

}
