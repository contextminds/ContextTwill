package org.rknown.backend.user.operations.persistence

import scala.concurrent.Future

trait UserPersistenceProviderAccess {
  def use[T](f: UserPersistenceProvider => Future[T]): Future[T]

  def update: Future[Boolean]
}
