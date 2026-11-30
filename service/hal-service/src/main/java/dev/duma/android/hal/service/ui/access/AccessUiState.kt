package dev.duma.android.hal.service.ui.access

import androidx.compose.runtime.Immutable
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.GrantChannel
import dev.duma.android.hal.service.ui.grant.GrantPermissionRow

/** The tabs of Access (spec 6.7, 6.8 and improvement #11). */
enum class AccessTab { Tokens, SignIn, Requests }

enum class ClientTypeUi { Android, Web, Service }

/** Who or what granted a token. [subject] is the key's subject claim, when it has one. */
sealed interface GrantedByUi {
    data object Person : GrantedByUi
    data class ServiceKey(val subject: String?) : GrantedByUi
    data class DeviceKey(val subject: String?) : GrantedByUi
    data class Other(val raw: String) : GrantedByUi
}

enum class ExpiryUnit { Minutes, Hours, Days }

sealed interface ExpiryUi {
    data object Never : ExpiryUi
    data class In(val amount: Int, val unit: ExpiryUnit) : ExpiryUi
}

/** A token as the list and detail show it. The token value itself never leaves the database layer. */
@Immutable
data class TokenUi(
    val id: Long,
    /** The client id the app asked with ("Acme Cashier", "pos-frontend"). */
    val name: String,
    val type: ClientTypeUi,
    /** Package name or web origin; null for an unrestricted service token. */
    val identity: String?,
    val identityIsOrigin: Boolean,
    /** Holds `*`. */
    val fullAccess: Boolean,
    /** Granted permissions, none for a token that may only call service methods. */
    val permissions: List<String>,
    val grantedAt: Long,
    val expiresAt: Long?,
    val expiry: ExpiryUi,
    val grantedBy: GrantedByUi,
    /** First characters of the signing certificate hash. */
    val certificate: String?,
    /** `hal_c…12e90` style preview. */
    val tokenPreview: String,
    val permissionRows: List<GrantPermissionRow>,
) {
    val serviceMethodsOnly: Boolean get() = !fullAccess && permissions.isEmpty()
}

sealed interface TokensUiState {
    data object Loading : TokensUiState
    data object ServiceStopped : TokensUiState
    data class Ready(val items: List<TokenUi>) : TokensUiState
}

// ------------------------------------------------------------------ requests (improvement #11)

enum class RequestFilter { All, Allowed, Denied, TimedOut, NotShown }

/** A day heading of the request list; [Date] carries the start of that day (epoch ms, device time zone). */
sealed interface DayLabel {
    data object Today : DayLabel
    data object Yesterday : DayLabel
    data class Date(val startMillis: Long) : DayLabel
}

@Immutable
data class RequestUi(
    val id: Long,
    val atMillis: Long,
    val clientId: String,
    val identity: String?,
    val identityIsOrigin: Boolean,
    val permissionRows: List<GrantPermissionRow>,
    val decision: AccessDecision,
    val channel: GrantChannel,
    val waitedMs: Long,
)

data class RequestDayGroup(val day: DayLabel, val items: List<RequestUi>)

/** All kept requests, newest first. Filtering and grouping are functions of this, so counts stay right while filtering. */
@Immutable
data class RequestsUiState(val loaded: Boolean = false, val items: List<RequestUi> = emptyList()) {
    fun count(filter: RequestFilter) = items.count { RequestMapper.matches(filter, it.decision) }
}

// ------------------------------------------------------------------ sign-in

/** [deviceKey] is only filled while the key is revealed. */
@Immutable
data class SignInUiState(
    val superAllowed: Boolean = false,
    val deviceKeyEnabled: Boolean = false,
    val keyShown: Boolean = false,
    val deviceKey: String? = null,
)

sealed interface AccessMessage {
    data class Revoked(val id: Long, val name: String) : AccessMessage
    data class RevokeFailed(val name: String) : AccessMessage
}

data class AccessCallbacks(
    val onSelectTab: (AccessTab) -> Unit = {},
    val onOpenToken: (Long) -> Unit = {},
    val onOpenRequest: (Long) -> Unit = {},
    val onFilter: (RequestFilter) -> Unit = {},
    /** Asks to revoke; the host answers with the confirmation dialog. */
    val onRevoke: (Long) -> Unit = {},
    val onStart: () -> Unit = {},
    val onBack: () -> Unit = {},
    /** "Back to tokens" of a page that is gone. */
    val onCloseDetail: () -> Unit = {},
    /** Switch for super permissions; turning it on is confirmed first, by the screen. */
    val onSuperAllowed: (Boolean) -> Unit = {},
    val onDeviceKeyEnabled: (Boolean) -> Unit = {},
    val onToggleKey: () -> Unit = {},
    val onCopyKey: () -> Unit = {},
    val onOpenDeviceSetup: () -> Unit = {},
)

/** Which page of Access is open: the detail of a token or of a logged request. Saved as `t:<id>` / `r:<id>`. */
sealed interface AccessRef {
    val id: Long
    val tab: AccessTab

    data class Token(override val id: Long) : AccessRef { override val tab get() = AccessTab.Tokens }
    data class Request(override val id: Long) : AccessRef { override val tab get() = AccessTab.Requests }

    fun encode(): String = (if (this is Token) "t:" else "r:") + id

    companion object {
        fun decode(s: String): AccessRef? {
            val id = s.drop(2).toLongOrNull() ?: return null
            return when {
                s.startsWith("t:") -> Token(id)
                s.startsWith("r:") -> Request(id)
                else -> null
            }
        }
    }
}
