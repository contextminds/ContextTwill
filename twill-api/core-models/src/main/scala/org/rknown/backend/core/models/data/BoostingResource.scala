package org.rknown.backend.core.models.data

import org.rknown.backend.core.util.Boosted

case class BoostingResource[T](resource: Boosted[T], exclude: Boolean) {
  def map[A](f: T => A): BoostingResource[A] = BoostingResource(resource.map(f), exclude)
}
