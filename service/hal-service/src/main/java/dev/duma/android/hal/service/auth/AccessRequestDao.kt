package dev.duma.android.hal.service.auth

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccessRequestDao {
    @Insert
    suspend fun insert(entity: AccessRequestEntity): Long

    /** Newest first. */
    @Query("SELECT * FROM access_requests ORDER BY requestedAt DESC, id DESC")
    fun observeAll(): Flow<List<AccessRequestEntity>>

    @Query("SELECT * FROM access_requests ORDER BY requestedAt DESC, id DESC")
    suspend fun getAll(): List<AccessRequestEntity>

    /** The [limit] newest requests (the home-screen widget's "Recent requests"). */
    @Query("SELECT * FROM access_requests ORDER BY requestedAt DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<AccessRequestEntity>

    /** Requests nobody could see since [since] (Overview's "not shown" attention row). */
    @Query("SELECT COUNT(*) FROM access_requests WHERE decision = 'NotShown' AND requestedAt >= :since")
    fun observeNotShownSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM access_requests WHERE decision = 'NotShown' AND requestedAt >= :since")
    suspend fun countNotShownSince(since: Long): Int

    @Query("DELETE FROM access_requests WHERE requestedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query(
        """DELETE FROM access_requests WHERE id NOT IN
           (SELECT id FROM access_requests ORDER BY requestedAt DESC, id DESC LIMIT :keep)"""
    )
    suspend fun trimTo(keep: Int)
}
