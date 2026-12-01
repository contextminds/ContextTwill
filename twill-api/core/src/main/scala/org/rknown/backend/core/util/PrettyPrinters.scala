package org.rknown.backend.core.util

import java.text.StringCharacterIterator
import java.util.Locale
import scala.concurrent.duration.{DAYS, Duration, DurationLong, FiniteDuration, HOURS, MICROSECONDS, MILLISECONDS, MINUTES, NANOSECONDS, SECONDS, TimeUnit}

object PrettyPrinters {

  /**
    * Binary (1 Ki = 1,024)
    *
    * @param fileSize bytes
    * @return
    */
  def prettyFileSize(fileSize: Long): String = {
    if (fileSize <= 0) return "0 B"
    val units: Array[String] = Array("B", "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB")
    val digitGroup: Int = (Math.log10(fileSize.toDouble) / Math.log10(1024)).toInt
    f"${fileSize / Math.pow(1024, digitGroup)}%3.2f ${units(digitGroup)}"
  }

  /**
    * SI (1 k = 1,000)
    *
    * @param bytes bytes
    * @return
    */
  def prettyByteSize(bytes: Long): String = {
    if (-1000 < bytes && bytes < 1000) return s"$bytes B"
    val ci = new StringCharacterIterator("kMGTPE")
    var finalBytes = bytes
    while (finalBytes <= -999_950 || finalBytes >= 999_950) {
      finalBytes /= 1000
      ci.next
    }
    String.format("%.2f %cB", finalBytes / 1000.0, ci.current)
  }

  def prettyDuration(duration: Duration, includeNanos: Boolean = false, precision: Int = 4): String = {
    require(precision > 0, "precision must be > 0")

    duration match {
      case d: FiniteDuration =>
        val nanos = d.toNanos
        val absNanos = math.abs(nanos)
        val unit = chooseUnit(absNanos)
        val value = absNanos.toDouble / NANOSECONDS.convert(1, unit)

        s"%.${precision}g %s%s".formatLocal(
          Locale.ROOT,
          value * math.signum(nanos),
          abbreviate(unit),
          if (includeNanos) s" ($nanos ns)" else "")

      case Duration.MinusInf => s"-∞ (minus infinity)"
      case Duration.Inf => s"∞ (infinity)"
      case _ => "undefined"
    }
  }

  private def chooseUnit(nanos: Long): TimeUnit = {
    val d = nanos.nanos
    if (d.toDays > 0) DAYS
    else if (d.toHours > 0) HOURS
    else if (d.toMinutes > 0) MINUTES
    else if (d.toSeconds > 0) SECONDS
    else if (d.toMillis > 0) MILLISECONDS
    else if (d.toMicros > 0) MICROSECONDS
    else NANOSECONDS
  }

  private def abbreviate(unit: TimeUnit): String = unit match {
    case NANOSECONDS => "ns"
    case MICROSECONDS => "μs"
    case MILLISECONDS => "ms"
    case SECONDS => "s"
    case MINUTES => "min"
    case HOURS => "h"
    case DAYS => "d"
  }

  implicit class PimpedDuration(val duration: Duration) extends AnyVal {
    def pretty: String = prettyDuration(duration)

    def pretty(includeNanos: Boolean): String = prettyDuration(duration, includeNanos)

    def pretty(precision: Int): String = prettyDuration(duration, precision = precision)

    def pretty(includeNanos: Boolean, precision: Int): String = prettyDuration(duration, includeNanos, precision)
  }

}