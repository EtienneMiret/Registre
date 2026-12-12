package io.miret.etienne.registre.back.security.services

import com.webauthn4j.async.WebAuthnAsyncManager
import com.webauthn4j.converter.util.ObjectConverter
import com.webauthn4j.data.*
import com.webauthn4j.data.attestation.AttestationObject
import com.webauthn4j.data.attestation.authenticator.AAGUID.ZERO
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData.BIT_BE
import com.webauthn4j.data.attestation.authenticator.RSACOSEKey
import com.webauthn4j.data.attestation.statement.AttestationStatement
import com.webauthn4j.data.extension.authenticator.RegistrationExtensionAuthenticatorOutput
import com.webauthn4j.util.Base64UrlUtil
import com.webauthn4j.util.Base64UrlUtil.decode
import com.webauthn4j.verifier.exception.BadAttestationStatementException
import com.webauthn4j.verifier.exception.BadSignatureException
import io.miret.etienne.registre.back.config.RegistreConfig
import io.miret.etienne.registre.back.config.WebAuthnConfig
import io.miret.etienne.registre.back.security.exceptions.ChallengeDeniedException
import io.miret.etienne.registre.back.security.exceptions.InvalidClientData
import io.miret.etienne.registre.back.security.model.Passkey
import io.miret.etienne.registre.back.security.model.UsedPasskeyChallenge
import io.miret.etienne.registre.back.security.model.User
import io.miret.etienne.registre.back.security.repositories.PasskeyRepository
import io.miret.etienne.registre.back.security.repositories.UsedPasskeyChallengeRepository
import io.miret.etienne.registre.back.security.repositories.UserRepository
import io.miret.etienne.registre.common.passkey.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.lenient
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.*
import org.springframework.dao.DuplicateKeyException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.cbor.CBORMapper
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture
import io.miret.etienne.registre.common.User as ApiUser

@ExtendWith(MockitoExtension::class)
class PasskeyServiceTest {

  private lateinit var service: PasskeyService

  @Mock private lateinit var webAuthnAsyncManager: WebAuthnAsyncManager
  @Mock private lateinit var objectConverter: ObjectConverter
  @Mock private lateinit var usedChallengeRepository: UsedPasskeyChallengeRepository
  @Mock private lateinit var challengeSigner: ChallengeSigner
  @Mock private lateinit var passkeyRepository: PasskeyRepository
  @Mock private lateinit var userRepository: UserRepository
  @Mock private lateinit var clock: Clock

  private val now = Instant.parse("2026-01-03T14:00:00.00Z")

  private val config = RegistreConfig(
    mongoConnectionString = "mongodb://localhost",
    webauthn = WebAuthnConfig(
      rpId = "example.com",
      rpName = "Example",
      origin = "https://example.com",
    ),
  )

  @BeforeEach
  fun setUp() {
    service = PasskeyService(
      webAuthnAsyncManager,
      objectConverter,
      usedChallengeRepository,
      challengeSigner,
      passkeyRepository,
      userRepository,
      clock,
      config,
    )
  }

  /**
   * Builds a base64url-encoded clientDataJSON whose `challenge` field
   * matches [challengeBase64].
   */
  private fun clientDataJson(challengeBase64: String): String {
    val json = """{"challenge":"$challengeBase64"}"""
    return Base64UrlUtil.encodeToString(json.toByteArray(Charsets.UTF_8))
  }

  @Nested
  inner class GenerateRegistrationChallenge {

    private val user = User("user-1", "Alice", admin = false)

    @BeforeEach
    fun stubPasskeys() {
      whenever(passkeyRepository.findAllByUserId("user-1"))
        .thenReturn(flowOf(passkey("cred-1"), passkey("cred-2")))
    }

    @Test
    fun `should return options with a challenge signed for the user`() {
      val expectedChallenge = byteArrayOf(0, 1, 2, 3, 9, 8, 7, 6)
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.sign("registration:user-1", now.plus(5, ChronoUnit.MINUTES)))
          .thenReturn(expectedChallenge)
      }

      val options = runBlocking {
        service.generateRegistrationChallenge(user)
      }

      val challenge = Base64UrlUtil.decode(options.challenge)
      assertThat(challenge).isEqualTo(expectedChallenge)
      assertThat(options.rp).isEqualTo(RpInfo("example.com", "Example"))
      assertThat(options.user).isEqualTo(ApiUser("user-1", "Alice"))
      assertThat(options.attestation).isEqualTo("none")
      assertThat(options.authenticatorSelection.userVerification)
        .isEqualTo(UserVerification.REQUIRED)
      assertThat(options.excludeCredentials).containsExactly(
        CredentialDescriptor("public-key", "cred-1", emptySet()),
        CredentialDescriptor("public-key", "cred-2", emptySet()),
      )
    }

    private fun passkey(id: String) = Passkey(
      id = id,
      userId = "user-1",
      name = "Passkey $id",
      attestedCredentialDataCbor = byteArrayOf(),
      signCount = 0,
      backupEligible = false,
      createdAt = now.minusSeconds(78000),
      lastUsedAt = null,
    )

  }

  @Nested
  inner class GenerateAuthenticationChallenge {

    @Test
    fun `should return options with a signed challenge`() {
      val expectedChallenge = byteArrayOf(1, 2, 3, 4, 9, 8, 7, 6)
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.sign("authentication", now.plus(5, ChronoUnit.MINUTES)))
          .thenReturn(expectedChallenge)
      }

      val options = runBlocking {
        service.generateAuthenticationChallenge()
      }

      val challenge = Base64UrlUtil.decode(options.challenge)
      assertThat(challenge).isEqualTo(expectedChallenge)
      assertThat(options.rpId).isEqualTo("example.com")
      assertThat(options.allowCredentials).isEmpty()
      assertThat(options.userVerification).isEqualTo(UserVerification.REQUIRED)
    }

    @Test
    fun `should return a different challenge each time`() {
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.sign("authentication", now.plus(5, ChronoUnit.MINUTES)))
          .thenReturn(byteArrayOf(0), byteArrayOf(1))
      }

      val challenges = runBlocking {
        (1..2).map { service.generateAuthenticationChallenge().challenge }
      }

      assertThat(challenges[0]).isNotEqualTo(challenges[1])
    }
  }

  @Nested
  inner class CompleteRegistration {

    @Mock private lateinit var cborMapper: CBORMapper

    private val user = User("user-1", "Alice", admin = false)
    private val challengeId = byteArrayOf(4, 5, 6)
    private val credentialId = byteArrayOf(10, 20, 30)
    private val attestedCredDataCbor = byteArrayOf(10, 11, 12, 13)

    private fun request(
      challenge: String = Base64UrlUtil.encodeToString(challengeId),
      clientDataJson: String = clientDataJson(challenge),
      attestationObject: String = "",
    ) = RegistrationDtoRequest(
      name = "My passkey",
      response = RegistrationResponseData(
        clientDataJSON = clientDataJson,
        attestationObject = attestationObject,
      ),
    )

    @BeforeEach
    fun setup() {
      lenient().`when`(objectConverter.jsonMapper).thenReturn(JsonMapper())
    }

    @Test
    fun `should throw when clientDataJSON is not valid base64`() {
      val request = request(clientDataJson = "!!!!")

      assertInvalidChallenge(request, "Invalid base64 in clientDataJSON.")
    }

    @Test
    fun `should throw when attestationObject is not valid base64`() {
      val request = request(attestationObject = "!!!")

      assertInvalidChallenge(request, "Invalid base64 in attestationObject.")
    }

    @Test
    fun `should throw when clientDataJSON is not valid JSON`() {
      val request = request(clientDataJson = Base64UrlUtil.encodeToString(byteArrayOf(4, 5, 6)))

      assertInvalidChallenge(request, "Invalid JSON in clientDataJSON.")
    }

    @Test
    fun `should throw when clientDataJSON is lacking challenge`() {
      val request = request(clientDataJson = Base64UrlUtil.encodeToString("""
        {
          "foo": 123
        }
      """.toByteArray(Charsets.UTF_8)))

      assertInvalidChallenge(request, "Missing challenge in clientDataJSON.")
    }

    @Test
    fun `should throw when challenge signature verification fails`() {
      runBlocking {
        whenever(challengeSigner.verify("registration:user-1", challengeId))
          .thenThrow(InvalidClientData("Some message."))
      }
      val request = request()

      assertInvalidChallenge(request, "Some message.")
    }

    @Test
    fun `should throw when challenge was already used`() {
      stubSuccessfulVerification()
      runBlocking {
        whenever(usedChallengeRepository.insert(any()))
          .thenThrow(DuplicateKeyException("duplicate"))
      }

      assertThatThrownBy {
        runBlocking { service.completeRegistration(user, request()) }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Challenge already used.")

      verifyNoInteractions(passkeyRepository)
    }

    @Test
    fun `should throw when challenge is expired`() {
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.verify("registration:user-1", challengeId))
          .thenReturn(now)
      }

      assertThatThrownBy {
        runBlocking { service.completeRegistration(user, request()) }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Challenge expired.")

      verifyNoInteractions(webAuthnAsyncManager, passkeyRepository, usedChallengeRepository)
    }

    @Test
    fun `should throw when response is invalid`() {
      val exception = BadAttestationStatementException("bad attestation")
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.verify("registration:user-1", challengeId))
          .thenReturn(now.plusSeconds(60))
        whenever(webAuthnAsyncManager.verify(any<RegistrationRequest>(), any<RegistrationParameters>()))
          .thenReturn(CompletableFuture.failedFuture(exception))
      }

      assertThatThrownBy {
        runBlocking { service.completeRegistration(user, request()) }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Cannot verify registration.")
        .hasCause(exception)

      verifyNoInteractions(passkeyRepository, usedChallengeRepository)
    }

    @Test
    fun `should throw when credential is already registered`() {
      stubSuccessfulVerification()
      val exception = DuplicateKeyException("duplicate")
      runBlocking {
        whenever(passkeyRepository.insert(any())).thenThrow(exception)
      }

      assertThatThrownBy {
        runBlocking { service.completeRegistration(user, request()) }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Passkey already registered.")
        .hasCause(exception)
    }

    @Test
    fun `should save challenge and credential on success`() {
      stubSuccessfulVerification()

      runBlocking { service.completeRegistration(user, request()) }

      runBlocking {
        verify(usedChallengeRepository).insert(
          UsedPasskeyChallenge(
            Base64UrlUtil.encodeToString(challengeId),
            now.plusSeconds(360),
          )
        )
      }
      val saved = runBlocking {
        argumentCaptor<Passkey> {
          verify(passkeyRepository).insert(capture())
        }.firstValue
      }
      assertThat(saved.id).isEqualTo(Base64UrlUtil.encodeToString(credentialId))
      assertThat(saved.userId).isEqualTo(user.id)
      assertThat(saved.name).isEqualTo("My passkey")
      assertThat(saved.attestedCredentialDataCbor).isEqualTo(attestedCredDataCbor)
      assertThat(saved.signCount).isEqualTo(1L)
      assertThat(saved.backupEligible).isTrue()
      assertThat(saved.createdAt).isEqualTo(now)
      assertThat(saved.lastUsedAt).isNull()
    }

    private fun stubSuccessfulVerification() {
      val attestedCredentialData = AttestedCredentialData(
        ZERO,
        credentialId,
        RSACOSEKey(null, null, null, null, null),
      )
      val authenticatorData = AuthenticatorData<RegistrationExtensionAuthenticatorOutput>(
        ByteArray(32),
        BIT_BE,
        1L,
        attestedCredentialData,
      )
      val attestationObject = AttestationObject(authenticatorData, mock<AttestationStatement>())
      val registrationData = RegistrationData(attestationObject, null, null, null, null, null)
      runBlocking {
        whenever(clock.instant()).thenReturn(now)
        whenever(challengeSigner.verify("registration:user-1", challengeId))
          .thenReturn(now.plusSeconds(60))
        whenever(webAuthnAsyncManager.verify(any<RegistrationRequest>(), any<RegistrationParameters>()))
          .thenReturn(completedFuture(registrationData))
        lenient().whenever(objectConverter.cborMapper).thenReturn(cborMapper)
        lenient().whenever(cborMapper.writeValueAsBytes(attestedCredentialData))
          .thenReturn(attestedCredDataCbor)
      }
    }

    private fun assertInvalidChallenge(request: RegistrationDtoRequest, message: String) {
      assertThatThrownBy {
        runBlocking { service.completeRegistration(user, request) }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage(message)

      verifyNoInteractions(webAuthnAsyncManager, passkeyRepository)
    }
  }

  @Nested
  inner class CompleteAuthentication {

    @Mock private lateinit var cborMapper: CBORMapper

    private val credentialId =
      Base64UrlUtil.encodeToString(byteArrayOf(1, 2, 3))
    private val expiresAt = now.plusSeconds(60)
    private val challenge = byteArrayOf(7, 8, 9)
    private val base64Challenge = Base64UrlUtil.encodeToString(challenge)
    private val storedCredential = Passkey(
      id = credentialId,
      userId = "user-1",
      name = "My passkey",
      attestedCredentialDataCbor = byteArrayOf(),
      signCount = 0,
      backupEligible = false,
      createdAt = now.minusSeconds(78000),
      lastUsedAt = null,
    )

    private fun request(
      clientDataJson: String = clientDataJson(base64Challenge),
      authenticatorData: String = "",
      signature: String = "",
      userHandle: String? = Base64UrlUtil.encodeToString("user-1".toByteArray()),
    ) = AuthenticationDtoRequest(
      id = credentialId,
      response = AuthenticationResponseData(
        clientDataJSON = clientDataJson,
        authenticatorData = authenticatorData,
        signature = signature,
        userHandle = userHandle,
      ),
    )

    @BeforeEach
    fun setUp() {
      runBlocking {
        lenient().whenever(objectConverter.jsonMapper)
          .thenReturn(JsonMapper())
        lenient().whenever(passkeyRepository.findById(credentialId))
          .thenReturn(storedCredential)
        lenient().whenever(challengeSigner.verify("authentication", challenge))
          .thenReturn(expiresAt)
        lenient().whenever(clock.instant()).thenReturn(now)
      }
    }

    @Test
    fun `should throw when clientDataJSON is not valid base64`() {
      assertInvalidBase64(request(clientDataJson = "not base64!"), "clientDataJSON")
    }

    @Test
    fun `should throw when authenticatorData is not valid base64`() {
      assertInvalidBase64(request(authenticatorData = "!!!"), "authenticatorData")
    }

    @Test
    fun `should throw when signature is not valid base64`() {
      assertInvalidBase64(request(signature = "!!!"), "signature")
    }

    @Test
    fun `should throw when userHandle is not valid base64`() {
      assertInvalidBase64(request(userHandle = "!!!"), "userHandle")
    }

    @Test
    fun `should throw when userHandle is missing`() {
      val request = request(userHandle = null)

      assertThatThrownBy {
        runBlocking {
          service.completeAuthentication(request)
        }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Missing user handle.")
    }

    @Test
    fun `should throw when clientDataJSON is not valid JSON`() {
      assertInvalidClientData(encode("{not json"), "Invalid JSON in clientDataJSON.")
    }

    @Test
    fun `should throw when clientDataJSON is not a JSON object`() {
      assertInvalidClientData(encode("[1, 2]"), "Invalid JSON in clientDataJSON.")
    }

    @Test
    fun `should throw when clientDataJSON is null`() {
      assertInvalidClientData(encode("null"), "Missing challenge in clientDataJSON.")
    }

    @Test
    fun `should throw when challenge is missing`() {
      assertInvalidClientData(encode("{}"), "Missing challenge in clientDataJSON.")
    }

    @Test
    fun `should throw when challenge is not a string`() {
      assertInvalidClientData(
        encode("""{"challenge":42}"""),
        "Missing challenge in clientDataJSON.",
      )
    }

    @Test
    fun `should throw when credential is not found`() {
      runBlocking {
        whenever(passkeyRepository.findById(credentialId)).thenReturn(null)
      }

      assertThatThrownBy {
        runBlocking {
          service.completeAuthentication(request())
        }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("No such passkey: $credentialId.")
    }

    @Test
    fun `should throw when userHandle does not match passkey owner`() {
      val userHandle = Base64UrlUtil.encodeToString("user-2".toByteArray())
      val request = request(userHandle = userHandle)

      assertThatThrownBy {
        runBlocking {
          service.completeAuthentication(request)
        }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("User handle does not match passkey owner.")
    }

    @Test
    fun `should throw when challenge signature verification fails`() {
      runBlocking {
        whenever(challengeSigner.verify("authentication", challenge))
          .thenThrow(InvalidClientData("Some message."))
      }

      assertThatThrownBy {
        runBlocking {
          service.completeAuthentication(request())
        }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Some message.")
    }

    @Test
    fun `should throw when challenge is expired`() {
      runBlocking {
        whenever(challengeSigner.verify("authentication", challenge))
          .thenReturn(now)
      }

      assertThatThrownBy {
        runBlocking {
          service.completeAuthentication(request())
        }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Challenge expired.")

      verifyNoInteractions(webAuthnAsyncManager, usedChallengeRepository)
    }

    @Test
    fun `should throw when challenge was already used`() {
      stubSuccessfulVerification()
      runBlocking {
        whenever(usedChallengeRepository.insert(any()))
          .thenThrow(DuplicateKeyException("duplicate"))
      }

      assertThatThrownBy {
        runBlocking { service.completeAuthentication(request()) }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Challenge already used.")

      runBlocking {
        verify(passkeyRepository, never()).recordUse(any(), any(), any())
      }
      verifyNoInteractions(userRepository)
    }

    @Test
    fun `should throw when response fails verification`() {
      val exception = BadSignatureException("bad signature")
      stubStoredCredentialData()
      whenever(webAuthnAsyncManager.verify(any<AuthenticationRequest>(), any<AuthenticationParameters>()))
        .thenReturn(CompletableFuture.failedFuture(exception))

      assertThatThrownBy {
        runBlocking { service.completeAuthentication(request()) }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Passkey verification failed.")
        .hasCause(exception)

      runBlocking {
        verify(passkeyRepository, never()).recordUse(any(), any(), any())
      }
      verifyNoInteractions(userRepository, usedChallengeRepository)
    }

    @Test
    fun `should return authenticated user on success`() {
      val user = User("user-1", "Alice", admin = false)
      stubSuccessfulVerification()
      runBlocking {
        whenever(userRepository.findById("user-1")).thenReturn(user)
      }

      runBlocking {
        whenever(passkeyRepository.recordUse(credentialId, 42L, now))
          .thenReturn(1L)
      }

      val result = runBlocking { service.completeAuthentication(request()) }

      assertThat(result).isEqualTo(user)
      runBlocking {
        verify(usedChallengeRepository).insert(
          UsedPasskeyChallenge(
            base64Challenge,
            expiresAt.plusSeconds(300),
          )
        )
      }
      runBlocking {
        verify(passkeyRepository).recordUse(credentialId, 42L, now)
      }
    }

    @Test
    fun `should throw when passkey use cannot be recorded`() {
      stubSuccessfulVerification()
      runBlocking {
        whenever(passkeyRepository.recordUse(credentialId, 42L, now))
          .thenReturn(0L)
      }

      assertThatThrownBy {
        runBlocking { service.completeAuthentication(request()) }
      }.isInstanceOf(ChallengeDeniedException::class.java)
        .hasMessage("Passkey verification failed.")

      verifyNoInteractions(userRepository)
    }

    private fun stubSuccessfulVerification() {
      stubStoredCredentialData()
      whenever(webAuthnAsyncManager.verify(any<AuthenticationRequest>(), any<AuthenticationParameters>()))
        .thenReturn(
          completedFuture(
            AuthenticationData(
              null,
              null,
              AuthenticatorData(ByteArray(32), 0, 42L),
              null,
              null,
              null,
              null,
              null,
            )
          )
        )
    }

    private fun stubStoredCredentialData() {
      val attestedCredentialData = AttestedCredentialData(
        ZERO,
        decode(credentialId),
        RSACOSEKey(null, null, null, null, null),
      )
      whenever(objectConverter.cborMapper).thenReturn(cborMapper)
      whenever(
        cborMapper.readValue(
          any<ByteArray>(),
          eq<Class<AttestedCredentialData>>(AttestedCredentialData::class.java)
        )
      )
        .thenReturn(attestedCredentialData)
    }

    private fun encode(json: String) =
      Base64UrlUtil.encodeToString(json.toByteArray(Charsets.UTF_8))

    private fun assertInvalidClientData(clientDataJson: String, message: String) {
      assertThatThrownBy {
        runBlocking { service.completeAuthentication(request(clientDataJson = clientDataJson)) }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage(message)
    }

    private fun assertInvalidBase64(request: AuthenticationDtoRequest, field: String) {
      assertThatThrownBy {
        runBlocking { service.completeAuthentication(request) }
      }.isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Invalid base64 in $field.")
    }

  }

}
