package org.rknown.backend.core.http

import org.rknown.backend.core.Conf

/**
  * Created by Vaclav Zeman on 13. 8. 2017.
  */
trait ServerConf {

  val configServerPrefix: String

  lazy val host: String = Conf[String](configServerPrefix + ".host").value
  lazy val port: Int = Conf[Int](configServerPrefix + ".port").value
  lazy val rootPath: String = Conf[String](configServerPrefix + ".root-path").value

}
