ThisBuild / libraryDependencySchemes += "org.scala-lang.modules" %% "scala-xml" % VersionScheme.Always

addSbtPlugin("com.typesafe.play" % "sbt-twirl" % "1.6.10")
addSbtPlugin("org.xerial.sbt" % "sbt-pack" % "0.23")
addSbtPlugin("org.apache.pekko" % "pekko-grpc-sbt-plugin" % "1.2.0")
addSbtPlugin("org.jetbrains.scala" % "sbt-ide-settings" % "1.1.1")