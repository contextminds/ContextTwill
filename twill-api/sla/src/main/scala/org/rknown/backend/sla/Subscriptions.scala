package org.rknown.backend.sla

import org.rknown.backend.core.Conf
import org.rknown.backend.core.http.formats.CommonJsonFormats._
import org.rknown.backend.core.http.formats.JsonSelector.PimpedJsValue
import org.rknown.backend.core.http.formats.{JsonSelector, NoWriter}
import org.rknown.backend.core.models.sla.Subscription.Id
import org.rknown.backend.core.models.sla.{Entity, Restriction, Subscription, SubscriptionSource}
import org.rknown.backend.sla.event.EventMapper
import spray.json._

import java.io.File
import java.nio.file.Files
import scala.concurrent.duration.FiniteDuration

object Subscriptions {

  private def valueSelector(restrictionName: String, restrictionType: String, shared: Boolean): JsonSelector => Iterator[Subscription] = restrictionType match {
    case "credit" => selector =>
      for {
        limit <- selector("limit").to[Int].iterator
        subscriptionName <- selector("subscriptions").toTypedIterable[String]
      } yield {
        Subscription(subscriptionName, Map(Restriction.Id(restrictionName) -> Restriction.Credit(limit)(shared)), 0, lifetime = false)
      }
    case "fixedLimit" => selector =>
      for {
        limit <- selector("limit").to[Int].iterator
        subscriptionName <- selector("subscriptions").toTypedIterable[String]
      } yield {
        Subscription(subscriptionName, Map(Restriction.Id(restrictionName) -> Restriction.FixedLimit(limit)(shared)), 0, lifetime = false)
      }
    case "time" => selector =>
      for {
        duration <- selector("duration").to[FiniteDuration].iterator
        per <- selector("per").to[FiniteDuration].iterator
        subscriptionName <- selector("subscriptions").toTypedIterable[String]
      } yield {
        Subscription(subscriptionName, Map(Restriction.Id(restrictionName) -> Restriction.Time(duration, per)(shared)), 0, lifetime = false)
      }
    case "timeCredit" => selector =>
      for {
        limit <- selector("limit").to[Int].iterator
        per <- selector("per").to[FiniteDuration].iterator
        subscriptionName <- selector("subscriptions").toTypedIterable[String]
      } yield {
        Subscription(subscriptionName, Map(Restriction.Id(restrictionName) -> Restriction.TimeCredit(limit, per)(shared)), 0, lifetime = false)
      }
    case _ => _ => Iterator.empty
  }

  private implicit val subscriptionRemoteIdFormat: RootJsonFormat[Subscription.Id.RemoteName] = new RootJsonFormat[Subscription.Id.RemoteName] with NoWriter[Subscription.Id.RemoteName] {
    def read(json: JsValue): Id.RemoteName = {
      val selector = json.toSelector
      (selector("source").to[String].flatMap(SubscriptionSource(_)), selector("name").to[String]) match {
        case (Some(source), Some(name)) => Id.RemoteName(source, name)
        case _ => deserializationError("Remote subscription ID is not parsable.")
      }
    }
  }

  private lazy val (defaultSubscriptions, subscriptions, events): (Map[String, Subscription], Map[Subscription.Id, Subscription], Map[String, EventMapper]) = {
    //JsonParser(Files.readAllBytes(Paths.get(getClass.getResource("/subscriptions.json").toURI))).convertTo[Js]
    val selector = JsonParser(Files.readAllBytes(Conf[File]("cm.sla.subscriptions-path").value.toPath)).toSelector
    val subscriptions = selector("restrictions").toIterable.iterator.flatMap { selector =>
      for {
        restrictionName <- selector("name").to[String]
        restrictionType <- selector("type").to[String]
      } yield {
        val shared = selector("shared").to[Boolean].getOrElse(false)
        val getSubscriptions = valueSelector(restrictionName, restrictionType, shared)
        selector("values").toIterable.iterator.flatMap(getSubscriptions)
      }
    }.flatten.foldLeft(selector("subscriptions").toIterable.iterator.flatMap(_.jsValue).collect {
      case JsString(value) => (Subscription.Id(value), 0, false)
      case JsObject(fields) =>
        val idName = Subscription.Id(fields("name").convertTo[String])
        val lifetime = fields.get("lifetime").exists(_.convertTo[Boolean])
        val idRemotes = fields("remote").convertTo[Set[Subscription.Id.RemoteName]]
        val idComposed = (Iterator(idName) ++ idRemotes.iterator).reduceLeft(_ + _)
        val maxSubUsers = fields.get("maxSubUsers").map(_.convertTo[Int]).getOrElse(0)
        (idComposed, maxSubUsers, lifetime)
    }.map(x => x._1.primary -> Subscription(x._1, Map.empty, x._2, x._3)).toMap)((res, subscription) =>
      res + (subscription.id -> res.get(subscription.id).map(_ + subscription).getOrElse(subscription))
    ).valuesIterator.flatMap(x => x.id.ids.iterator.map(_ -> x)).toMap
    val entities = selector("defaultSubscriptions")
    val defaultSubscriptions = Iterator("user", "workspace", "ip", "graph").flatMap(x => entities(x).to[String].flatMap(subscriptions.get(_)).map(x -> _)).toMap
    val events = selector("events").jsValue.collect {
      case x: JsObject => x.fields.view.mapValues(x => EventMapper(x.toSelector.toTypedIterable[String])).toMap
    }.getOrElse(Map.empty)
    (defaultSubscriptions, subscriptions, events)
  }

  private val empty: Subscription = Subscription("empty", Map.empty, 0, lifetime = false)

  def event(id: String): Option[EventMapper] = events.get(id)

  def get(id: Subscription.Id): Option[Subscription] = subscriptions.get(id.primary)

  def defaultSubscription(entity: Entity): Subscription = entity match {
    case _: Entity.User => defaultSubscriptions.getOrElse("user", empty)
    case _: Entity.Workspace => defaultSubscriptions.getOrElse("workspace", empty)
    case _: Entity.Ip => defaultSubscriptions.getOrElse("ip", empty)
    case _: Entity.Graph => defaultSubscriptions.getOrElse("graph", empty)
  }

}
