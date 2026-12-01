package org.rknown.backend.core.models.scraper

import org.rknown.backend.core.models.scraper.Header.Level
import org.rknown.backend.core.{models, util}

case class Header(text: String, level: Level, score: Double) {
  def withScore(score: Double): Header = this.copy(score = score)
}

object Header extends util.TreeFactory[Header, Seq] {
  sealed trait Level {
    def value: Int
  }

  object Level {
    case object H1 extends Level {
      def value: Int = 1
    }

    case object H2 extends Level {
      def value: Int = 2
    }

    case object H3 extends Level {
      def value: Int = 3
    }

    def apply(x: Int): Level = x match {
      case 2 => H2
      case 3 => H3
      case _ => H1
    }

    def apply(x: String): Level = x.toLowerCase match {
      case "h2" => H2
      case "h3" => H3
      case _ => H1
    }

    implicit val levelOrdering: Ordering[Level] = Ordering.by(-_.value)
  }

  def apply(text: String, level: Level): Header = Header(text, level, 0.0)

  protected def emptyTree: Seq[models.scraper.Header.Tree] = Nil
}
