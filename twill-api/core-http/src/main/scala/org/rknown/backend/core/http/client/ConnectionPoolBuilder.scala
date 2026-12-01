package org.rknown.backend.core.http.client

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model.Uri.Path
import org.apache.pekko.http.scaladsl.model.{HttpRequest, HttpResponse, Uri}
import org.apache.pekko.http.scaladsl.settings.ConnectionPoolSettings
import org.apache.pekko.stream.scaladsl.Flow

import scala.util.Try

class ConnectionPoolBuilder private(val host: String, val port: Int, val https: Boolean, val path: Path, val settings: ConnectionPoolSettings) {
  def withHost(host: String): ConnectionPoolBuilder = new ConnectionPoolBuilder(host, port, https, path, settings)

  def withPort(port: Int): ConnectionPoolBuilder = new ConnectionPoolBuilder(host, port, https, path, settings)

  def withSettings(settings: ConnectionPoolSettings): ConnectionPoolBuilder = new ConnectionPoolBuilder(host, port, https, path, settings)

  def withSettings(f: ConnectionPoolSettings => ConnectionPoolSettings): ConnectionPoolBuilder = withSettings(f(settings))

  def withHttps: ConnectionPoolBuilder = new ConnectionPoolBuilder(host, port, true, path, settings)

  def withPath(path: Path): ConnectionPoolBuilder = new ConnectionPoolBuilder(host, port, https, path, settings)

  def withComputedMaxOpenRequests: ConnectionPoolBuilder = withSettings(x => x.withMaxOpenRequests(math.pow(2, x.maxConnections).toInt))

  def build[T](implicit system: ActorSystem[_]): Flow[(HttpRequest, T), (Try[HttpResponse], T), Http.HostConnectionPool] = {
    val flow = if (https) {
      Http().newHostConnectionPoolHttps[T](host = host, port = port, settings = settings)
    } else {
      Http().newHostConnectionPool[T](host = host, port = port, settings = settings)
    }
    if (path.isEmpty) {
      flow
    } else {
      Flow.fromFunction[(HttpRequest, T), (HttpRequest, T)] { x =>
        if (x._1.uri.isAbsolute) {
          x
        } else {
          x._1.withUri(x._1.uri.withPath(path ++ x._1.uri.path)) -> x._2
        }
      }.viaMat(flow)((_, x) => x)
    }
  }
}


object ConnectionPoolBuilder {

  def apply(uri: Uri, settings: ConnectionPoolSettings): ConnectionPoolBuilder = new ConnectionPoolBuilder(uri.authority.host.toString(), uri.effectivePort, uri.scheme == "https", uri.path, settings)

  def apply(uri: Uri)(implicit system: ActorSystem[_]): ConnectionPoolBuilder = apply(uri, ConnectionPoolSettings(system))

}
