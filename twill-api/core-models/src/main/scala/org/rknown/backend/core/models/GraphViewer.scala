package org.rknown.backend.core.models

import scala.language.implicitConversions

case class GraphViewer(email: Email, role: GraphViewer.Role)

object GraphViewer {

  implicit def apply(email: Email): GraphViewer = GraphViewer(email, Viewer)

  sealed trait Role

  case object Viewer extends Role

  case object Editor extends Role

  case class Resolved(user: User, role: Role, exists: Boolean, newlyCreated: Boolean = false)
}
