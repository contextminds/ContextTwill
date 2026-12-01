package org.rknown.backend.core.http

import java.io.File

/**
  * Created by Vaclav Zeman on 2. 7. 2019.
  */
case class HttpsSettings(password: Array[Char], keyFile: File, port: Int)
