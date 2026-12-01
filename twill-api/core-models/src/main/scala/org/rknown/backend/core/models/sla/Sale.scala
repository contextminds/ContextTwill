package org.rknown.backend.core.models.sla

import java.time.Instant

case class Sale(id: String, source: SubscriptionSource, subscription: Subscription.Id, started: Instant, recurrence: Recurrence, trialEnd: Option[Instant])
