package org.rknown.backend.data.models

import org.apache.commons.cli
import org.apache.commons.cli.{CommandLine, CommandLineParser, DefaultParser}
import org.rknown.backend.data.models.Options.RelatedConcepts.RelationType

object Options {

  class RelatedConcepts private(cmd: CommandLine) {
    private lazy val includeWeakRelations: Boolean = cmd.hasOption('w')

    private lazy val directOnly: Boolean = cmd.hasOption('d')

    lazy val relationType: RelationType = {
      if (directOnly) {
        RelationType.Direct
      } else if (includeWeakRelations) {
        RelationType.All
      } else {
        RelationType.WithoutWeak
      }
    }

    override def toString: String = s"RelatedConcepts - includeWeakRelations: $includeWeakRelations, directOnly: $directOnly"
  }

  object RelatedConcepts {
    sealed trait RelationType

    object RelationType {
      case object All extends RelationType

      case object Direct extends RelationType

      case object WithoutWeak extends RelationType
    }

    private val options = new cli.Options()

    options.addOption("w", false, "include weak relations")
    options.addOption("d", false, "direct relations only")

    def apply(x: Iterable[String]): RelatedConcepts = {
      val parser: CommandLineParser = new DefaultParser
      new RelatedConcepts(parser.parse(options, x.toArray))
    }
  }

  class ExistingPaths private(cmd: CommandLine) {
    lazy val includeWeakRelations: Boolean = cmd.hasOption('w')
    lazy val directOnly: Boolean = cmd.hasOption('d')

    override def toString: String = s"ExistingPaths - includeWeakRelations: $includeWeakRelations, directOnly: $directOnly"
  }

  object ExistingPaths {
    private val options = new cli.Options()

    options.addOption("w", false, "include weak relations")
    options.addOption("d", false, "direct only relations")

    def apply(x: Iterable[String]): ExistingPaths = {
      val parser: CommandLineParser = new DefaultParser
      new ExistingPaths(parser.parse(options, x.toArray))
    }
  }

}