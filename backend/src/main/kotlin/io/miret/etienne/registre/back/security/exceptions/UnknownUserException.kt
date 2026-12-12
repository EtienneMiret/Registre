package io.miret.etienne.registre.back.security.exceptions

/**
 * Raised when a userId specified in the database cannot be found
 * in the `users` collection.
 */
class UnknownUserException(val userId: String)
  : RuntimeException("Unknown user: $userId.")
