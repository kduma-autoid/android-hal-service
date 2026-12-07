package dev.duma.android.hal.service.auth

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for token storage operations. Provides queries for token lookup,
 * creation, deletion, and cleanup of expired tokens.
 */
@Dao
interface TokenDao {
    @Query("SELECT * FROM tokens WHERE token = :token LIMIT 1")
    suspend fun getByToken(token: String): TokenEntity?

    @Query("SELECT * FROM tokens")
    suspend fun getAll(): List<TokenEntity>

    /** Every stored token, newest grant first, re-emitted whenever the table changes. */
    @Query("SELECT * FROM tokens ORDER BY grantedAt DESC, id DESC")
    fun observeAll(): Flow<List<TokenEntity>>

    @Insert
    suspend fun insert(entity: TokenEntity): Long

    @Query("DELETE FROM tokens WHERE token = :token")
    suspend fun deleteByToken(token: String)

    @Query("DELETE FROM tokens WHERE clientId = :clientId")
    suspend fun deleteByClientId(clientId: String)

    @Query("DELETE FROM tokens WHERE expiresAt IS NOT NULL AND expiresAt < :now")
    suspend fun deleteExpired(now: Long)

    @Query("UPDATE tokens SET expiresAt = :expiresAt WHERE token = :token")
    suspend fun updateExpiry(token: String, expiresAt: Long)

    @Query("""
        SELECT * FROM tokens
        WHERE clientId = :clientId
        AND grantedBy = :grantedBy
        AND (boundPackageName IS :boundPackageName)
        AND (boundCertHash IS :boundCertHash)
        AND (boundOrigin IS :boundOrigin)
        AND (expiresAt IS NULL OR expiresAt > :now)
    """)
    suspend fun findCandidateTokens(
        clientId: String,
        grantedBy: String,
        boundPackageName: String?,
        boundCertHash: String?,
        boundOrigin: String?,
        now: Long
    ): List<TokenEntity>
}
