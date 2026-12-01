package org.rknown.backend.core.util

import java.math.BigInteger
import java.net.{URLDecoder, URLEncoder}
import java.security.MessageDigest
import java.text.Normalizer

import scala.annotation.tailrec
import scala.concurrent.duration._
import scala.language.{postfixOps, reflectiveCalls}
import scala.util.Random

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object BasicFunctions {

  def removePunct(s: String): String = s.replaceAll("\\p{Punct}", "").trim

  def stripAccents(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("[\\p{InCombiningDiacriticalMarks}]", "")

  def sanitize(s: String): String = stripAccents(s).trim
    .replaceAll("\\s+", "-")
    .replaceAll("[_.~/#@$&+,;=]", "-")
    .replaceAll("[^\\w-]", "")
    .replaceAll("-{2,}", "-")
    .replaceAll("^-+|-+$", "")
    .toLowerCase

  def limitedRepeatUntil[T](times: Int, waitingTime: Duration = 100 milliseconds)(until: T => Boolean)(f: => T): T = {
    var repeated = 0
    repeatUntil(waitingTime)(until.andThen(_ || repeated >= times)) {
      repeated = repeated + 1
      f
    }
  }

  @tailrec
  def repeatUntil[T](waitingTime: Duration = 100 milliseconds)(until: T => Boolean)(f: => T): T = {
    val rf = f
    if (until(rf)) {
      rf
    } else {
      Thread.sleep(waitingTime.toMillis)
      repeatUntil(waitingTime)(until)(f)
    }
  }

  def md5(string: String): String = {
    val bigInt = new BigInteger(1, md5Bytes(string))
    bigInt.toString(16)
  }

  def urlencode(x: String): String = URLEncoder.encode(x, "UTF-8")
    .replace("+", "%20")
    .replace("%7E", "~")
    .replace("%27", "'")
    .replace("%28", "(")
    .replace("%29", ")")
    .replace("%21", "!")

  def urldecode(x: String): String = URLDecoder.decode(x, "UTF-8")

  def md5Bytes(string: String): Array[Byte] = MessageDigest.getInstance("MD5").digest(string.getBytes("UTF-8"))

  def randomString(n: Int): String = Random.alphanumeric.take(n).mkString

  def tryClose[A, B <: {def close(): Unit}](closeable: B)(f: B => A): A = try {
    f(closeable)
  } finally {
    closeable.close()
  }

  def round(x: Double, precision: Int): Double = BigDecimal(x).setScale(precision, BigDecimal.RoundingMode.HALF_UP).toDouble

  def unicodeTrim(x: String): String = x.replace('\u00A0', ' ').trim

}
