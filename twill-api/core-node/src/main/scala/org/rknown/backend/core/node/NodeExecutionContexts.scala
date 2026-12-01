package org.rknown.backend.core.node

import org.rknown.backend.core.pekko.ExecutionContexts.ExecutionContextsType

object NodeExecutionContexts {

  sealed trait NodeProxy extends ExecutionContextsType {
    def name: String = "node-proxy-dispatcher"
  }

  implicit object NodeProxy extends NodeProxy

}
