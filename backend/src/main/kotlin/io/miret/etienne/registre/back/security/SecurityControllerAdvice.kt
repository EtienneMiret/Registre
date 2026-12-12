package io.miret.etienne.registre.back.security

import io.miret.etienne.registre.back.security.exceptions.ChallengeDeniedException
import io.miret.etienne.registre.back.security.exceptions.InvalidClientData
import io.miret.etienne.registre.back.security.exceptions.UnknownUserException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice("io.miret.etienne.registre.back")
class SecurityControllerAdvice {

  private val logger = LoggerFactory.getLogger(SecurityControllerAdvice::class.java)

  @ExceptionHandler(ChallengeDeniedException::class, produces = [MediaType.TEXT_PLAIN_VALUE])
  @ResponseStatus(HttpStatus.FORBIDDEN)
  fun handleInvalidChallenge(e: ChallengeDeniedException): String {
    logger.info("Challenge cannot be used.", e)
    return e.message!!
  }

  @ExceptionHandler(InvalidClientData::class, produces = [MediaType.TEXT_PLAIN_VALUE])
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  fun handleInvalidClientData(e: InvalidClientData): String {
    logger.info("Invalid client data.", e)
    return e.message!!
  }

  @ExceptionHandler(UnknownUserException::class, produces = [MediaType.TEXT_PLAIN_VALUE])
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  fun handleUnknownUser(e: UnknownUserException): String {
    logger.error("User ${e.userId} cannot be found.", e)
    return e.message!!
  }

}
