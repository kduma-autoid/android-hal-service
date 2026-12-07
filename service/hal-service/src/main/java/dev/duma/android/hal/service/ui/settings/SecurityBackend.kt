package dev.duma.android.hal.service.ui.settings

import android.content.Context
import dev.duma.android.hal.service.auth.DeviceKeyManager
import dev.duma.android.hal.service.config.SuperPermissionConfig

data class SecurityFacts(val superAllowed: Boolean, val deviceKeyEnabled: Boolean)

/**
 * What Settings -> Security reads and writes: the two preference-backed configs. [AndroidSecurityBackend] is the real
 * one; view-model tests inject a fake. Writes throw when they fail.
 */
interface SecurityBackend {
    fun read(): SecurityFacts

    fun setSuperAllowed(allowed: Boolean)

    fun setDeviceKeyEnabled(enabled: Boolean)

    /** The device key, base64url. Only called to reveal or copy it. */
    fun deviceKey(): String
}

class AndroidSecurityBackend(context: Context) : SecurityBackend {
    private val app = context.applicationContext
    private val superConfig = SuperPermissionConfig(app)
    private val deviceKeys = DeviceKeyManager(app.getSharedPreferences("hal_device_key", Context.MODE_PRIVATE))

    override fun read() = SecurityFacts(superConfig.isAllowedViaDialog(), deviceKeys.isEnabled())

    override fun setSuperAllowed(allowed: Boolean) = superConfig.setAllowedViaDialog(allowed)

    override fun setDeviceKeyEnabled(enabled: Boolean) = deviceKeys.setEnabled(enabled)

    override fun deviceKey(): String = deviceKeys.getSecretBase64()
}
