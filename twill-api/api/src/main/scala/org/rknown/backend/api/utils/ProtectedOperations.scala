package org.rknown.backend.api.utils

import org.rknown.backend.core.Conf

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

final class ProtectedOperations(val signUp: Boolean, workspaceCreation: Boolean, masterKey: String) {
  require(
    !(signUp || workspaceCreation) || !masterKey.isBlank,
    "protected-operations.master-key must be nonblank when protection is enabled."
  )

  private val expectedKey = masterKey.getBytes(UTF_8)

  private def matches(key: Option[String]): Boolean =
    key.exists(value => MessageDigest.isEqual(expectedKey, value.getBytes(UTF_8)))

  def allowsSignUp(key: Option[String]): Boolean = !signUp || matches(key)

  def allowsWorkspaceCreation(key: Option[String]): Boolean = !workspaceCreation || matches(key)
}

object ProtectedOperations {
  private lazy val defaultProtectedOperations: ProtectedOperations = new ProtectedOperations(
    Conf[Boolean]("protected-operations.sign-up").value,
    Conf[Boolean]("protected-operations.workspace-creation").value,
    Conf[String]("protected-operations.master-key").value
  )

  @volatile
  private var configuredOverride: Option[ProtectedOperations] = None

  def configured: ProtectedOperations = configuredOverride.getOrElse(defaultProtectedOperations)

  def validateConfiguration(): Unit = {
    val _ = defaultProtectedOperations
  }

  /** Applies a JVM-wide override until the synchronous operation finishes. */
  def withConfiguration[A](config: ProtectedOperations)(operation: => A): A = synchronized {
    val previous = configuredOverride
    configuredOverride = Some(config)
    try operation
    finally configuredOverride = previous
  }
}
