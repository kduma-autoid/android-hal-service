package dev.duma.android.hal.service.ui.access

import android.content.Context
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.auth.TokenInvalidations
import kotlinx.coroutines.flow.Flow

/**
 * What the Access screens read and write. [AndroidAccessBackend] is the real one (Room); view-model tests inject a fake. Writes throw when they fail.
 */
interface AccessBackend {
    /** Every stored token (expired ones included), re-emitted on change. */
    fun tokens(): Flow<List<TokenEntity>>

    /** The access request log, re-emitted on change. */
    fun requests(): Flow<List<AccessRequestEntity>>

    /** Revokes the token with database id [id] (what the old dashboard did: delete it by its value). */
    suspend fun revoke(id: Long)
}

class AndroidAccessBackend(context: Context) : AccessBackend {
    private val app = context.applicationContext
    private val db get() = TokenDatabase.get(app)

    override fun tokens() = db.tokenDao().observeAll()

    override fun requests() = db.accessRequestDao().observeAll()

    override suspend fun revoke(id: Long) {
        val dao = db.tokenDao()
        dao.getAll().firstOrNull { it.id == id }?.let {
            dao.deleteByToken(it.token)
            // Sessions hold the token in memory; tell them so events stop now, not at the next command.
            TokenInvalidations.shared.notify(it.token, TokenInvalidations.REASON_REVOKED)
        }
    }
}
