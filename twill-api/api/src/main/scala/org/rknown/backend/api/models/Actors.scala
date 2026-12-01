package org.rknown.backend.api.models

import org.apache.pekko.actor.typed.ActorRef
import org.rknown.backend.api.actor.{Confirm, UserSessions}
import org.rknown.backend.core.http.Server
import org.rknown.backend.core.models.{AccessToken, User}

class Actors(implicit val userSessions: UserSessions.Hub,
             val confirmAccessToken: Confirm.Hub[Option[AccessToken]],
             val confirmUser: Confirm.Hub[User],
             val root: ActorRef[Server.Command])