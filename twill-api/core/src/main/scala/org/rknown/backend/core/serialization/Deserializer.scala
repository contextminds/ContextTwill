package org.rknown.backend.core.serialization

import java.io.{BufferedInputStream, ByteArrayInputStream, EOFException, InputStream}
import java.util

import scala.math.Numeric.IntIsIntegral
import scala.util.{Failure, Success, Try}
import NumericByteArray._
import org.apache.commons.io.IOUtils

/**
  * Created by Vaclav Zeman on 31. 7. 2017.
  */
trait Deserializer[T] {

  def deserialize(v: Array[Byte]): T

}

object Deserializer {

  class DeserializationException(msg: String) extends Exception(msg)

  trait Reader[T] {
    def read(): Option[T]
  }

  def directDeserialize[T](array: Array[Byte])(implicit deserializer: Deserializer[T]): T = {
    deserializer.deserialize(array)
  }

  def directDeserialize[T](is: InputStream)(implicit deserializer: Deserializer[T]): T = {
    deserializer.deserialize(IOUtils.toByteArray(is))
  }

  def deserialize[T](array: Array[Byte])(implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): T = deserialize(new ByteArrayInputStream(array))(deserializer, serializationSize)

  def deserialize[T](is: InputStream)(implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): T = {
    if (serializationSize.size >= 0) {
      val readBytes = new Array[Byte](serializationSize.size)
      if (serializationSize.size == 0) {
        deserializer.deserialize(readBytes)
      } else {
        var bytesRead = 0
        //we need to read bytes incrementally since, e.g., for GZipInputStream all bytes are not red into an array when we use read(array) method
        while (bytesRead < readBytes.length) {
          val currentBytesRead = is.read(readBytes, bytesRead, readBytes.length - bytesRead)
          if (currentBytesRead == -1) {
            throw new EOFException()
          }
          bytesRead += currentBytesRead
        }
        deserializer.deserialize(readBytes)
      }
    } else {
      val size = deserialize[Int](is)
      deserialize(is)(deserializer, SerializationSize[T](size))
    }
  }

  def deserializeOpt[T](is: InputStream)(implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Option[T] = Try(deserialize[T](is)) match {
    case Success(x) => Some(x)
    case Failure(_: EOFException) => None
    case Failure(x) => throw x
  }

  def deserializeFromInputStream[T, R](buildInputStream: => InputStream)
                                      (f: Reader[T] => R)
                                      (implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): R = {
    val is = new BufferedInputStream(buildInputStream)
    try {
      f(() => deserializeOpt[T](is))
    } finally {
      is.close()
    }
  }

  implicit def iteratorDeserializer[T](implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Deserializer[Iterator[T]] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    Iterator.continually(deserializeOpt[T](bais)).takeWhile(_.nonEmpty).map(_.get)
  }

  private def fromIteratorDeserializer[T, A](f: Iterator[T] => A)(implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Deserializer[A] = {
    val deser = iteratorDeserializer[T]
    (v: Array[Byte]) => f(deser.deserialize(v))
  }

  implicit def seqDeserializer[T](implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Deserializer[Seq[T]] = fromIteratorDeserializer[T, Seq[T]](_.toVector)

  implicit def iterableDeserializer[T](implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Deserializer[Iterable[T]] = fromIteratorDeserializer[T, Iterable[T]](_.toVector)

  implicit def setDeserializer[T](implicit deserializer: Deserializer[T], serializationSize: SerializationSize[T]): Deserializer[Set[T]] = fromIteratorDeserializer[T, Set[T]](_.toSet)

  implicit def optionDeserializer[T](implicit deserializer: Deserializer[T]): Deserializer[Option[T]] = (v: Array[Byte]) => {
    if (v.length == 0) {
      None
    } else {
      Some(deserializer.deserialize(util.Arrays.copyOfRange(v, 1, v.length)))
    }
  }

  implicit val stringDeserializer: Deserializer[String] = (v: Array[Byte]) => new String(v, "UTF-8")

  implicit val arrayByteDeserializer: Deserializer[Array[Byte]] = (v: Array[Byte]) => v

  implicit val booleanDeserializer: Deserializer[Boolean] = (v: Array[Byte]) => v.head == 1

  implicit def numberDeserializer[T](implicit n: Numeric[T]): Deserializer[T] = (v: Array[Byte]) => byteArrayToNumber[T](v)

  implicit def eitherDeserializer[T1, T2](implicit
                                          deserializer1: Deserializer[T1],
                                          serializationSize1: SerializationSize[T1],
                                          deserializer2: Deserializer[T2],
                                          serializationSize2: SerializationSize[T2]): Deserializer[Either[T1, T2]] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    bais.read() match {
      case 1 => Left(Deserializer.deserialize[T1](bais))
      case 2 => Right(Deserializer.deserialize[T2](bais))
      case x => throw new DeserializationException("No deserializer for index: " + x)
    }
  }

  implicit def tuple2Deserializer[T1, T2](implicit
                                          deserializer1: Deserializer[T1],
                                          serializationSize1: SerializationSize[T1],
                                          deserializer2: Deserializer[T2],
                                          serializationSize2: SerializationSize[T2]): Deserializer[(T1, T2)] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    (Deserializer.deserialize[T1](bais), Deserializer.deserialize[T2](bais))
  }

  implicit def tuple3Deserializer[T1, T2, T3](implicit
                                              deserializer1: Deserializer[T1],
                                              serializationSize1: SerializationSize[T1],
                                              deserializer2: Deserializer[T2],
                                              serializationSize2: SerializationSize[T2],
                                              deserializer3: Deserializer[T3],
                                              serializationSize3: SerializationSize[T3]): Deserializer[(T1, T2, T3)] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    (Deserializer.deserialize[T1](bais), Deserializer.deserialize[T2](bais), Deserializer.deserialize[T3](bais))
  }

  implicit def tuple4Deserializer[T1, T2, T3, T4](implicit
                                                  deserializer1: Deserializer[T1],
                                                  serializationSize1: SerializationSize[T1],
                                                  deserializer2: Deserializer[T2],
                                                  serializationSize2: SerializationSize[T2],
                                                  deserializer3: Deserializer[T3],
                                                  serializationSize3: SerializationSize[T3],
                                                  deserializer4: Deserializer[T4],
                                                  serializationSize4: SerializationSize[T4]): Deserializer[(T1, T2, T3, T4)] = (v: Array[Byte]) => {
    val bais = new ByteArrayInputStream(v)
    (Deserializer.deserialize[T1](bais), Deserializer.deserialize[T2](bais), Deserializer.deserialize[T3](bais), Deserializer.deserialize[T4](bais))
  }

}
