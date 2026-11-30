package dev.duma.android.hal.service.ui.access

import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.GrantChannel
import dev.duma.android.hal.service.auth.TokenEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

const val NOW = 1_795_000_000_000L // a fixed "now" (Nov 2026)
const val HOUR_MS = 60 * 60 * 1000L
const val DAY_MS = 24 * HOUR_MS

fun tokenEntity(
    id: Long, clientId: String = "client$id", type: String = "android", permissions: String = "printer.print",
    grantedBy: String = "user", expiresAt: Long? = null, pkg: String? = "com.example$id", origin: String? = null, cert: String? = null,
    grantedAt: Long = NOW - id * 1000,
) = TokenEntity(
    id = id, token = "0123456789abcdef$id", clientId = clientId, clientType = type, permissions = permissions, grantedBy = grantedBy,
    grantedAt = grantedAt, expiresAt = expiresAt, boundPackageName = pkg, boundCertHash = cert, boundOrigin = origin,
)

fun requestEntity(
    id: Long, at: Long = NOW - id * 1000, decision: AccessDecision = AccessDecision.Denied, channel: GrantChannel = GrantChannel.Overlay,
    clientId: String = "client$id", permissions: String = "printer.print,scale.read",
) = AccessRequestEntity(id, at, clientId, "com.example$id", null, permissions, decision.name, channel.name, 4_000)

class FakeAccessBackend : AccessBackend {
    val tokenFlow = MutableStateFlow<List<TokenEntity>>(emptyList())
    val requestFlow = MutableStateFlow<List<AccessRequestEntity>>(emptyList())
    var facts = SignInFacts(superAllowed = false, deviceKeyEnabled = false)
    var key = "SECRET-KEY"
    var revokeFails = false
    val revoked = mutableListOf<Long>()
    val calls = mutableListOf<String>()

    override fun tokens(): Flow<List<TokenEntity>> = tokenFlow
    override fun requests(): Flow<List<AccessRequestEntity>> = requestFlow
    override suspend fun revoke(id: Long) {
        if (revokeFails) error("db")
        revoked += id
        tokenFlow.value = tokenFlow.value.filterNot { it.id == id }
    }
    override fun readSignIn() = facts
    override fun setSuperAllowed(allowed: Boolean) { calls += "super=$allowed"; facts = facts.copy(superAllowed = allowed) }
    override fun setDeviceKeyEnabled(enabled: Boolean) { calls += "key=$enabled"; facts = facts.copy(deviceKeyEnabled = enabled) }
    override fun deviceKey() = key
}
