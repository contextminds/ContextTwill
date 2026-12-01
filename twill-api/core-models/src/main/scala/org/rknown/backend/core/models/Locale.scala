package org.rknown.backend.core.models

import org.rknown.backend.core.Conf

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 29. 5. 2019.
  */
sealed trait Locale {
  val code: String

  override def toString: String = code
}

object Locale {

  private case class InnerLocale(code: String) extends Locale

  private lazy val locales = {
    val x = Conf[Iterable[String]]("cm.supported-locales").value
    x.iterator.map[Locale](x => InnerLocale(x)).toList
  }

  def EN: Locale = InnerLocale("en")

  def CS: Locale = InnerLocale("cs")

  trait Type {
    val supportedLocales: Set[Locale]
    val defaultLocale: Locale
  }

  sealed trait Localization extends Type

  implicit object Localization extends Localization {
    lazy val supportedLocales: Set[Locale] = locales.toSet[Locale]
    lazy val defaultLocale: Locale = locales.iterator.next()
  }

  def apply[T <: Type](x: String)(implicit localeType: T): Locale = {
    val locale = InnerLocale(x)
    if (localeType.supportedLocales(locale)) locale else localeType.defaultLocale
  }

  def opt[T <: Type](x: String)(implicit localeType: T): Option[Locale] = {
    Some(InnerLocale(x)).filter(localeType.supportedLocales)
  }

  def default[T <: Type](implicit localeType: T): Locale = localeType.defaultLocale

  def unapply(x: Locale): Option[String] = Some(x.code)

  implicit def preferedLocale(locale: Locale): Ordering[Locale] = {
    val en = EN
    Ordering.by[Locale, Int] {
      case `locale` => 0
      case `en` => 1
      case _ => 2
    }
  }

}