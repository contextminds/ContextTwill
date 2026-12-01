package org.rknown.backend.core.rdf

import org.rknown.backend.core.rdf.query.TriplePattern.Variable

package object query {

  type Projection = Map[Variable, TripleItem]

}
