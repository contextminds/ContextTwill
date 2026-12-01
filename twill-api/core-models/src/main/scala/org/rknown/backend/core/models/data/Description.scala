package org.rknown.backend.core.models.data

import java.time.Instant

/**
  * Created by Vaclav Zeman on 11. 8. 2020.
  */
trait Description

object Description {
  trait WithTimestamp extends Description {
    def timestamp: Option[Instant]

    def fieldsWithoutTimestamp: Iterator[Any]
  }

  class WithoutTimestamp private(val description: Description, private val keyBuilder: () => Iterator[Any]) {
    override def hashCode(): Int = scala.util.hashing.MurmurHash3.orderedHash(keyBuilder())

    override def equals(obj: Any): Boolean = obj match {
      case that: WithoutTimestamp =>
        (this eq that) || (this.description.getClass == that.description.getClass && keyBuilder().sameElements(that.keyBuilder()))
      case _ => false
    }
  }

  object WithoutTimestamp {
    def apply(description: Description): WithoutTimestamp = description match {
      case description: WithTimestamp =>
        new WithoutTimestamp(description, () => description.fieldsWithoutTimestamp)
      case _ =>
        new WithoutTimestamp(description, () => Iterator(description))
    }
  }
}
