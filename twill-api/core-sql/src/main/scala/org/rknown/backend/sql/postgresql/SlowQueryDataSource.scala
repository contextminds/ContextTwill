package org.rknown.backend.sql.postgresql

import com.typesafe.scalalogging.Logger
import net.ttddyy.dsproxy.listener.QueryExecutionListener
import net.ttddyy.dsproxy.proxy.{JdbcProxyFactory, NanoTimeStopwatchFactory, ProxyConfig}
import net.ttddyy.dsproxy.{ConnectionInfo, ExecutionInfo, QueryInfo}
import org.postgresql.ds.PGSimpleDataSource
import org.rknown.backend.core.Conf
import org.rknown.backend.core.util.PrettyPrinters.PimpedDuration

import java.sql.Connection
import scala.concurrent.duration.{FiniteDuration, NANOSECONDS}
import scala.jdk.CollectionConverters._

class SlowQueryDataSource extends PGSimpleDataSource {

  private val proxyConfig: Option[ProxyConfig] = {
    val path = "postgres-db.slow-query-threshold"
    Conf[FiniteDuration](path).toOption.map(_.toNanos).map { thresholdNanos =>
      require(thresholdNanos >= 0, s"$path must be non-negative")
      val logger = Logger[SlowQueryDataSource]
      val listener = new QueryExecutionListener {
        override def beforeQuery(info: ExecutionInfo, queries: java.util.List[QueryInfo]): Unit = ()

        override def afterQuery(info: ExecutionInfo, queries: java.util.List[QueryInfo]): Unit = {
          val elapsedNanos = info.getElapsedTime
          if (elapsedNanos > thresholdNanos) {
            val sql = queries.asScala.iterator.map(_.getQuery).mkString("; ")
            logger.warn(s"Slow JDBC query (${FiniteDuration(elapsedNanos, NANOSECONDS).pretty}, threshold " +
              s"${FiniteDuration(thresholdNanos, NANOSECONDS).pretty}): $sql")
          }
        }
      }
      ProxyConfig.Builder.create()
        .dataSourceName("postgres-db")
        .queryListener(listener)
        .stopwatchFactory(new NanoTimeStopwatchFactory)
        .build()
    }
  }

  override def getConnection: Connection = wrap(super.getConnection(getUser, getPassword))

  override def getConnection(user: String, password: String): Connection =
    wrap(super.getConnection(user, password))

  private def wrap(connection: Connection): Connection = proxyConfig match {
    case None => connection
    case Some(config) =>
      val info = new ConnectionInfo
      info.setDataSourceName(config.getDataSourceName)
      info.setConnectionId(config.getConnectionIdManager.getId(connection))
      JdbcProxyFactory.DEFAULT.createConnection(connection, info, config)
  }
}
