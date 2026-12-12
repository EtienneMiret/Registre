package io.miret.etienne.registre.back.security.exceptions

/**
 * Raised case a valid challenge cannot be used.
 * E.g.:
 *   * expired,
 *   * already used,
 *   * the response to it fails passkey verification.
 */
class ChallengeDeniedException(
  msg: String,
  cause: Throwable? = null,
) : IllegalStateException(msg, cause)
