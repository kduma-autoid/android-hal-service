package dev.duma.android.hal.transport.core

/**
 * Information about the client making a request. Each transport populates the fields it can establish:
 * - AIDL: [packageName], [certHash], [callingUid] from the binder's calling uid;
 * - Intent: the same three, from the calling activity of `startActivityForResult` (see `CallerIdentity`).
 *   For an activity started any other way they are all null: the caller is unknown, and the Intent
 *   gateway refuses REQUEST_TOKEN for it;
 * - WS/HTTP: [origin] (the `Origin` header, null when the client sent none) and [remoteAddress].
 *
 * A null field means "could not be established", never "matches anything": the auth system treats a service
 * key restriction it cannot check (a restricted package/signer for an Android caller, `origins` for a web
 * caller without `Origin`) as `restriction_mismatch`, and over Intent never issues a bound token without both
 * [packageName] and [certHash]. Used for token validation and binding enforcement.
 */
data class CallerContext(
    val transport: String,
    val packageName: String? = null,
    val certHash: String? = null,
    val origin: String? = null,
    val remoteAddress: String? = null,
    val callingUid: Int? = null
)
