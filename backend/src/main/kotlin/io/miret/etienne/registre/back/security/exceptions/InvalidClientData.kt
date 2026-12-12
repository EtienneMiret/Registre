package io.miret.etienne.registre.back.security.exceptions

/**
 * Raised when the data received from the client doesn't comply with WebAuthn.
 *
 * @param message Message explaining the issue, **will be sent to the client**.
 */
class InvalidClientData(message: String, cause: Throwable? = null)
  : IllegalArgumentException(message, cause)
