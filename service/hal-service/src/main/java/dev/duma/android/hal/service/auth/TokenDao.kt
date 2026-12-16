package dev.duma.android.hal.service.auth

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for token storage operations. Provides queries for token lookup,
 * creation, deletion, and cleanup of expired tokens.
 */
@Dao
abstract class TokenDao {
    @Query("SELECT * FROM tokens WHERE token = :token LIMIT 1")
    abstract suspend fun getByToken(token: String): TokenEntity?

    @Query("SELECT * FROM tokens")
    abstract suspend fun getAll(): List<TokenEntity>

    /** Every stored token, newest grant first, re-emitted whenever the table changes. */
    @Query("SELECT * FROM tokens ORDER BY grantedAt DESC, id DESC")
    abstract fun observeAll(): Flow<List<TokenEntity>>

    @Insert
    abstract suspend fun insert(entity: TokenEntity): Long

    @Query("DELETE FROM tokens WHERE token = :token")
    abstract suspend fun deleteByToken(token: String)

    @Query("DELETE FROM tokens WHERE clientId = :clientId")
    abstract suspend fun deleteByClientId(clientId: String)

    @Query("SELECT token FROM tokens WHERE clientId = :clientId")
    abstract suspend fun tokensOfClient(clientId: String): List<String>

    /**
     * Deletes every token of [clientId] and returns exactly the ones deleted. Read and delete share one
     * transaction, so a token created in between is neither deleted unnoticed nor reported unrevoked.
     */
    @Transaction
    open suspend fun deleteAllOfClient(clientId: String): List<String> {
        val tokens = tokensOfClient(clientId)
        deleteByClientId(clientId)
        return tokens
    }

    @Query("DELETE FROM tokens WHERE expiresAt IS NOT NULL AND expiresAt < :now")
    abstract suspend fun deleteExpired(now: Long)

    @Query("UPDATE tokens SET expiresAt = :expiresAt WHERE token = :token")
    abstract suspend fun updateExpiry(token: String, expiresAt: Long)

    @Query("""
        SELECT * FROM tokens
        WHERE clientId = :clientId
        AND grantedBy = :grantedBy
        AND (boundPackageName IS :boundPackageName)
        AND (boundCertHash IS :boundCertHash)
        AND (boundOrigin IS :boundOrigin)
        AND (expiresAt IS NULL OR expiresAt > :now)
    """)
    abstract suspend fun findCandidateTokens(
        clientId: String,
        grantedBy: String,
        boundPackageName: String?,
        boundCertHash: String?,
        boundOrigin: String?,
        now: Long
    ): List<TokenEntity>
}
