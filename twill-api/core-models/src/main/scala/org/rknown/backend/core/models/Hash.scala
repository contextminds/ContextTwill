package org.rknown.backend.core.models

import org.pico.hashids.Hashids
import org.rknown.backend.core.Conf
import org.rknown.backend.core.util.BasicFunctions

sealed trait Hash[I] {
  def encode(x: I): String

  def encodeSeq(x: Seq[I]): String
}

object Hash {

  sealed trait HashDecoder[I] extends Hash[I] {
    def decode(x: String): Option[I]

    def decodeSeq(x: String): Seq[I]
  }

  case class HashIds(salt: String, minHashLength: Int) extends HashDecoder[Long] {
    private val hashids = Hashids.reference(salt, minHashLength)

    def decode(x: String): Option[Long] = hashids.decode(x).headOption

    def encode(x: Long): String = hashids.encode(x)

    def encodeSeq(x: Seq[Long]): String = hashids.encode(x: _*)

    def decodeSeq(x: String): List[Long] = hashids.decode(x)
  }

  case class HashMd5(hashLength: Int) extends Hash[String] {
    def encode(x: String): String = {
      Iterator.iterate(BasicFunctions.md5(x))(x => s"$x${BasicFunctions.md5(x)}").find(_.length >= hashLength).get.take(hashLength)
    }

    def encodeSeq(x: Seq[String]): String = encode(x.mkString)
  }

  implicit class PimpedHashString(val hash: Hash[String]) extends AnyVal {
    def cropString(x: String, maxLength: Int): String = {
      if (x.length <= maxLength) {
        x
      } else {
        val hashedString = hash.encode(x)
        if (hashedString.length >= maxLength) {
          hashedString.take(maxLength)
        } else {
          s"${x.take(maxLength - hashedString.length)}$hashedString"
        }
      }
    }
  }

  sealed trait Type

  object Type {
    sealed trait Uni extends Type

    sealed trait Graph extends Type

    sealed trait KnowledgeBase extends Type
  }

  class StringNumbersTypedHashEncoder[T <: Type] private[Hash](hash: Hash[Long]) extends Hash[Long] {
    def encode(x: Long): String = hash.encode(x)

    def encodeSeq(x: Seq[Long]): String = hash.encodeSeq(x)
  }

  class StringNumbersTypedHashDecoder[T <: Type] private[Hash](hash: HashDecoder[Long]) extends StringNumbersTypedHashEncoder[T](hash) with HashDecoder[Long] {
    def decode(x: String): Option[Long] = hash.decode(x)

    def decodeSeq(x: String): Seq[Long] = hash.decodeSeq(x)
  }

  object Provider {
    implicit object Uni extends StringNumbersTypedHashDecoder[Type.Uni](HashIds(Conf[String](s"cm.hash-provider.uni").value, 5))

    implicit object GraphLongHash extends StringNumbersTypedHashDecoder[Type.Graph](HashIds(Conf[String](s"cm.hash-provider.graph-long-hash").value, 44))

    implicit object KnowledgeBaseHash extends StringNumbersTypedHashDecoder[Type.KnowledgeBase](HashIds(Conf[String](s"cm.hash-provider.knowledge-base").value, 5))
  }

}