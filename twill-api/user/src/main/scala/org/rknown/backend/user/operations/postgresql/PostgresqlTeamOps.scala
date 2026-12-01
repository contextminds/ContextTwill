package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}
import org.rknown.backend.user.operations.TeamOps

import scala.concurrent.{ExecutionContext, Future}

final class PostgresqlTeamOps(team: Team, database: PgDatabase)(implicit ec: ExecutionContext) extends TeamOps {

  import PgProfile.api._
  import PostgresqlSupport._

  private lazy val persistedTeamId = requiredId(team.id, "team")

  override def changeName(name: String): Future[NoData] =
    database.run(MetadataTables.teams.filter(_.id === persistedTeamId).map(_.name).update(name).map(_ => NoData))

  override def delete(): Future[NoData] = {
    if (team.isPrimary) validation("PrimaryTeamDelete", "The primary team cannot be deleted directly.")
    else database.run(MetadataTables.teams.filter(_.id === persistedTeamId).delete.map(_ => NoData).transactionally)
  }

  override def getMembers: Future[IndexedSeq[Team.Member]] = {
    val action = for {
      concrete <- (for {
        member <- MetadataTables.teamMembers if member.teamId === persistedTeamId
        user <- MetadataTables.users if user.id === member.userId
      } yield (user, member.isEditor)).result
      wildcard <- MetadataTables.teamDomainMembers.filter(_.teamId === persistedTeamId).map(_.domain).result
    } yield {
      val users = concrete.map { case (row, isEditor) => Team.Member.Simple(toUser(row), isEditor) }
      val domains = wildcard.map(value => Team.Member.Simple(User(s"*@$value"), isEditor = false))
      (users ++ domains).toIndexedSeq
    }
    database.run(action)
  }

  override def addMembers(users: Seq[Team.Member],
                          invitationCodes: Map[Email, String]): Future[Seq[Team.Member.Resolved]] = {
    users.collectFirst { case member if member.user.email.isWildcard && member.isEditor => member } match {
      case Some(_) => validation("WildcardEditor", "A wildcard team member cannot have editor permission.")
      case None =>
        database.run(PostgresqlTeamMemberBatch.add(team, persistedTeamId, users, invitationCodes).transactionally)
    }
  }

  override def removeMembers(users: Seq[User]): Future[NoData] = {
    val domains = users.iterator.flatMap(user => wildcardDomain(user.email)).toSet
    val emails = users.iterator.map(_.email).filter(email => wildcardDomain(email).isEmpty).map(_.email).toSet
    val action = for {
      _ <- if (emails.nonEmpty) deleteConcreteMembers(emails) else DBIO.successful(0)
      _ <- if (domains.nonEmpty) deleteDomainMembers(domains) else DBIO.successful(0)
    } yield NoData
    database.run(action.transactionally)
  }

  override def getMembersCount(users: Set[Email]): Future[Int] = {
    val concreteEmails = users.iterator.filterNot(_.isWildcard).map(_.email).toSeq
    val domains = users.iterator.flatMap(wildcardDomain).toSeq
    val workspaceId = requiredId(team.workspace, "workspace")
    val action = sql"""with requested as (select $concreteEmails::text[] as emails, $domains::text[] as domains),
        teams_to_count as (
          select $persistedTeamId::bigint as team_id
          union all
          select id from core.team
          where workspace_id = $workspaceId and is_primary and not ${team.isPrimary}::boolean
        ),
        counts as (
          select
            (select count(*) from core.team_member m
             join core."user" u on u.id = m.user_id
             where m.team_id = t.team_id and not (u.email = any (r.emails))) +
            (select count(*) from core.team_domain_member d
             where d.team_id = t.team_id and not (d.domain = any (r.domains))) as member_count
          from teams_to_count t cross join requested r
        )
        select coalesce(max(member_count), 0)::integer from counts""".as[Int].head
    database.run(action)
  }

  private def deleteConcreteMembers(emails: Set[String]): DBIO[Int] = {
    val values = emails.toSeq
    if (team.isPrimary) {
      val workspaceId = requiredId(team.workspace, "workspace")
      sqlu"""delete from core.team_member m using core.team t, core."user" u
        where t.workspace_id = $workspaceId and t.id = m.team_id
          and u.id = m.user_id and u.email = any ($values)"""
    } else
      sqlu"""delete from core.team_member m using core."user" u
        where m.team_id = $persistedTeamId and u.id = m.user_id and u.email = any ($values)"""
  }

  private def deleteDomainMembers(domains: Set[String]): DBIO[Int] = {
    val values = domains.toSeq
    if (team.isPrimary) {
      val workspaceId = requiredId(team.workspace, "workspace")
      sqlu"""delete from core.team_domain_member m using core.team t
        where t.workspace_id = $workspaceId and t.id = m.team_id and m.domain = any ($values)"""
    } else
      sqlu"""delete from core.team_domain_member m
        where m.team_id = $persistedTeamId and m.domain = any ($values)"""
  }

}

object PostgresqlTeamOps {

  final class Factory extends TeamOps.Factory {
    override def getMaxId: Future[Long] = PostgresqlSupport.unsupported("Application-generated team IDs")
  }
}
