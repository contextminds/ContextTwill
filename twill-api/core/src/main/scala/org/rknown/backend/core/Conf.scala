package org.rknown.backend.core

import com.typesafe.config.ConfigFactory
import configs.syntax._
import configs.{ConfigReader, Result}

/**
  * Created by Vaclav Zeman on 13. 8. 2017.
  */
object Conf {

  private val conf = ConfigFactory.load().withFallback(ConfigFactory.systemEnvironment())

  def apply[A](path: String)(implicit a: ConfigReader[A]): Result[A] = conf.get(path)

}
