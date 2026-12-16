package dev.duma.android.hal.service.auth

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import dev.duma.android.hal.transport.core.CallerContext
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/**
 * The real verifier, [AuthManager] and [TokenManager] (in-memory Room) together: what an app that is
 * unidentified, or identified, gets for a restricted key, an unrestricted key and a consent request, and
 * what the issued token is bound to. The Intent transport used to hand every caller an empty identity, so
 * any app could redeem a key meant for a partner's package and received a token valid from anywhere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthManagerCallerBindingTest {
    private val developerKey: RSAKey = RSAKeyGenerator(2048).generate()
    private val deviceKey: RSAKey = RSAKeyGenerator(2048).generate()

    private lateinit var db: TokenDatabase
    private lateinit var tokenManager: TokenManager
    private lateinit var authManager: AuthManager
    private var dialogs = 0
    private var dialogCaller: CallerContext? = null

    private val partner = "com.partner.posapp"
    private val partnerCert = "A1:B2:C3"
    private val intentPartner = CallerContext("intent", packageName = partner, certHash = partnerCert, callingUid = 10_123)

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TokenDatabase::class.java).allowMainThreadQueries().build()
        tokenManager = TokenManager(db.tokenDao())
        authManager = AuthManager(
            tokenManager = tokenManager,
            serviceKeyVerifier = ServiceKeyVerifier(RSASSAVerifier(developerKey.toPublicJWK())),
            deviceKeyVerifier = { ServiceKeyVerifier(RSASSAVerifier(deviceKey.toPublicJWK())) },
            showGrantDialog = { caller, _ ->
                dialogs++
                dialogCaller = caller
                GrantDecision.AllowPermanent
            },
        )
    }

    @After fun tearDown() { db.close() }

    private fun key(
        clientType: Any = "android",
        packageName: String? = null,
        certHash: String? = null,
        origins: List<String>? = null,
        signingKey: RSAKey = developerKey,
    ): String {
        val restrictions = mutableMapOf<String, Any?>()
        if (packageName != null || certHash != null) {
            restrictions["android"] = buildMap<String, Any?> {
                packageName?.let { put("package_name", it) }
                certHash?.let { put("cert_sha256", it) }
            }
        }
        if (origins != null) restrictions["web"] = mapOf("origins" to origins)
        val claims = JWTClaimsSet.Builder()
            .issuer("hal-developer-portal").subject("partner")
            .expirationTime(Date(System.currentTimeMillis() + 3_600_000))
            .claim("permissions", listOf("printer"))
            .claim("client_type", clientType)
            .claim("restrictions", restrictions)
            .build()
        return SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType("hal-service-key+jwt")).build(), claims
        ).also { it.sign(RSASSASigner(signingKey)) }.serialize()
    }

    private suspend fun redeem(jwt: String?, caller: CallerContext) =
        authManager.requestToken(TokenRequest(serviceKey = jwt, clientId = "app"), caller)

    private suspend fun assertRefused(response: TokenResponse, code: String = "restriction_mismatch") {
        assertTrue(response.toString(), response is TokenResponse.Error)
        assertEquals(code, (response as TokenResponse.Error).code)
        assertEquals("no token row may exist", emptyList<TokenEntity>(), db.tokenDao().getAll())
    }

    private suspend fun issued(response: TokenResponse): TokenEntity {
        assertTrue(response.toString(), response is TokenResponse.Success)
        return db.tokenDao().getByToken((response as TokenResponse.Success).token)!!
    }

    // ---------------------------------------------------------------- the exploit

    @Test fun `a key restricted to a partner package is refused to an Intent caller with no identity`() = runTest {
        val partnerKey = key(packageName = partner, certHash = partnerCert)

        assertRefused(redeem(partnerKey, CallerContext("intent")))
        assertRefused(redeem(partnerKey, CallerContext("intent", packageName = "com.evil.app", certHash = "EE:EE", callingUid = 10_999)))
        assertRefused(redeem(partnerKey, CallerContext("aidl")))
        assertEquals(0, dialogs)
    }

    @Test fun `the partner itself gets a token bound to its package and signer, unusable from another app`() = runTest {
        val token = issued(redeem(key(packageName = partner, certHash = partnerCert), intentPartner))

        assertEquals(partner, token.boundPackageName)
        assertEquals(partnerCert, token.boundCertHash)
        assertNull(token.boundOrigin)
        assertNotNull(tokenManager.validateToken(token.token, intentPartner))
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent", packageName = "com.evil.app", certHash = partnerCert)))
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent", packageName = partner, certHash = "EE:EE")))
        // a fire-and-forget EXECUTE has no caller at all
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent")))
    }

    // ---------------------------------------------------------------- never unbound by accident

    @Test fun `an unrestricted key gives an unbound token over Intent, as on every transport`() = runTest {
        val unrestricted = key(clientType = "unrestricted")

        val fromIntent = issued(redeem(unrestricted, intentPartner))
        assertNull(fromIntent.boundPackageName)
        assertNull(fromIntent.boundCertHash)
        assertNull(fromIntent.boundOrigin)
        // its certificate is not required either
        val noCert = issued(redeem(unrestricted, CallerContext("intent", packageName = partner, callingUid = 1)))
        assertNull(noCert.boundPackageName)
        // like the same key over AIDL
        val fromAidl = issued(redeem(unrestricted, CallerContext("aidl", packageName = partner, certHash = partnerCert)))
        assertNull(fromAidl.boundPackageName)
        assertNull(fromAidl.boundCertHash)
        // an unbound token works from any context, an Intent EXECUTE with an unknown caller included
        assertNotNull(tokenManager.validateToken(fromIntent.token, CallerContext("intent")))
    }

    @Test fun `an android key without restrictions is bound to the Intent caller's package and signer`() = runTest {
        val token = issued(redeem(key(clientType = "android"), intentPartner))

        assertEquals(partner, token.boundPackageName)
        assertEquals(partnerCert, token.boundCertHash)
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent")))
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent", packageName = "com.evil.app", certHash = partnerCert)))
    }

    @Test fun `a keyless consent grant over Intent is bound to the caller and shown with its package`() = runTest {
        val token = issued(redeem(null, intentPartner))

        assertEquals(1, dialogs)
        assertEquals(partner, dialogCaller?.packageName)
        assertEquals(partner, token.boundPackageName)
        assertEquals(partnerCert, token.boundCertHash)
        assertEquals("user", token.grantedBy)
        assertNull(tokenManager.validateToken(token.token, CallerContext("intent")))
    }

    @Test fun `an Intent caller with a package but no readable signer gets nothing but an unrestricted key's token`() = runTest {
        val noCert = CallerContext("intent", packageName = partner, certHash = null, callingUid = 10_123)

        assertRefused(redeem(key(clientType = "android"), noCert))
        assertRefused(redeem(key(packageName = partner), noCert))
        assertRefused(redeem(key(clientType = "android", certHash = partnerCert), noCert))
        assertRefused(redeem(null, noCert))
        assertEquals("consent must not even be asked", 0, dialogs)
    }

    @Test fun `an Intent caller without any identity gets no consent dialog and no token`() = runTest {
        assertRefused(redeem(null, CallerContext("intent")))
        assertRefused(redeem(key(clientType = "android"), CallerContext("intent")))
        assertEquals(0, dialogs)
    }

    @Test fun `an existing user grant is not handed to an Intent caller with no identity`() = runTest {
        // an unbound user grant could exist, e.g. from a transport without identity
        authManager.requestToken(TokenRequest(null, "app"), CallerContext("ws"))
        assertEquals(1, dialogs)

        val response = redeem(null, CallerContext("intent"))

        assertTrue(response.toString(), response is TokenResponse.Error)
        assertEquals(1, dialogs)
    }

    @Test fun `a device key still cannot grant an unrestricted token, over Intent too`() = runTest {
        val deviceUnrestricted = key(clientType = "unrestricted", signingKey = deviceKey)
        val response = redeem(deviceUnrestricted, intentPartner)

        assertTrue(response.toString(), response is TokenResponse.Error)
        assertEquals("restriction_mismatch", (response as TokenResponse.Error).code)
        assertEquals("Device key cannot grant unrestricted tokens", response.message)
        assertTrue(db.tokenDao().getAll().isEmpty())
    }

    @Test fun `a device key goes through the same identity rule`() = runTest {
        val deviceKeyJwt = key(clientType = "android", packageName = partner, certHash = partnerCert, signingKey = deviceKey)

        assertRefused(redeem(deviceKeyJwt, CallerContext("intent")))
        val token = issued(redeem(deviceKeyJwt, intentPartner))
        assertEquals(partner, token.boundPackageName)
        assertEquals(partnerCert, token.boundCertHash)
        assertTrue(token.grantedBy.startsWith("device_key"))
    }

    // ---------------------------------------------------------------- web: a missing Origin

    @Test fun `an origin restricted key without an Origin header gets no token over http or ws`() = runTest {
        val webKey = key(clientType = "web", origins = listOf("https://myapp.com"))

        for (transport in listOf("http", "ws")) {
            assertRefused(redeem(webKey, CallerContext(transport)))
            assertRefused(redeem(webKey, CallerContext(transport, origin = "https://evil.com")))
            assertRefused(redeem(webKey, CallerContext(transport, origin = "null")))
        }
    }

    @Test fun `an origin restricted key with the right Origin gives a token bound to that origin`() = runTest {
        val webKey = key(clientType = "web", origins = listOf("https://myapp.com"))

        for (transport in listOf("http", "ws")) {
            val token = issued(redeem(webKey, CallerContext(transport, origin = "https://myapp.com")))
            assertEquals("https://myapp.com", token.boundOrigin)
            assertNull(tokenManager.validateToken(token.token, CallerContext(transport, origin = "https://evil.com")))
            assertNull(tokenManager.validateToken(token.token, CallerContext(transport)))
        }
    }

    @Test fun `a web key without origins and consent over http without Origin stay unbound`() = runTest {
        val noOrigins = issued(redeem(key(clientType = "web"), CallerContext("http")))
        assertNull(noOrigins.boundOrigin)
        assertNull(noOrigins.boundPackageName)

        val consent = issued(redeem(null, CallerContext("ws")))
        assertNull(consent.boundOrigin)
        assertEquals(1, dialogs)
        assertFalse(consent.token == noOrigins.token)
    }
}
