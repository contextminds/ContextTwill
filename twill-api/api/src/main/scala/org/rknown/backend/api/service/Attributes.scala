package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.model.AttributeKey
import org.rknown.backend.core.models.Workspace.WorkspaceWithRole
import org.rknown.backend.core.models.{AccessToken, Graph, GraphRole, Locale, User, UserSession, Workspace}

object Attributes {
  implicit val localeKey: AttributeKey[Locale] = AttributeKey[Locale]("locale")
  implicit val userKey: AttributeKey[User] = AttributeKey[User]("user")
  implicit val graphKey: AttributeKey[Graph] = AttributeKey[Graph]("graph")
  implicit val graphRoleKey: AttributeKey[GraphRole] = AttributeKey[GraphRole]("graphRole")
  implicit val workspaceKey: AttributeKey[Workspace] = AttributeKey[Workspace]("workspace")
  implicit val workspaceWithRoleKey: AttributeKey[WorkspaceWithRole] = AttributeKey[WorkspaceWithRole]("workspaceWithRole")
  implicit val userSessionKey: AttributeKey[UserSession] = AttributeKey[UserSession]("userSession")
  implicit val accessTokenKey: AttributeKey[AccessToken] = AttributeKey[AccessToken]("accessToken")
}
