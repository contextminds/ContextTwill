package org.rknown.backend.core.models.sla

sealed trait SubscriptionSource {
  def name: String
}

object SubscriptionSource {
  case object Stripe extends SubscriptionSource {
    val name: String = "stripe"
  }

  def apply(name: String): Option[SubscriptionSource] = name match {
    case Stripe.name => Some(Stripe)
    case _ => None
  }
}