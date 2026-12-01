package org.rknown.backend.sql.postgresql

import com.github.tminglei.slickpg.{ExPostgresProfile, PgArraySupport, PgDate2Support, PgDateSupport, PgEnumSupport}
import org.rknown.backend.core.Conf
import org.rknown.backend.sql.SlowQueryCompilation
import slick.compiler.{InsertCompiler, Phase, QueryCompiler}

import scala.concurrent.duration.FiniteDuration

trait PgProfile extends ExPostgresProfile with PgDateSupport with PgDate2Support with PgArraySupport with PgEnumSupport {

  private lazy val slowCompileThreshold: Option[FiniteDuration] = {
    val path = "postgres-db.slow-compile-threshold"
    val threshold = Conf[FiniteDuration](path).toOption
    threshold.foreach(value => require(value.toNanos >= 0, s"$path must be non-negative"))
    threshold
  }

  private def traceCompilation(queryCompiler: QueryCompiler): QueryCompiler = slowCompileThreshold match {
    case None => queryCompiler
    case Some(threshold) => new SlowQueryCompilation(queryCompiler, threshold)
  }

  override lazy val queryCompiler: QueryCompiler = traceCompilation(compiler + new JdbcCodeGen(_.buildSelect()))
  override lazy val updateCompiler: QueryCompiler = traceCompilation(compiler + new JdbcCodeGen(_.buildUpdate()))
  override lazy val deleteCompiler: QueryCompiler = traceCompilation(compiler + new JdbcCodeGen(_.buildDelete()))

  private def tracedInsertCompiler(insertPhase: Phase, codeGen: Phase): QueryCompiler = traceCompilation(QueryCompiler(
    Phase.assignUniqueSymbols,
    Phase.inferTypes,
    insertPhase,
    codeGen
  ))

  override lazy val insertCompiler: QueryCompiler = tracedInsertCompiler(
    new InsertCompiler(InsertCompiler.NonAutoInc), new JdbcInsertCodeGen(createInsertBuilder))

  override lazy val forceInsertCompiler: QueryCompiler = tracedInsertCompiler(
    new InsertCompiler(InsertCompiler.AllColumns), new JdbcInsertCodeGen(createInsertBuilder))

  override lazy val upsertCompiler: QueryCompiler = tracedInsertCompiler(
    new InsertCompiler(InsertCompiler.AllColumns), new JdbcInsertCodeGen(createUpsertBuilder))

  override lazy val checkInsertCompiler: QueryCompiler = tracedInsertCompiler(
    new InsertCompiler(InsertCompiler.PrimaryKeys), new JdbcInsertCodeGen(createCheckInsertBuilder))

  override lazy val updateInsertCompiler: QueryCompiler = tracedInsertCompiler(
    new InsertCompiler(InsertCompiler.AllColumns), new JdbcInsertCodeGen(createUpdateInsertBuilder))

  def pgjson = "jsonb" // jsonb support is in postgres 9.4.0 onward; for 9.3.x use "json"

  // Add back `capabilities.insertOrUpdate` to enable native `upsert` support; for postgres 9.5+
  override protected def computeCapabilities: Set[slick.basic.Capability] =
    super.computeCapabilities + slick.jdbc.JdbcCapabilities.insertOrUpdate

  object PgAPI extends ExtPostgresAPI with Date2DateTimeImplicitsDuration with ArrayImplicits with SimpleArrayPlainImplicits

  override val api: PgAPI.type = PgAPI

}

object PgProfile extends PgProfile
