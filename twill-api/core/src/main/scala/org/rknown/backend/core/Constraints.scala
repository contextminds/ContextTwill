package org.rknown.backend.core

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 21. 2. 2019.
  */
object Constraints {

  //common
  val maxNameLength = 160
  val maxDescriptionLength = 10000
  val maxConceptLabelLength = 1000

  //resources in graph
  val maxGraphElements = 3000
  val maxResourceTags = 7
  val maxResourceProperties = 30

  //organization
  val maxWorkspaceOwners = 500
  val maxTeamsPerWorkspace = 500
  val maxMembersPerTeam = 10000
  val maxFoldersPerWorkspace = 1000
  val maxWorkspacesPerUser = 100

  //graph
  val maxGraphFolders = 50
  val maxGraphTags = 7
  val maxViewers = 100
  val maxGraphsPerUser = 10000

  //user data
  val maxNickLength = 30
  val maxPasswordLength = 256
  val maxLoginLifetime: FiniteDuration = 30 days
  val defaultLoginLifetime: FiniteDuration = 30 minutes
  val maxSubUsers = 1000

  //fulltext
  val maxGraphsFromFulltext = 100

  //lucene
  val maxResourcesSize = 1000

  lazy val superAdmins: Set[String] = Conf[Set[String]]("cm.admins").value.map(_.toLowerCase)

}