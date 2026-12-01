package org.rknown.backend.core

package object pekko {

  val isTest: Boolean = Conf[Boolean]("cm.test").value

}
