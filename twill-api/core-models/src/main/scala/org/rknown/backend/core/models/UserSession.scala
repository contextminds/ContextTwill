package org.rknown.backend.core.models

import org.rknown.backend.core.models.sla.Entity

import java.net.InetAddress

sealed trait UserSession {
  def user: User

  def toEntity: Entity
}

object UserSession {
  case class Logged(user: User, accessToken: AccessToken) extends UserSession {
    def toEntity: Entity = Entity.User(user.id.forcedExtract[Id.Name])
  }

  case class Anon(user: User, ip: InetAddress) extends UserSession {
    def toEntity: Entity = Entity.Ip(ip)
  }

  def apply(ip: InetAddress): UserSession = Anon(User.ip(ip), ip)
}