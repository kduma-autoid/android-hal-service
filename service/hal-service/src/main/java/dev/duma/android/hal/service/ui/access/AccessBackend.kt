package dev.duma.android.hal.service.ui.access

import android.content.Context
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.DeviceKeyManager
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.config.SuperPermissionConfig
import kotlinx.coroutines.flow.Flow

data class SignInFacts(val superAllowed: Boolean, val deviceKeyEnabled: Boolean)

/**
 * What the Access screens read and write. [AndroidAccessBackend] is the real one (Room, the two
 * preference-backed configs); view-model tests inject a fake. Writes throw when they fail.
 */
interface AccessBackend {
    /** Every stored token (expired ones included), re-emitted on change. */
    fun tokens(): Flow<List<TokenEntity>>

    /** The access request log, re-emitted on change. */
    fun requests(): Flow<List<AccessRequestEntity>>

    /** Revokes the token with database id [id] (what the old dashboard did: delete it by its value). */
    suspend fun revoke(id: Long)

    fun readSignIn(): SignInFacts

    fun setSuperAllowed(allowed: Boolean)

    fun setDeviceKeyEnabled(enabled: Boolean)

    /** The device key, base64url. Only called to reveal or copy it. */
    fun deviceKey(): String
}

class AndroidAccessBackend(context: Context) : AccessBackend {
    private val app = context.applicationContext
    private val db get() = TokenDatabase.get(app)
    private val superConfig = SuperPermissionConfig(app)
    private val deviceKeys = DeviceKeyManager(app.getSharedPreferences("hal_device_key", Context.MODE_PRIVATE))

    override fun tokens() = db.tokenDao().observeAll()

    override fun requests() = db.accessRequestDao().observeAll()

    override suspend fun revoke(id: Long) {
        val dao = db.tokenDao()
        dao.getAll().firstOrNull { it.id == id }?.let { dao.deleteByToken(it.token) }
    }

    override fun readSignIn() = SignInFacts(superConfig.isAllowedViaDialog(), deviceKeys.isEnabled())

    override fun setSuperAllowed(allowed: Boolean) = superConfig.setAllowedViaDialog(allowed)

    override fun setDeviceKeyEnabled(enabled: Boolean) = deviceKeys.setEnabled(enabled)

    override fun deviceKey(): String = deviceKeys.getSecretBase64()
}
