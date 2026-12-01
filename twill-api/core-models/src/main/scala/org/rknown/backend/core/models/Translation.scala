package org.rknown.backend.core.models

trait Translation {
  def default: String

  def translateOpt(locale: Locale): Option[String]

  def translate(locale: Locale): String = translateOpt(locale).getOrElse(default)
}

object Translation {

  private class CommonTranslation(val default: String, translations: Map[Locale, String]) extends Translation {
    def translateOpt(locale: Locale): Option[String] = translations.get(locale)
  }

  def apply(default: String, translations: (Locale, String)*): Translation = new CommonTranslation(default, translations.toMap)

}
