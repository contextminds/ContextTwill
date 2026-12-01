package org.rknown.backend.core.validators

import org.rknown.backend.core.validators.CommonValidators.{NonEmpty, RegExp}

import scala.util.Try

object AdvancedValidators {

  case object IsWikipediaURI extends Validator[String] {
    def validate(x: String): Try[String] = (NonEmpty() & RegExp("https://[a-z]{2,3}\\.wikipedia\\.org/wiki/.+", msg = "Invalid Wikipedia URI")).validate(x)
  }

}
