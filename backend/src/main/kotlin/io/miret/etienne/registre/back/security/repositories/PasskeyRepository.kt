package io.miret.etienne.registre.back.security.repositories

import io.miret.etienne.registre.back.security.model.Passkey
import kotlinx.coroutines.flow.Flow
import org.springframework.data.mongodb.repository.Query
import org.springframework.data.mongodb.repository.Update
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import java.time.Instant

interface PasskeyRepository : CoroutineCrudRepository<Passkey, String> {

  fun findAllByUserId(userId: String): Flow<Passkey>

  /**
   * Insert a new [Passkey] to the database.
   *
   * @throws org.springframework.dao.DuplicateKeyException in case a passkey
   * with the same ID already exists.
   */
  suspend fun insert(passkey: Passkey)

  /**
   * Record a successful authentication with the [Passkey] [id]: set its
   * sign count to [signCount] and its last use to [lastUsedAt].
   *
   * The update is only applied if the passkey still exists and its stored
   * sign count is lower than [signCount], or is zero (authenticators that do
   * not implement a counter always send zero). This matches WebAuthn §7.2,
   * where a sign count lower than or equal to the stored one is a signal of a
   * cloned authenticator, but checks it against the current value in the
   * database rather than a possibly stale copy. The passkey is never
   * recreated if it was deleted.
   *
   * @return the number of updated passkeys: 1 on success, 0 if the passkey
   * was deleted or a concurrent authentication already stored a sign count at
   * least as high as [signCount].
   */
  @Query("{ _id: ?0, \$or: [ { signCount: { \$lt: ?1 } }, { signCount: 0 } ] }")
  @Update("{ \$set: { signCount: ?1, lastUsedAt: ?2 } }")
  suspend fun recordUse(id: String, signCount: Long, lastUsedAt: Instant): Long

}
