package org.rknown.backend

import org.rknown.backend.core.http.client.TypedHost

package object user {

  sealed trait ElasticSearchWriter extends TypedHost

  sealed trait ElasticSearchReader extends TypedHost

  sealed trait Sparql extends TypedHost

}