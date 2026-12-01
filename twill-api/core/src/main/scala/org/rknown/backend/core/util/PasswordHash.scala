package org.rknown.backend.core.util

import java.nio.charset.StandardCharsets.UTF_8
import java.security.{MessageDigest, SecureRandom}
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import scala.util.Try

/**
 * Password storage with salted PBKDF2-HMAC-SHA256, which the JDK provides without extra dependencies.
 *
 * Stored format: `pbkdf2_sha256$<iterations>$<base64 salt>$<base64 hash>`.
 *
 * Any other stored value is a legacy unsalted MD5 digest from [[BasicFunctions.md5]]. Legacy values
 * still verify, and [[needsRehash]] reports them, so callers can replace them after a successful login.
 */
object PasswordHash {

  private val scheme = "pbkdf2_sha256"
  private val prefix = scheme + "$"

  /** Iteration count recommended for PBKDF2-HMAC-SHA256 by the OWASP Password Storage Cheat Sheet. */
  val iterations: Int = 600000

  private val saltBytes = 16
  private val hashBytes = 32
  private val random = new SecureRandom()
  private val encoder = Base64.getEncoder.withoutPadding()
  private val decoder = Base64.getDecoder

  def hash(password: String): String = {
    val salt = new Array[Byte](saltBytes)
    random.nextBytes(salt)
    List(scheme, iterations.toString, encoder.encodeToString(salt), encoder.encodeToString(derive(password, salt, iterations, hashBytes)))
      .mkString("$")
  }

  def verify(password: String, stored: String): Boolean = {
    if (stored.startsWith(prefix)) {
      parse(stored).exists { case (rounds, salt, expected) =>
        Try(derive(password, salt, rounds, expected.length)).toOption.exists(MessageDigest.isEqual(_, expected))
      }
    } else {
      MessageDigest.isEqual(BasicFunctions.md5(password).getBytes(UTF_8), stored.getBytes(UTF_8))
    }
  }

  /** True for legacy MD5 values and for hashes made with fewer iterations than [[iterations]]. */
  def needsRehash(stored: String): Boolean = !parse(stored).exists(_._1 >= iterations)

  private def parse(stored: String): Option[(Int, Array[Byte], Array[Byte])] = {
    if (stored.startsWith(prefix)) {
      stored.stripPrefix(prefix).split('$') match {
        case Array(roundsText, saltText, hashText) =>
          for {
            rounds <- roundsText.toIntOption if rounds > 0
            salt <- Try(decoder.decode(saltText)).toOption if salt.nonEmpty
            hash <- Try(decoder.decode(hashText)).toOption if hash.nonEmpty
          } yield (rounds, salt, hash)
        case _ => None
      }
    } else {
      None
    }
  }

  private def derive(password: String, salt: Array[Byte], rounds: Int, length: Int): Array[Byte] = {
    val spec = new PBEKeySpec(password.toCharArray, salt, rounds, length * 8)
    try {
      SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded
    } finally {
      spec.clearPassword()
    }
  }

}
