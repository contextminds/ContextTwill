package org.rknown.backend.core.http.client

import org.apache.pekko.http.scaladsl.model.{HttpRequest, HttpResponse}

import scala.concurrent.Future

trait Requestor {
  def request(request: HttpRequest): Future[HttpResponse]
}
