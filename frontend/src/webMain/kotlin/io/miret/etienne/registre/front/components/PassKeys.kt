package io.miret.etienne.registre.front.components

import io.miret.etienne.registre.common.passkey.Passkey
import io.miret.etienne.registre.common.passkey.RegistrationDtoRequest
import io.miret.etienne.registre.common.passkey.RegistrationOptions
import io.miret.etienne.registre.common.passkey.RegistrationResponseData
import io.miret.etienne.registre.front.lib.decodeFromBase64Url
import io.miret.etienne.registre.front.lib.encodeToBase64Url
import io.miret.etienne.registre.front.lib.toRequirement
import js.reflect.unsafeCast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import react.*
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.ul
import web.authn.*
import web.credentials.CredentialCreationOptions
import web.credentials.create
import web.encoding.TextEncoder
import web.errors.DOMException
import web.errors.InvalidStateError
import web.errors.NotAllowedError
import web.html.*
import web.http.*
import web.navigator.navigator

val PassKeys = FC<Props>("PassKeys") {
  var passkeys by useState<List<Passkey>?>(null)
  var loadError by useState<Short?>(null)
  var registering by useState(false)
  var newPasskeyName by useState("")
  var registrationError by useState<String?>(null)

  // Reports failures through loadError only: never throws (except on cancellation), so callers need no error handler.
  suspend fun loadPasskeys() {
    val response = try {
      fetch("/api/auth/users/@me/passkeys")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      console.error(e)
      loadError = 600
      return
    }
    if (response.ok) {
      passkeys = try {
        Json.decodeFromString(response.text())
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        console.error(e)
        loadError = 601
        return
      }
      loadError = null
    } else {
      loadError = response.status
    }
  }

  useEffectOnce {
    MainScope().launch { loadPasskeys() }
  }

  h2 { +"Clés d’accès" }

  when {
    loadError != null -> p { +"Erreur $loadError lors du chargement des clés d’accès." }
    passkeys == null -> p { +"Chargement…" }
    passkeys!!.isEmpty() -> p { +"Aucune clé d’accès enregistrée." }
    else -> ul {
      passkeys!!.forEach { passkey ->
        li {
          key = Key(passkey.id)
          +"${passkey.name} — créée le ${passkey.createdAt}"
          passkey.lastUsedAt?.let { +" — dernière utilisation le $it" }
        }
      }
    }
  }

  if (!registering) {
    button {
      type = ButtonType.button
      onClick = { registering = true }
      +"Enregistrer une nouvelle clé d’accès"
    }
  } else {
    form {
      onSubmit = { event ->
        event.preventDefault()
        registrationError = null
        // Shows any error not handled inside the coroutine (network failure, unexpected response…).
        val errorHandler = CoroutineExceptionHandler { _, e ->
          console.error(e)
          registrationError = "Erreur lors de l’enregistrement ☹️ : ${e.message}"
        }
        MainScope().launch(errorHandler) {
          // 1. Fetch registration challenge
          val challengeResponse = fetch("/api/auth/passkey/registration/challenge")
          if (!challengeResponse.ok) {
            registrationError = "Erreur ${challengeResponse.status} lors de l’enregistrement ☹️."
            return@launch
          }
          val options = Json.decodeFromString<RegistrationOptions>(challengeResponse.text())

          // 2. Invoke the browser WebAuthn API
          // It throws a DOMException when the user cancels, on timeout, or on refusal.
          val credential = try {
            navigator.credentials.create(
              CredentialCreationOptions(
                publicKey = PublicKeyCredentialCreationOptions(
                  challenge = decodeFromBase64Url(options.challenge),
                  rp = PublicKeyCredentialRpEntity(
                    id = options.rp.id,
                    name = options.rp.name,
                  ),
                  user = PublicKeyCredentialUserEntity(
                    // The user handle is the UTF-8 bytes of the user ID, which the backend checks at login.
                    id = TextEncoder().encode(options.user.id),
                    name = options.user.name,
                    displayName = options.user.name,
                  ),
                  pubKeyCredParams = unsafeCast(
                    options.pubKeyCredParams.map { param ->
                      PublicKeyCredentialParameters(
                        type = PublicKeyCredentialType.publicKey,
                        alg = unsafeCast(param.alg.toInt()),
                      )
                    }.toTypedArray()
                  ),
                  timeout = options.timeout.toInt(),
                  attestation = AttestationConveyancePreference.none,
                  authenticatorSelection = AuthenticatorSelectionCriteria(
                    residentKey = when (options.authenticatorSelection.residentKey) {
                      "required" -> ResidentKeyRequirement.required
                      "preferred" -> ResidentKeyRequirement.preferred
                      else -> ResidentKeyRequirement.discouraged
                    },
                    requireResidentKey = options.authenticatorSelection.requireResidentKey,
                    userVerification = options.authenticatorSelection.userVerification.toRequirement(),
                  ),
                  excludeCredentials = unsafeCast(
                    options.excludeCredentials.map { excluded ->
                      PublicKeyCredentialDescriptor(
                        id = decodeFromBase64Url(excluded.id),
                        type = PublicKeyCredentialType.publicKey,
                      )
                    }.toTypedArray()
                  ),
                ),
              ),
            ) as? PublicKeyCredential
          } catch (e: DOMException) {
            registrationError = when (e.name) {
              DOMException.NotAllowedError -> "Enregistrement annulé ou refusé."
              DOMException.InvalidStateError -> "Cet appareil a déjà une clé d’accès pour ce compte."
              else -> "Erreur lors de l’enregistrement ☹️ : ${e.message}"
            }
            return@launch
          }
          if (credential == null) {
            registering = false
            return@launch
          }

          // 3. Build the request DTO from the browser credential
          val attestationResponse = credential.response as AuthenticatorAttestationResponse
          val request = RegistrationDtoRequest(
            name = newPasskeyName,
            response = RegistrationResponseData(
              clientDataJSON = encodeToBase64Url(attestationResponse.clientDataJSON),
              attestationObject = encodeToBase64Url(attestationResponse.attestationObject),
            ),
          )

          // 4. Submit to server
          val registrationResponse = fetch(
            "/api/auth/passkey/registration",
            RequestInit(
              method = RequestMethod.POST,
              body = BodyInit(Json.encodeToString(request)),
              headers = Headers().apply { set("Content-Type", "application/json") },
            ),
          )
          if (registrationResponse.ok) {
            registering = false
            newPasskeyName = ""
            registrationError = null
            loadPasskeys()
          } else {
            registrationError = "Erreur ${registrationResponse.status} lors de l’enregistrement ☹️."
          }
        }
      }

      input {
        type = InputType.text
        value = newPasskeyName
        onChange = { event -> newPasskeyName = event.target.value }
        placeholder = "Nom de la clé"
        required = true
      }
      button {
        type = ButtonType.submit
        +"Confirmer"
      }
      button {
        type = ButtonType.button
        onClick = { _ ->
          registering = false
          newPasskeyName = ""
          registrationError = null
        }
        +"Annuler"
      }
    }

    registrationError?.let { message ->
      p { +message }
    }
  }
}
