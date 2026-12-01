package org.rknown.backend.core.http.formats

import org.apache.pekko.http.scaladsl.model.MediaType
import org.apache.jena.riot.RDFFormat

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 5. 1. 2018.
  */
object RdfFormats {

  implicit def mediaTypeToJenaFormat(mediaType: MediaType): RDFFormat = {
    val pf: PartialFunction[MediaType, RDFFormat] = {
      case RdfMediaTypes.`application/ld+json` => RDFFormat.JSONLD_PRETTY
    }
    pf.applyOrElse(mediaType, RdfMediaTypes.mediaTypeToJenaFormat)
  }

}
