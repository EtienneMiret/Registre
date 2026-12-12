package io.miret.etienne.registre.back.security.services

import io.miret.etienne.registre.back.parameters.model.Parameter
import io.miret.etienne.registre.back.parameters.repositories.ParameterRepository
import io.miret.etienne.registre.back.security.exceptions.InvalidClientData
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.Mockito.lenient
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.*
import org.springframework.dao.DuplicateKeyException
import java.time.Instant
import java.util.*

@ExtendWith(MockitoExtension::class)
class ChallengeSignerTest {

  private val purpose = "registration:user-1"
  private val expiresAt = Instant.parse("2026-01-03T14:05:00Z")
  private val key = Parameter(
    ChallengeSigner.KEY_PARAMETER,
    Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() }),
  )
  private val otherKey = Parameter(
    ChallengeSigner.KEY_PARAMETER,
    Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() }),
  )

  @Mock
  private lateinit var parameterRepository: ParameterRepository

  @InjectMocks
  private lateinit var signer: ChallengeSigner

  @Nested
  inner class WithStoredKey {

    @BeforeEach
    fun setUp() {
      runBlocking {
        lenient().whenever(parameterRepository.findById(ChallengeSigner.KEY_PARAMETER))
          .thenReturn(key)
      }
    }

    @Test
    fun `should verify its own challenges`() {
      val result = runBlocking { signer.verify(purpose, signer.sign(purpose, expiresAt)) }

      assertThat(result).isEqualTo(expiresAt)
    }

    @Test
    fun `should issue different challenges`() {
      val challenges = runBlocking { (1..2).map { signer.sign(purpose, expiresAt) } }

      assertThat(challenges[0]).isNotEqualTo(challenges[1])
    }

    @Test
    fun `should reject a tampered challenge`() {
      val challenge = runBlocking { signer.sign(purpose, expiresAt) }

      // Every byte is covered by the signature, including the expiry date.
      for (i in challenge.indices) {
        val tampered = challenge.copyOf()
        tampered[i]++

        assertInvalidChallenge(purpose, tampered)
      }
    }

    @Test
    fun `should reject a challenge of the wrong size`() {
      val challenge = runBlocking { signer.sign(purpose, expiresAt) }

      assertInvalidChallenge(purpose, challenge.copyOf(challenge.size + 1))
      assertInvalidChallenge(purpose, challenge.copyOf(challenge.size - 1))
    }

    @Test
    fun `should reject empty challenge`() {
      assertInvalidChallenge(purpose, ByteArray(0))
    }

    @Test
    fun `should reject a challenge issued for another purpose`() {
      val challenge = runBlocking { signer.sign(purpose, expiresAt) }

      assertInvalidChallenge("registration:user-2", challenge)
      assertInvalidChallenge("authentication", challenge)
      assertInvalidChallenge("", challenge)
    }

    @Test
    fun `should reject a challenge signed with another key`() {
      val otherRepository = mock<ParameterRepository> {
        on { findById(ChallengeSigner.KEY_PARAMETER) } doReturn otherKey
      }
      val challenge = runBlocking { ChallengeSigner(otherRepository).sign(purpose, expiresAt) }

      assertInvalidChallenge(purpose, challenge)
    }

    @Test
    fun `should load the key only once`() {
      runBlocking {
        signer.sign(purpose, expiresAt)
        signer.sign(purpose, expiresAt)
      }

      runBlocking {
        verify(parameterRepository, times(1)).findById(ChallengeSigner.KEY_PARAMETER)
        verify(parameterRepository, never()).insert(any())
      }
    }

    private fun assertInvalidChallenge(purpose: String, challenge: ByteArray) {
      assertThatThrownBy { runBlocking { signer.verify(purpose, challenge) } }
        .isInstanceOf(InvalidClientData::class.java)
        .hasMessage("Invalid challenge.")
    }

  }

  @Nested
  inner class WithoutStoredKey {

    @Test
    fun `should create and store a key`() {
      runBlocking {
        whenever(parameterRepository.findById(ChallengeSigner.KEY_PARAMETER)).thenReturn(null)
      }

      val challenge = runBlocking { signer.sign(purpose, expiresAt) }

      val stored = runBlocking {
        argumentCaptor<Parameter> {
          verify(parameterRepository).insert(capture())
        }.firstValue
      }
      assertThat(stored.key).isEqualTo(ChallengeSigner.KEY_PARAMETER)
      assertThat(Base64.getDecoder().decode(stored.value)).hasSize(32)
      // A signer reading the stored key accepts the challenge.
      val otherRepository = mock<ParameterRepository> {
        on { findById(ChallengeSigner.KEY_PARAMETER) } doReturn stored
      }
      assertThat(runBlocking { ChallengeSigner(otherRepository).verify(purpose, challenge) })
        .isEqualTo(expiresAt)
    }

    @Test
    fun `should use the key created concurrently by another instance`() {
      runBlocking {
        whenever(parameterRepository.findById(ChallengeSigner.KEY_PARAMETER))
          .thenReturn(null, key)
        whenever(parameterRepository.insert(any()))
          .thenThrow(DuplicateKeyException("duplicate"))
      }
      val otherRepository = mock<ParameterRepository> {
        on { findById(ChallengeSigner.KEY_PARAMETER) } doReturn key
      }

      val challenge = runBlocking { signer.sign(purpose, expiresAt) }

      assertThat(runBlocking { ChallengeSigner(otherRepository).verify(purpose, challenge) })
        .isEqualTo(expiresAt)
    }

  }

}
