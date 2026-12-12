package io.miret.etienne.registre.back.security.repositories

import io.miret.etienne.registre.back.security.model.Passkey
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.ReactiveMongoDatabaseFactory
import reactor.core.publisher.Mono
import java.time.Instant

@SpringBootTest
class PasskeyRepositoryTest {

  @AfterEach
  fun clearDatabase(
    @Autowired factory: ReactiveMongoDatabaseFactory,
  ) {
    runBlocking {
      val db = factory.mongoDatabase.awaitSingle()
      Mono.from(db.drop())
        .awaitSingleOrNull()
    }
  }

  @Test
  fun `insert should insert a passkey`(
    @Autowired repository: PasskeyRepository,
  ) {
    val passkey = Passkey(
      id = "123",
      userId = "root",
      name = "YubiKey",
      attestedCredentialDataCbor = byteArrayOf(),
      signCount = 0,
      backupEligible = false,
      createdAt = Instant.parse("2026-10-25T19:25:46Z"),
      lastUsedAt = null,
    )

    runBlocking {
      repository.insert(passkey)
    }

    val found = runBlocking {
      repository.existsById(passkey.id)
    }
    assertThat(found).isTrue()
  }

  @Test
  fun `insert should not insert a passkey when it already exist`(
    @Autowired repository: PasskeyRepository,
  ) {
    val existingPasskey = Passkey(
      id = "123",
      userId = "root",
      name = "YubiKey",
      attestedCredentialDataCbor = byteArrayOf(),
      signCount = 0,
      backupEligible = false,
      createdAt = Instant.parse("2026-10-25T19:25:46Z"),
      lastUsedAt = null,
    )
    val newPasskey = existingPasskey.copy(userId = "me")
    runBlocking {
      repository.save(existingPasskey)
    }

    assertThatThrownBy { runBlocking { repository.insert(newPasskey) } }
      .isInstanceOf(DuplicateKeyException::class.java)
  }

  private val storedPasskey = Passkey(
    id = "123",
    userId = "root",
    name = "YubiKey",
    attestedCredentialDataCbor = byteArrayOf(1, 2, 3),
    signCount = 4,
    backupEligible = false,
    createdAt = Instant.parse("2026-10-25T19:25:46Z"),
    lastUsedAt = null,
  )
  private val now = Instant.parse("2026-12-12T10:00:00Z")

  @Test
  fun `recordUse should update sign count and last use when count increases`(
    @Autowired repository: PasskeyRepository,
  ) {
    runBlocking { repository.save(storedPasskey) }

    val updated = runBlocking { repository.recordUse(storedPasskey.id, 5, now) }

    assertThat(updated).isEqualTo(1L)
    val found = runBlocking { repository.findById(storedPasskey.id) }
    assertThat(found).isEqualTo(storedPasskey.copy(signCount = 5, lastUsedAt = now))
  }

  @Test
  fun `recordUse should not update when stored count is equal`(
    @Autowired repository: PasskeyRepository,
  ) {
    runBlocking { repository.save(storedPasskey) }

    val updated = runBlocking { repository.recordUse(storedPasskey.id, 4, now) }

    assertThat(updated).isEqualTo(0L)
    val found = runBlocking { repository.findById(storedPasskey.id) }
    assertThat(found).isEqualTo(storedPasskey)
  }

  @Test
  fun `recordUse should not lower the sign count`(
    @Autowired repository: PasskeyRepository,
  ) {
    runBlocking { repository.save(storedPasskey) }

    val updated = runBlocking { repository.recordUse(storedPasskey.id, 3, now) }

    assertThat(updated).isEqualTo(0L)
    val found = runBlocking { repository.findById(storedPasskey.id) }
    assertThat(found).isEqualTo(storedPasskey)
  }

  @Test
  fun `recordUse should update last use when authenticator has no counter`(
    @Autowired repository: PasskeyRepository,
  ) {
    val counterless = storedPasskey.copy(signCount = 0)
    runBlocking { repository.save(counterless) }

    val updated = runBlocking { repository.recordUse(counterless.id, 0, now) }

    assertThat(updated).isEqualTo(1L)
    val found = runBlocking { repository.findById(counterless.id) }
    assertThat(found).isEqualTo(counterless.copy(lastUsedAt = now))
  }

  @Test
  fun `recordUse should not recreate a deleted passkey`(
    @Autowired repository: PasskeyRepository,
  ) {
    val updated = runBlocking { repository.recordUse(storedPasskey.id, 5, now) }

    assertThat(updated).isEqualTo(0L)
    val found = runBlocking { repository.existsById(storedPasskey.id) }
    assertThat(found).isFalse()
  }

}
