package org.rknown.backend.core.models

import org.rknown.backend.core.models
import org.rknown.backend.core.models.Id.Composed
import org.rknown.backend.core.rdf.{Prefix, TripleItem}
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.BasicFunctions._

import java.net.InetAddress
import scala.concurrent.Future
import scala.language.implicitConversions
import scala.reflect.ClassTag

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
sealed trait Id {

  def +(id: Id): Id = this match {
    case Composed(ids) => Composed(ids :+ id)
    case _ => Composed(Vector(this, id))
  }

  def extract[T <: Id](implicit ct: ClassTag[T]): Option[T] = this match {
    case ct(x) => Some(x)
    case Composed(ids) => ids.iterator.map(_.extract[T]).find(_.isDefined).flatten
    case _ => None
  }

  def forcedExtract[T <: Id](implicit ct: ClassTag[T]): T = {
    val id = extract[T]
    require(id.isDefined, s"Id ${ct.toString()} is not presented.")
    id.get
  }

  def extractFuture[T <: Id](implicit ct: ClassTag[T]): Future[T] = extract[T] match {
    case Some(x) => Future.successful(x)
    case None => Future.failed(ValidationException("InvalidId", "Invalid ID."))
  }

  def hasSameIdAs(id: Id): Boolean = this match {
    case Id.Composed(ids) => ids.exists(_.hasSameIdAs(id))
    case x => id match {
      case Id.Composed(ids) => ids.exists(hasSameIdAs)
      case y => x == y
    }
  }

}

object Id {

  case object Empty extends Id

  case class UUID(id: java.util.UUID) extends Id

  case class Ip(ip: InetAddress) extends Id

  case class Uri(uri: String) extends Id {
    def toName: Id.Name = Id.Name(uri.replaceAll(".+/", ""))

    def toTypedName[T](implicit tp: TypedPrefix[T]): Option[TypedId.Name[T]] = {
      val uri = toTripleItemUri.toPrefixed()
      if (uri.prefix == tp.prefix) Some(TypedId.Name[T](uri.localName)) else None
    }

    def toTripleItemUri = TripleItem.LongUri(uri)
  }

  case class Name(name: String) extends Id {
    def toUri(nameSpace: String): Id.Uri = Id.Uri(nameSpace + name)

    def toUri(prefix: Prefix): Id.Uri = toUri(prefix.nameSpace)

    def toUri[T](implicit tp: TypedPrefix[T]): Id.Uri = toUri(tp.prefix)

    def toNumber[T <: Hash.Type](implicit decoder: Hash.StringNumbersTypedHashDecoder[T]): Option[Number] = decoder.decode(name).map(Number)
  }

  case class SharedName(name: String) extends Id {
    def toTwoNumbers[T <: Hash.Type](implicit decoder: Hash.StringNumbersTypedHashDecoder[T]): Option[TwoNumbers] = decoder.decodeSeq(name) match {
      case Seq(num1, num2) => Some(TwoNumbers(num1, num2))
      case _ => None
    }
  }

  case class Hashed(hash: String) extends Id

  case class Number(number: Long) extends Id {
    def toName[T <: Hash.Type](implicit encoder: Hash.StringNumbersTypedHashEncoder[T]): Name = Name(encoder.encode(number))
  }

  case class TwoNumbers(number1: Long, number2: Long) extends Id {
    def toNumber: Number = Number(number1)

    def toSharedName[T <: Hash.Type](implicit encoder: Hash.StringNumbersTypedHashEncoder[T]): SharedName = SharedName(encoder.encodeSeq(List(number1, number2)))
  }

  case class Email(email: models.Email) extends Id {
    def toHashed: Id.Hashed = Hashed(md5(email.email))
  }

  case class Composed(ids: Seq[Id]) extends Id

  object IdVariants {

    sealed trait IdVariant {
      val id: Id
    }

    trait CanHave[T <: Id] extends IdVariant {
      def optId(implicit classTag: ClassTag[T]): Option[T] = id.extract[T]

      def futureId(implicit classTag: ClassTag[T]): Future[T] = id.extractFuture[T]
    }

    trait OneOf2[T1 <: Id, T2 <: Id] extends IdVariant {
      def optId1(implicit classTag: ClassTag[T1]): Option[T1] = id.extract[T1]

      def optId2(implicit classTag: ClassTag[T2]): Option[T2] = id.extract[T2]

      def futureId1(implicit classTag: ClassTag[T1]): Future[T1] = id.extractFuture[T1]

      def futureId2(implicit classTag: ClassTag[T2]): Future[T2] = id.extractFuture[T2]
    }

    trait OneOf3[T1 <: Id, T2 <: Id, T3 <: Id] extends IdVariant {
      def optId1(implicit classTag: ClassTag[T1]): Option[T1] = id.extract[T1]

      def optId2(implicit classTag: ClassTag[T2]): Option[T2] = id.extract[T2]

      def optId3(implicit classTag: ClassTag[T3]): Option[T3] = id.extract[T3]

      def futureId1(implicit classTag: ClassTag[T1]): Future[T1] = id.extractFuture[T1]

      def futureId2(implicit classTag: ClassTag[T2]): Future[T2] = id.extractFuture[T2]

      def futureId3(implicit classTag: ClassTag[T3]): Future[T3] = id.extractFuture[T3]
    }

    trait MustHave[T <: Id] extends IdVariant {
      def fixedId: T
    }

    trait AllOf2[T1 <: Id, T2 <: Id] extends IdVariant {
      def id1: T1

      def id2: T1
    }

  }

  def apply(id: java.util.UUID): Id = UUID(id)

  def uuid: Id.UUID = Id.UUID(java.util.UUID.randomUUID())

  def apply(string: String): Id = {
    if (string.matches("^https?://.+")) {
      Id.Uri(string)
    } else if (string.matches(".+@.+[.].+")) {
      Id.Email(string)
    } else {
      Name(string)
    }
  }

  val anonymousIdUri: Id.Uri = Id.Name("Anonymous").toUri(Prefix.cm)

}