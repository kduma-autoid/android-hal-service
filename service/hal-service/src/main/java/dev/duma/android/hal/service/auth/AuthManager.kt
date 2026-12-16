package dev.duma.android.hal.service.auth

import dev.duma.android.hal.transport.core.CallerContext
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext

/**
 * Orchestrates the requestToken flow: verifies service key JWT if provided,
 * or delegates to user consent dialog. Creates session tokens via [TokenManager].
 * Central entry point for all authorization requests from any transport.
 */
class AuthManager(
    private val tokenManager: TokenManager,
    private val serviceKeyVerifier: ServiceKeyVerifier,
    private val deviceKeyVerifier: (() -> ServiceKeyVerifier?)? = null,
    private val showGrantDialog: suspend (CallerContext, TokenRequest) -> GrantDecision,
    private val isSuperViaDialogAllowed: () -> Boolean = { false },
    /** Where outcomes of requests that needed a person are recorded (improvement #11); null records nothing. */
    private val requestLog: AccessRequestLog? = null,
    /** How the dialog was (or could not be) presented. Asked once the request has resolved. */
    private val grantChannel: () -> GrantChannel = { GrantChannel.Overlay },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Owns the consent work (see [ConsentCoordinator]); it outlives any single caller. */
    private val consentScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /**
     * How long the client waits for a token; every consent request gets this as an absolute deadline on
     * arrival (see [ConsentCoordinator]). Matches the SDK's default token timeout.
     */
    clientTokenTimeoutMs: Long = CLIENT_TOKEN_TIMEOUT_MS,
    /** Upper bound of one dialog; the dialog gets the smaller of this and the budget the caller has left. */
    private val dialogTimeoutMs: Long = DIALOG_TIMEOUT_MS,
    /** A dialog is shown only if its callers still have at least this much time to answer it. */
    private val minDialogBudgetMs: Long = MIN_DIALOG_BUDGET_MS,
) {
    private val consent = ConsentCoordinator(consentScope, clientTokenTimeoutMs)

    /**
     * Shuts consent handling down with the service: requests waiting for their turn get `unavailable`
     * without a dialog, the dialog on screen is dismissed (it counts as not decided), and nothing new is
     * accepted. Call before the token database goes away. Idempotent.
     */
    fun close() {
        consent.close(TokenResponse.Error("unavailable", "HAL Service is shutting down"))
        consentScope.cancel()
    }

    /** What makes two consent requests "the same": same caller binding, same client, same effective permissions. */
    private data class ConsentKey(
        val packageName: String?,
        val certHash: String?,
        val origin: String?,
        val clientId: String,
        val permissions: Set<String>,
    )

    suspend fun requestToken(request: TokenRequest, callerContext: CallerContext): TokenResponse {
        if (request.serviceKey != null) {
            return handleServiceKey(request, callerContext)
        }
        return handleUserGrant(request, callerContext)
    }

    private suspend fun handleServiceKey(request: TokenRequest, callerContext: CallerContext): TokenResponse {
        val jwt = request.serviceKey!!
        var result = serviceKeyVerifier.verify(jwt, callerContext, request.clientId)
        var keySource = "developer key"

        // If service key signature doesn't match, try device key as fallback
        if (result is VerificationResult.Error
            && result.error == ServiceKeyError.INVALID_SIGNATURE
            && deviceKeyVerifier != null) {
            val deviceVerifier = deviceKeyVerifier.invoke()
            if (deviceVerifier != null) {
                val deviceResult = deviceVerifier.verify(jwt, callerContext, request.clientId)
                if (deviceResult !is VerificationResult.Error
                    || deviceResult.error != ServiceKeyError.INVALID_SIGNATURE) {
                    result = deviceResult
                    keySource = "device key"
                }
            }
        }

        // Device keys cannot grant unrestricted tokens
        if (keySource == "device key"
            && result is VerificationResult.Success
            && "unrestricted" in result.claims.clientTypes) {
            return TokenResponse.Error("restriction_mismatch", "Device key cannot grant unrestricted tokens")
        }

        return handleVerificationResult(result, request, callerContext, keySource)
    }

    private suspend fun handleVerificationResult(
        result: VerificationResult,
        request: TokenRequest,
        callerContext: CallerContext,
        keySource: String
    ): TokenResponse {
        return when (result) {
            is VerificationResult.Success -> {
                val claims = result.claims
                val effectivePermissions = filterPermissions(claims.permissions, request.requestedPermissions)
                val isUnrestricted = "unrestricted" in claims.clientTypes
                // An unrestricted key yields an unbound token on every transport, deliberately. Any other token
                // over Intent must carry the caller's package AND signer; never let it come out unbound by accident.
                if (!isUnrestricted && callerIdentityUnknown(callerContext)) return unknownCaller()
                val boundPackageName = if (!isUnrestricted) callerContext.packageName else null
                val boundCertHash = if (!isUnrestricted) callerContext.certHash else null
                val boundOrigin = if (!isUnrestricted) callerContext.origin else null

                val grantedBy = buildString {
                    append(keySource.replace(" ", "_"))
                    if (claims.subject != null) {
                        append(":${claims.subject}")
                    }
                }
                val token = tokenManager.findOrCreateToken(
                    clientId = request.clientId,
                    permissions = effectivePermissions,
                    grantedBy = grantedBy,
                    duration = "day",
                    boundPackageName = boundPackageName,
                    boundCertHash = boundCertHash,
                    boundOrigin = boundOrigin
                )
                TokenResponse.Success(
                    token = token.token,
                    permissions = effectivePermissions,
                    expiresAt = token.expiresAt
                )
            }
            is VerificationResult.Error -> {
                val (code, message) = when (result.error) {
                    ServiceKeyError.INVALID_SIGNATURE -> "invalid_key" to "Invalid $keySource signature"
                    ServiceKeyError.EXPIRED -> "key_expired" to "The $keySource has expired"
                    ServiceKeyError.RESTRICTION_MISMATCH -> "restriction_mismatch" to "Caller does not match $keySource restrictions"
                }
                TokenResponse.Error(code, message)
            }
        }
    }

    private suspend fun handleUserGrant(request: TokenRequest, callerContext: CallerContext): TokenResponse {
        // A grant is always bound to its caller; without an identity there is nothing to bind to, and the
        // dialog would show the caller-chosen clientId only.
        if (callerIdentityUnknown(callerContext)) return unknownCaller()

        val requestedPerms = request.requestedPermissions ?: listOf("*")
        // Filter out super permissions unless explicitly allowed in Dashboard
        val afterSuperFilter = if (isSuperViaDialogAllowed()) {
            requestedPerms
        } else {
            requestedPerms.filter { !it.endsWith(".super") && it != "super" }
        }
        // Experimental permissions are never granted via user dialog — only via service key JWT
        val grantedPermissions = afterSuperFilter.filter {
            !it.endsWith(".experimental") && it != "experimental"
        }

        val existing = tokenManager.findExistingToken(
            clientId = request.clientId,
            grantedBy = "user",
            requiredPermissions = grantedPermissions,
            boundPackageName = callerContext.packageName,
            boundCertHash = callerContext.certHash,
            boundOrigin = callerContext.origin
        )
        if (existing != null) {
            return TokenResponse.Success(existing.token, grantedPermissions, existing.expiresAt)
        }

        // One consent flow at a time, and identical concurrent requests share it.
        val key = ConsentKey(
            callerContext.packageName, callerContext.certHash, callerContext.origin,
            request.clientId, grantedPermissions.toSet(),
        )
        val enqueuedAt = clock()
        return consent.submit(
            key,
            onAbandoned = { abandoned(enqueuedAt, request, callerContext) },
        ) { budgetMs ->
            // Our turn. An earlier request may just have been granted what this one needs.
            val granted = tokenManager.findExistingToken(
                clientId = request.clientId,
                grantedBy = "user",
                requiredPermissions = grantedPermissions,
                boundPackageName = callerContext.packageName,
                boundCertHash = callerContext.certHash,
                boundOrigin = callerContext.origin
            )
            if (granted != null) return@submit TokenResponse.Success(granted.token, grantedPermissions, granted.expiresAt)

            // Not worth showing a dialog nobody can answer in time: the client stops waiting soon.
            if (budgetMs < minDialogBudgetMs) return@submit abandoned(enqueuedAt, request, callerContext)

            // Pass filtered permissions to dialog so user sees only what will actually be granted
            val filteredRequest = request.copy(requestedPermissions = grantedPermissions.takeIf { it != listOf("*") })
            // The dialog's own timeout: its usual length, or less when the client would give up sooner.
            // Asking and acting on the answer happen inside this one block: the log write (in askUser) and the
            // token issue are non-cancellable and nothing cancellable lies between them and the decision.
            // If the client was cancelled meanwhile, withContext throws only when it returns, i.e. after
            // the grant is stored; the next identical request then finds it.
            withContext(ConsentBudget(minOf(dialogTimeoutMs, budgetMs))) {
                askUser(callerContext, request, filteredRequest) { decision -> when (decision) {
                    GrantDecision.AllowPermanent -> issueUserToken(request, callerContext, grantedPermissions, "permanent")
                    GrantDecision.AllowDay -> issueUserToken(request, callerContext, grantedPermissions, "day")
                    GrantDecision.Deny -> TokenResponse.Error("user_denied", "User denied permission")
                    GrantDecision.Timeout -> TokenResponse.Error("timeout", "Nobody answered the permission dialog in time")
                } }
            }
        }
    }

    // Runs inside askUser's non-cancellable section.
    private suspend fun issueUserToken(
        request: TokenRequest, callerContext: CallerContext, permissions: List<String>, duration: String
    ): TokenResponse {
        // The person has decided (and the decision is logged as such): a cancellation arriving now, e.g. the
        // client leaving, must not lose the grant. The token stays issued and the next identical request
        // finds it. One small local write, like the log entry.
        val token = withContext(NonCancellable) {
            tokenManager.findOrCreateToken(
                clientId = request.clientId,
                permissions = permissions,
                grantedBy = "user",
                duration = duration,
                boundPackageName = callerContext.packageName,
                boundCertHash = callerContext.certHash,
                boundOrigin = callerContext.origin
            )
        }
        return TokenResponse.Success(token.token, permissions, token.expiresAt)
    }

    /**
     * The Intent transport identifies its caller from the system (calling package, signer); when that fails
     * a restricted key or a consent grant would be issued unbound, valid for a day from any app. Other
     * transports have no stronger identity to demand (HTTP/WS bind to the `Origin` when there is one).
     */
    private fun callerIdentityUnknown(callerContext: CallerContext): Boolean =
        callerContext.transport == "intent" && (callerContext.packageName == null || callerContext.certHash == null)

    private fun unknownCaller() = TokenResponse.Error("restriction_mismatch", "Caller identity could not be determined")

    /** The request was never shown: nobody was left to answer it in time. */
    private suspend fun abandoned(requestedAt: Long, request: TokenRequest, callerContext: CallerContext): TokenResponse {
        withContext(NonCancellable) { logOutcome(requestedAt, request, callerContext, AccessDecision.NotShown, GrantChannel.None) }
        return TokenResponse.Error("timeout", "The permission request waited too long for its turn; try again")
    }

    private suspend fun logOutcome(
        requestedAt: Long, original: TokenRequest, callerContext: CallerContext, decision: AccessDecision, channel: GrantChannel
    ) {
        requestLog?.record(
            requestedAt, original.clientId, callerContext.packageName, callerContext.origin,
            original.requestedPermissions, decision, channel,
        )
    }

    /**
     * Shows the dialog and records how the request ended: the single place where a request that needed a
     * person resolves, whether by an answer, a timeout, or the client going away (cancellation).
     * Requests answered from an existing token never reach this, and neither do service key grants.
     */
    private suspend fun askUser(
        callerContext: CallerContext, original: TokenRequest, filtered: TokenRequest,
        act: suspend (GrantDecision) -> TokenResponse,
    ): TokenResponse {
        val requestedAt = clock()
        suspend fun log(decision: AccessDecision, channel: GrantChannel) =
            logOutcome(requestedAt, original, callerContext, decision, channel)
        val decision = try {
            showGrantDialog(callerContext, filtered)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { log(AccessDecision.Cancelled, grantChannel()) }
            throw e
        }
        val channel = grantChannel()
        val outcome = when (decision) {
            GrantDecision.AllowPermanent -> AccessDecision.AllowedAlways
            GrantDecision.AllowDay -> AccessDecision.AllowedToday
            GrantDecision.Deny -> AccessDecision.Denied
            GrantDecision.Timeout -> if (channel == GrantChannel.None) AccessDecision.NotShown else AccessDecision.TimedOut
        }
        // The client may cancel right after the person answered; the answer must still be recorded and acted on
        // (the token issued). Both are small local writes in ONE non-cancellable section, with no cancellable
        // suspension point between the decision and them, so a logged "allowed" never lacks its token.
        return withContext(NonCancellable) {
            log(outcome, channel)
            act(decision)
        }
    }

    /**
     * Intersects granted permissions with requested ones.
     * If requested is null, all granted permissions are returned.
     * Wildcard "*" in granted means all requested permissions are allowed.
     */
    private fun filterPermissions(granted: List<String>, requested: List<String>?): List<String> {
        if (requested == null) return granted
        if ("*" in granted) return requested
        return requested.filter { req -> granted.any { req.startsWith(it) } }
    }

    companion object {
        /** The SDK's default token timeout; the one place the service assumes how long a client waits. */
        const val CLIENT_TOKEN_TIMEOUT_MS = 75_000L
        const val DIALOG_TIMEOUT_MS = 60_000L
        const val MIN_DIALOG_BUDGET_MS = 15_000L
    }
}

/**
 * How long the consent dialog being asked may stay up: carried in the coroutine context into the
 * `showGrantDialog` lambda, which reads it instead of assuming the usual 60 s.
 */
class ConsentBudget(val timeoutMs: Long) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ConsentBudget>
}
