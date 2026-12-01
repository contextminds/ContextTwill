package org.rknown.backend.user.utils

import org.rknown.backend.core.models.{Locale, Translation}

object Translations {

  def copy: Translation = Translation("copy", Locale.CS -> "kopie")

}
