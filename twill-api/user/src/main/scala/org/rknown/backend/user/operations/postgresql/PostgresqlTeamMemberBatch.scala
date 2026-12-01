package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.sql.postgresql.PgProfile

import java.sql.Connection

private[postgresql] object PostgresqlTeamMemberBatch {

  import PgProfile.api._
  import PostgresqlSupport._

  private final case class ExistingUser(id: Long, user: User, workspaceMember: Boolean)
  private final case class UserSnapshot(primaryTeamId: Long, users: Map[String, ExistingUser])

  def add(team: Team, teamId: Long, members: Seq[Team.Member],
          invitationCodes: Map[Email, String]): DBIO[Seq[Team.Member.Resolved]] =
    if (members.isEmpty) DBIO.successful(Seq.empty)
    else SimpleDBIO { ctx =>
      val concrete = members.filterNot(member => wildcardDomain(member.user.email).isDefined)
      val emails = concrete.iterator.map(_.user.email.email).toSet
      concrete.foreach(member => validateFirstLoginCode(invitationCodes.get(member.user.email)))

      val inserted = if (emails.isEmpty) Set.empty[String]
      else insertUsers(ctx.connection, concrete, invitationCodes)
      val snapshot = readUsers(ctx.connection, team, teamId, emails)
      val missing = emails -- snapshot.users.keySet
      if (missing.nonEmpty) {
        if (missing.exists(email => !invitationCodes.contains(Email(email))))
          throw ValidationException("MissingInvitationCode", "A first-login code is required when a team member user is created.")
        throw new IllegalStateException("An inserted or concurrently created team member user could not be loaded.")
      }

      val domains = members.iterator.flatMap(member => wildcardDomain(member.user.email)).toSet
      if (domains.nonEmpty) insertDomains(ctx.connection, teamId, snapshot.primaryTeamId, domains)

      val lastEditorValue = concrete.foldLeft(Map.empty[Long, Boolean]) { (values, member) =>
        values.updated(snapshot.users(member.user.email.email).id, member.isEditor)
      }
      if (lastEditorValue.nonEmpty) insertMembers(ctx.connection, teamId, snapshot.primaryTeamId, lastEditorValue)

      val seenEmails = scala.collection.mutable.Set.empty[String]
      members.map { member =>
        wildcardDomain(member.user.email) match {
          case Some(_) => Team.Member.Resolved(member.user, isEditor = false,
            exists = false, isMemberOfTheWorkspace = false)
          case None =>
            val email = member.user.email.email
            val firstOccurrence = seenEmails.add(email)
            val resolved = snapshot.users(email)
            val newlyCreated = firstOccurrence && inserted(email)
            Team.Member.Resolved(resolved.user, member.isEditor,
              exists = !newlyCreated,
              isMemberOfTheWorkspace = resolved.workspaceMember || !firstOccurrence,
              newlyCreated = newlyCreated)
        }
      }
    }

  private def insertUsers(connection: Connection, members: Seq[Team.Member],
                          invitationCodes: Map[Email, String]): Set[String] = {
    val statement = connection.prepareStatement("""
      with input as (
        select email, code, position
        from unnest(?::text[], ?::text[]) with ordinality as entry(email, code, position)
      ), unique_input as (
        select distinct on (email) email, code from input order by email, position
      )
      insert into core."user" (email, locale, first_login_code, created_at)
      select input.email, ?, input.code, current_timestamp
      from unique_input input
      where input.code is not null
        and not exists (select 1 from core."user" existing where existing.email = input.email)
      on conflict (email) do nothing
      returning email
      """)
    val emailArray = connection.createArrayOf("text", members.iterator.map(_.user.email.email).toArray[AnyRef])
    val codeArray = connection.createArrayOf("text", members.iterator.map(member =>
      invitationCodes.get(member.user.email).orNull).toArray[AnyRef])
    try {
      statement.setArray(1, emailArray)
      statement.setArray(2, codeArray)
      statement.setString(3, Locale.default[Locale.Localization].code)
      val result = statement.executeQuery()
      try {
        val inserted = Set.newBuilder[String]
        while (result.next()) inserted += result.getString(1)
        inserted.result()
      } finally result.close()
    } finally {
      emailArray.free()
      codeArray.free()
      statement.close()
    }
  }

  private def readUsers(connection: Connection, team: Team, teamId: Long,
                        emails: Set[String]): UserSnapshot = {
    val statement = connection.prepareStatement("""
      select case when ? then ?::bigint else
               (select primary_team.id from core.team primary_team
                where primary_team.workspace_id = ? and primary_team.is_primary limit 1)
             end as primary_team_id,
             u.id, u.email, u.nick, u.locale,
             exists (select 1 from core.workspace w where w.id = ? and w.owner_id = u.id)
               or exists (select 1 from core.workspace_admin a where a.workspace_id = ? and a.user_id = u.id)
               or exists (select 1 from core.team t
                          join core.team_member m on m.team_id = t.id
                          where t.workspace_id = ? and m.user_id = u.id) as workspace_member
      from (select 1) marker
      left join core."user" u on u.email = any (?::text[])
      """)
    val emailArray = connection.createArrayOf("text", emails.toArray[AnyRef])
    val workspaceId = requiredId(team.workspace, "workspace")
    try {
      statement.setBoolean(1, team.isPrimary)
      statement.setLong(2, teamId)
      statement.setLong(3, workspaceId)
      statement.setLong(4, workspaceId)
      statement.setLong(5, workspaceId)
      statement.setLong(6, workspaceId)
      statement.setArray(7, emailArray)
      val result = statement.executeQuery()
      try {
        val found = Map.newBuilder[String, ExistingUser]
        var primaryTeamId = Option.empty[Long]
        while (result.next()) {
          val primary = result.getLong(1)
          if (!result.wasNull()) primaryTeamId = Some(primary)
          val id = result.getLong(2)
          if (!result.wasNull()) {
            val email = Email(result.getString(3))
            val locale = Option(result.getString(5)).map(Locale[Locale.Localization])
            val user = User(userId(id, email), email, Option(result.getString(4)).getOrElse(""), locale)
            found += email.email -> ExistingUser(id, user, result.getBoolean(6))
          }
        }
        UserSnapshot(primaryTeamId.getOrElse(throw new IllegalStateException(
          "The workspace has no primary team.")), found.result())
      } finally result.close()
    } finally {
      emailArray.free()
      statement.close()
    }
  }

  private def insertDomains(connection: Connection, teamId: Long, primaryTeamId: Long,
                            domains: Set[String]): Unit = {
    val statement = connection.prepareStatement("""
      with requested as (select distinct domain from unnest(?::text[]) as entry(domain)),
      assignments as (
        select ?::bigint as team_id, domain from requested
        union all
        select ?::bigint as team_id, domain from requested where ?::bigint <> ?::bigint
      )
      insert into core.team_domain_member (team_id, domain)
      select team_id, domain from assignments where true
      on conflict (team_id, domain) do nothing
      """)
    val domainArray = connection.createArrayOf("text", domains.toArray[AnyRef])
    try {
      statement.setArray(1, domainArray)
      statement.setLong(2, teamId)
      statement.setLong(3, primaryTeamId)
      statement.setLong(4, teamId)
      statement.setLong(5, primaryTeamId)
      statement.executeUpdate()
    } finally {
      domainArray.free()
      statement.close()
    }
  }

  private def insertMembers(connection: Connection, teamId: Long, primaryTeamId: Long,
                            members: Map[Long, Boolean]): Unit = {
    val statement = connection.prepareStatement("""
      with requested as (
        select user_id, is_editor from unnest(?::bigint[], ?::boolean[]) as entry(user_id, is_editor)
      ), assignments as (
        select ?::bigint as team_id, user_id, is_editor from requested
        union all
        select ?::bigint as team_id, user_id, false as is_editor from requested where ?::bigint <> ?::bigint
      )
      insert into core.team_member as current_member (team_id, user_id, is_editor)
      select team_id, user_id, is_editor from assignments where true
      on conflict (team_id, user_id) do update set is_editor = excluded.is_editor
        where current_member.team_id = ?
      """)
    val assignments = members.toIndexedSeq
    val userIds = connection.createArrayOf("bigint", assignments.iterator.map(entry =>
      java.lang.Long.valueOf(entry._1)).toArray[AnyRef])
    val editorValues = connection.createArrayOf("boolean", assignments.iterator.map(entry =>
      java.lang.Boolean.valueOf(entry._2)).toArray[AnyRef])
    try {
      statement.setArray(1, userIds)
      statement.setArray(2, editorValues)
      statement.setLong(3, teamId)
      statement.setLong(4, primaryTeamId)
      statement.setLong(5, teamId)
      statement.setLong(6, primaryTeamId)
      statement.setLong(7, teamId)
      statement.executeUpdate()
    } finally {
      userIds.free()
      editorValues.free()
      statement.close()
    }
  }
}
