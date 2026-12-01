name := "bm-backend"

val pekkoV = "1.4.0"
val pekkoHttpV = "1.3.0"
val slf4jV = "2.0.17"
val jenaV = "5.6.0"
val configV = "0.6.1"
val scalaTestV = "3.2.19"
val scalaLoggingV = "3.9.6"
val hashidsV = "4.5.151"
val awsSdkV = "2.33.4"
val dockerJavaV = "3.7.0"

val pekko = "org.apache.pekko" %% "pekko-actor-typed" % pekkoV
val pekkoDiscovery = "org.apache.pekko" %% "pekko-discovery" % pekkoV
val pekkoStream = "org.apache.pekko" %% "pekko-stream-typed" % pekkoV
val pekkoTest = "org.apache.pekko" %% "pekko-actor-testkit-typed" % pekkoV % Test
val pekkoStreamTest = "org.apache.pekko" %% "pekko-stream-testkit" % pekkoV % Test
val pekkoHttp = "org.apache.pekko" %% "pekko-http" % pekkoHttpV
val pekkoHttpXml = "org.apache.pekko" %% "pekko-http-xml" % pekkoHttpV
val pekkoJson = "org.apache.pekko" %% "pekko-http-spray-json" % pekkoHttpV
val config = "com.github.kxbmap" %% "configs" % configV
val jena = "org.apache.jena" % "jena-arq" % jenaV
val scalaTest = "org.scalatest" %% "scalatest" % scalaTestV % "test"
val pekkoTestHttp = "org.apache.pekko" %% "pekko-http-testkit" % pekkoHttpV % "test"
val pekkoLogging = "org.apache.pekko" %% "pekko-slf4j" % pekkoV
val scalaLogging = "com.typesafe.scala-logging" %% "scala-logging" % scalaLoggingV
val slf4jSimple = "org.slf4j" % "slf4j-simple" % slf4jV
val log4j = "org.slf4j" % "log4j-over-slf4j" % slf4jV
val hashIds = "org.picoworks" %% "pico-hashids" % hashidsV
val apacheCompress = "org.apache.commons" % "commons-compress" % "1.28.0"
val apacheCli = "commons-cli" % "commons-cli" % "1.11.0"
val apacheIo = "commons-io" % "commons-io" % "2.21.0"
val mail = "com.sun.mail" % "javax.mail" % "1.6.2"
val freemarker = "org.freemarker" % "freemarker" % "2.3.35"
val googleApi = "com.google.api-client" % "google-api-client" % "2.8.1"
val awsLambda = "software.amazon.awssdk" % "lambda" % awsSdkV
val awsNettyClient = "software.amazon.awssdk" % "netty-nio-client" % awsSdkV
val awsHttpAuthTest = "software.amazon.awssdk" % "http-auth-aws" % awsSdkV % Test
val dockerJava = "com.github.docker-java" % "docker-java-core" % dockerJavaV
val dockerJavaTransport = "com.github.docker-java" % "docker-java-transport-httpclient5" % dockerJavaV
val s3 = "org.apache.pekko" %% "pekko-connectors-s3" % "1.2.0"
val postgresql = "org.postgresql" % "postgresql" % "42.7.14"
val datasourceProxy = "net.ttddyy" % "datasource-proxy" % "1.11.0"
val slick = "com.typesafe.slick" %% "slick" % "3.6.1"
val slickHikariCp = "com.typesafe.slick" %% "slick-hikaricp" % "3.6.1"
val slickPg = "com.github.tminglei" %% "slick-pg" % "0.23.1"

ThisBuild / evictionErrorLevel := Level.Info

val basicSettings = Seq(
  organization := "org.rknown.backend",
  version := "1.0.1",
  scalaVersion := "2.13.18",
  scalacOptions := Seq("-unchecked", "-deprecation", "-feature", "-encoding", "utf8" /*, "-Xlog-implicits"*/),
  Test / parallelExecution := false,
  Test / testOptions += Tests.Argument(TestFrameworks.ScalaTest, "-oDF"),
  resolvers ++= List("jitpack" at "https://jitpack.io", "dl-john-ky-releases" at "https://dl.john-ky.io/maven/releases"),
  dependencyOverrides ++= Seq(
    pekkoStream,
    pekko
  ),
  artifactName := { (sv: ScalaVersion, module: ModuleID, artifact: Artifact) =>
    "cm-" + artifact.name + "_" + sv.binary + "-" + module.revision + "." + artifact.extension
  }
)

lazy val root = project
  .in(file("."))
  .settings(basicSettings: _*)
  .aggregate(core, coreRdf, coreModels, corePekko, coreHttp, coreNode, coreEmail, coreFiles, coreSql, data, user, sla, api)

lazy val core = project
  .in(file("core"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(config, log4j, slf4jSimple, scalaLogging, apacheIo))

lazy val coreRdf = project
  .in(file("core-rdf"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(jena))
  .dependsOn(core)

lazy val coreModels = project
  .in(file("core-models"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(hashIds, scalaTest))
  .dependsOn(coreRdf)

//lazy val coreKvStore = project
//  .in(file("core-kvstore"))
//  .settings(basicSettings: _*)
//  .settings(libraryDependencies ++= Seq(lmdb, scalaTest))
//  .dependsOn(core)

lazy val corePekko = project
  .in(file("core-pekko"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(pekko, pekkoStream, pekkoLogging, pekkoTest, scalaTest))
  .dependsOn(core)

lazy val coreHttp = project
  .in(file("core-http"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(pekkoHttp, pekkoHttpXml, pekkoJson, pekkoStreamTest, pekkoTestHttp))
  .dependsOn(corePekko % "test->test;compile->compile", coreRdf)

lazy val coreProto = project
  .in(file("core-proto"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(pekkoDiscovery))
  .settings(pekkoGrpcCodeGeneratorSettings += "server_power_apis")
  .enablePlugins(PekkoGrpcPlugin)
  .dependsOn(coreHttp % "test->test;compile->compile", coreModels)

lazy val coreNode = project
  .in(file("core-node"))
  .settings(basicSettings: _*)
  .dependsOn(coreHttp % "test->test;compile->compile", coreModels)

lazy val coreEmail = project
  .in(file("core-email"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(mail, freemarker, pekkoJson))
  .dependsOn(core)

lazy val coreFiles = project
  .in(file("core-files"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(s3))
  .dependsOn(coreHttp % "test->test;compile->compile", coreNode % "test->test")

lazy val coreSql = project
  .in(file("core-sql"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(postgresql, datasourceProxy, slick, slickHikariCp, slickPg))
  .dependsOn(corePekko % "test->test;compile->compile", coreNode % "test->test")

lazy val data = project
  .in(file("data"))
  .settings(basicSettings: _*)
  .settings(libraryDependencies ++= Seq(apacheCli))
  .enablePlugins(PackPlugin)
  .dependsOn(coreProto % "test->test;compile->compile", coreNode % "test->test", coreSql)

lazy val user = project
  .in(file("user"))
  .settings(basicSettings: _*)
  .dependsOn(coreNode % "test->test;compile->compile", coreSql)

lazy val sla = project
  .in(file("sla"))
  .settings(basicSettings: _*)
  .enablePlugins(PackPlugin)
  .dependsOn(coreProto % "test->test;compile->compile", coreSql, coreNode % "test->test")

lazy val api = project
  .in(file("api"))
  .settings(basicSettings: _*)
  .settings(packMain := Map("main" -> "org.rknown.backend.api.Main"))
  .settings(libraryDependencies ++= Seq(googleApi, apacheCli, awsLambda, awsNettyClient, awsHttpAuthTest, dockerJava, dockerJavaTransport))
  .enablePlugins(PackPlugin)
  .dependsOn(coreEmail, coreProto, coreFiles, coreSql, coreNode % "test->test;compile->compile", user, sla, data)

ideExcludedDirectories := Seq(
  file("storage"),
  file("target")
)

Global / excludeLintKeys += ideExcludedDirectories
