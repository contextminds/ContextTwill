package org.rknown.backend.sql.postgresql

import org.rknown.backend.sql.SQLDatabase
import slick.dbio.{DBIOAction, NoStream, Streaming}
import slick.jdbc.{ResultSetConcurrency, ResultSetType}

import scala.concurrent.ExecutionContext
import scala.io.Source
import scala.util.Using

object PgSettings extends SQLDatabase.Settings[PgProfile] {
  def profileName: String = "postgres-db"

  def profile: PgProfile = PgProfile

  def initializeSchema: DBIOAction[Unit, NoStream, _] = {
    import PgProfile.api._
    val schema = Using.resource(Source.fromResource("schema.sql"))(_.mkString)
    // Execute the complete script so PostgreSQL handles DO blocks and quoted semicolons.
    sqlu"#$schema".transactionally.map(_ => ())(ExecutionContext.parasitic)
  }

  def preparedStreamedQuery[R](a: DBIOAction[_, Streaming[R], _], fetchSize: Int, db: SQLDatabase[PgProfile]): DBIOAction[_, Streaming[R], _] = {
    import db.profile.api.jdbcActionExtensionMethods
    a.withStatementParameters(
      rsType = ResultSetType.ForwardOnly,
      rsConcurrency = ResultSetConcurrency.ReadOnly,
      fetchSize = fetchSize
    ).transactionally
  }
}
