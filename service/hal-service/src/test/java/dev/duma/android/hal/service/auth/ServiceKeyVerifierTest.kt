package dev.duma.android.hal.service.auth

import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import dev.duma.android.hal.transport.core.CallerContext
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * Tests for [ServiceKeyVerifier] — JWT signature verification, expiration checking,
 * and restriction matching for android/web/unrestricted client types.
 */
class ServiceKeyVerifierTest {

    private val keyPair: RSAKey = RSAKeyGenerator(2048).generate()
    private val wrongKeyPair: RSAKey = RSAKeyGenerator(2048).generate()
    private val verifier = ServiceKeyVerifier(RSASSAVerifier(keyPair.toPublicJWK()))

    private fun createTestJwt(
        permissions: List<String> = listOf("printer"),
        clientType: Any = "unrestricted",
        clientId: String? = null,
        packageName: String? = null,
        certHash: String? = null,
        origins: List<String>? = null,
        exp: Date? = Date(System.currentTimeMillis() + 3600_000),
        signingKey: RSAKey = keyPair,
        extraClaims: Map<String, Any> = emptyMap()
    ): String {
        val restrictions = mutableMapOf<String, Any?>()
        clientId?.let { restrictions["client_id"] = it }
        if (packageName != null || certHash != null) {
            val android = mutableMapOf<String, Any?>()
            packageName?.let { android["package_name"] = it }
            certHash?.let { android["cert_sha256"] = it }
            restrictions["android"] = android
        }
        if (origins != null) {
            restrictions["web"] = mapOf("origins" to origins)
        }

        val claimsBuilder = JWTClaimsSet.Builder()
            .issuer("hal-developer-portal")
            .subject("test-client")
            .issueTime(Date())
            .claim("permissions", permissions)
            .claim("client_type", clientType)
            .claim("restrictions", restrictions)
        extraClaims.forEach { (key, value) -> claimsBuilder.claim(key, value) }

        if (exp != null) {
            claimsBuilder.expirationTime(exp)
        }

        val header = JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(JOSEObjectType("hal-service-key+jwt"))
            .build()
        val signedJwt = SignedJWT(
            header,
            claimsBuilder.build()
        )
        signedJwt.sign(RSASSASigner(signingKey))
        return signedJwt.serialize()
    }

    @Test
    fun `valid JWT returns claims`() {
        val jwt = createTestJwt(
            permissions = listOf("printer", "scanner"),
            clientType = "android",
            packageName = "com.test.app"
        )
        val result = verifier.verify(jwt, CallerContext(
            transport = "aidl", packageName = "com.test.app"
        ), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer", "scanner"), result.claims.permissions)
    }

    @Test
    fun `expired JWT returns error`() {
        val jwt = createTestJwt(exp = Date(System.currentTimeMillis() - 10_000))
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.EXPIRED, result.error)
    }

    @Test
    fun `standard JWT type is rejected`() {
        val claimsBuilder = JWTClaimsSet.Builder()
            .issuer("hal-developer-portal")
            .subject("test-client")
            .issueTime(Date())
            .expirationTime(Date(System.currentTimeMillis() + 3600_000))
            .claim("permissions", listOf("printer"))
            .claim("client_type", "unrestricted")
            .claim("restrictions", emptyMap<String, Any?>())
        val signedJwt = SignedJWT(JWSHeader(JWSAlgorithm.RS256), claimsBuilder.build())
        signedJwt.sign(RSASSASigner(keyPair))
        val result = verifier.verify(signedJwt.serialize(), CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.INVALID_SIGNATURE, result.error)
    }

    @Test
    fun `wrong signature returns error`() {
        val jwt = createTestJwt(signingKey = wrongKeyPair)
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.INVALID_SIGNATURE, result.error)
    }

    @Test
    fun `restriction mismatch returns error`() {
        val jwt = createTestJwt(
            clientType = "android",
            packageName = "com.expected.app"
        )
        val result = verifier.verify(jwt, CallerContext(
            transport = "aidl", packageName = "com.wrong.app"
        ), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, result.error)
    }

    @Test
    fun `unrestricted JWT works from any context`() {
        val jwt = createTestJwt(clientType = "unrestricted")
        val result = verifier.verify(jwt, CallerContext(
            transport = "ws", origin = "https://anything.com"
        ), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertNotNull(result.claims)
    }

    @Test
    fun `client_id restriction is validated against request clientId`() {
        val jwt = createTestJwt(clientId = "expected-client")

        val validResult = verifier.verify(jwt, CallerContext(transport = "aidl"), "expected-client")
        assertIs<VerificationResult.Success>(validResult)

        val invalidResult = verifier.verify(jwt, CallerContext(transport = "aidl"), "other-client")
        assertIs<VerificationResult.Error>(invalidResult)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, invalidResult.error)
    }

    @Test
    fun `web JWT checks origin`() {
        val jwt = createTestJwt(
            clientType = "web",
            origins = listOf("https://myapp.com")
        )

        val validResult = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://myapp.com"
        ), "test-client")
        assertIs<VerificationResult.Success>(validResult)

        val invalidResult = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://evil.com"
        ), "test-client")
        assertIs<VerificationResult.Error>(invalidResult)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, invalidResult.error)
    }

    @Test
    fun `super permissions in permissions claim are stripped`() {
        val jwt = createTestJwt(
            permissions = listOf("printer", "super", "scanner.super", "scanner")
        )
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer", "scanner"), result.claims.permissions)
    }

    @Test
    fun `super true claim grants super permission`() {
        val jwt = createTestJwt(extraClaims = mapOf("super" to true))
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer", "super"), result.claims.permissions)
    }

    @Test
    fun `super list claim grants scoped super permissions`() {
        val jwt = createTestJwt(extraClaims = mapOf("super" to listOf("printer", "scanner")))
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer", "printer.super", "scanner.super"), result.claims.permissions)
    }

    @Test
    fun `experimental permissions in permissions claim are stripped`() {
        val jwt = createTestJwt(
            permissions = listOf("printer", "experimental", "scanner.experimental", "scanner")
        )
        val result = verifier.verify(jwt, CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer", "scanner"), result.claims.permissions)
    }

    @Test
    fun `origins as string is treated as single-element list`() {
        val restrictions = mutableMapOf<String, Any?>("web" to mapOf("origins" to "https://myapp.com"))
        val claimsBuilder = JWTClaimsSet.Builder()
            .issuer("hal-developer-portal")
            .subject("test-client")
            .issueTime(Date())
            .expirationTime(Date(System.currentTimeMillis() + 3600_000))
            .claim("permissions", listOf("printer"))
            .claim("client_type", "web")
            .claim("restrictions", restrictions)
        val header = JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(JOSEObjectType("hal-service-key+jwt"))
            .build()
        val signedJwt = SignedJWT(header, claimsBuilder.build())
        signedJwt.sign(RSASSASigner(keyPair))
        val jwt = signedJwt.serialize()

        val validResult = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://myapp.com"
        ), "test-client")
        assertIs<VerificationResult.Success>(validResult)

        val invalidResult = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://evil.com"
        ), "test-client")
        assertIs<VerificationResult.Error>(invalidResult)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, invalidResult.error)
    }

    @Test
    fun `web token used from android transport returns mismatch`() {
        val jwt = createTestJwt(clientType = "web")
        val result = verifier.verify(jwt, CallerContext(
            transport = "aidl", packageName = "com.test.app"
        ), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, result.error)
    }

    @Test
    fun `android token used from web transport returns mismatch`() {
        val jwt = createTestJwt(clientType = "android")
        val result = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://myapp.com"
        ), "test-client")
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, result.error)
    }

    @Test
    fun `client_type as array allows multiple transport types`() {
        val jwt = createTestJwt(clientType = listOf("web", "android"))

        val androidResult = verifier.verify(jwt, CallerContext(
            transport = "aidl", packageName = "com.test.app"
        ), "test-client")
        assertIs<VerificationResult.Success>(androidResult)

        val webResult = verifier.verify(jwt, CallerContext(
            transport = "http", origin = "https://myapp.com"
        ), "test-client")
        assertIs<VerificationResult.Success>(webResult)
    }

    @Test
    fun `client_type as single-element array works`() {
        val jwt = createTestJwt(clientType = listOf("web"))

        val webResult = verifier.verify(jwt, CallerContext(
            transport = "ws", origin = "https://myapp.com"
        ), "test-client")
        assertIs<VerificationResult.Success>(webResult)

        val androidResult = verifier.verify(jwt, CallerContext(
            transport = "aidl"
        ), "test-client")
        assertIs<VerificationResult.Error>(androidResult)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, androidResult.error)
    }

    @Test
    fun `HMAC signed JWT works with MACVerifier`() {
        val secret = ByteArray(32) { it.toByte() }
        val hmacVerifier = ServiceKeyVerifier(MACVerifier(secret))

        val header = JWSHeader.Builder(JWSAlgorithm.HS256)
            .type(JOSEObjectType("hal-service-key+jwt"))
            .build()
        val claimsBuilder = JWTClaimsSet.Builder()
            .issuer("hal-developer-portal")
            .subject("test-client")
            .issueTime(Date())
            .expirationTime(Date(System.currentTimeMillis() + 3600_000))
            .claim("permissions", listOf("printer"))
            .claim("client_type", "unrestricted")
            .claim("restrictions", emptyMap<String, Any?>())
        val signedJwt = SignedJWT(header, claimsBuilder.build())
        signedJwt.sign(MACSigner(secret))

        val result = hmacVerifier.verify(signedJwt.serialize(), CallerContext(transport = "aidl"), "test-client")
        assertIs<VerificationResult.Success>(result)
        assertEquals(listOf("printer"), result.claims.permissions)
    }

    // ---------------------------------------------------------------------------------------------
    // Restrictions fail closed: an attribute the transport could not establish never satisfies one.
    // ---------------------------------------------------------------------------------------------

    private fun assertMismatch(result: VerificationResult) {
        assertIs<VerificationResult.Error>(result)
        assertEquals(ServiceKeyError.RESTRICTION_MISMATCH, result.error)
    }

    private val partnerPackage = "com.partner.posapp"
    private val partnerCert = "A1:B2:C3"

    @Test
    fun `a key restricted to package and cert refuses an android caller with no identity`() {
        val jwt = createTestJwt(clientType = "android", packageName = partnerPackage, certHash = partnerCert)
        for (transport in listOf("aidl", "intent")) {
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport), "test-client"))
        }
    }

    @Test
    fun `a package restriction is not satisfied by an unknown package`() {
        val jwt = createTestJwt(clientType = "android", packageName = partnerPackage)
        for (transport in listOf("aidl", "intent")) {
            // The certificate is known, the package is not.
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport, certHash = partnerCert), "test-client"))
        }
    }

    @Test
    fun `a cert restriction is not satisfied by an unknown signer`() {
        val jwt = createTestJwt(clientType = "android", certHash = partnerCert)
        for (transport in listOf("aidl", "intent")) {
            // The package is known, the signer could not be read.
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport, packageName = partnerPackage), "test-client"))
        }
    }

    @Test
    fun `a key restricted to package and cert needs both to be known`() {
        val jwt = createTestJwt(clientType = "android", packageName = partnerPackage, certHash = partnerCert)
        assertMismatch(verifier.verify(jwt, CallerContext(transport = "intent", packageName = partnerPackage), "test-client"))
        assertMismatch(verifier.verify(jwt, CallerContext(transport = "intent", certHash = partnerCert), "test-client"))
    }

    @Test
    fun `a matching android caller is accepted and a mismatching one is refused`() {
        val jwt = createTestJwt(clientType = "android", packageName = partnerPackage, certHash = partnerCert)
        for (transport in listOf("aidl", "intent")) {
            assertIs<VerificationResult.Success>(
                verifier.verify(jwt, CallerContext(transport = transport, packageName = partnerPackage, certHash = partnerCert), "test-client")
            )
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport, packageName = "com.other", certHash = partnerCert), "test-client"))
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport, packageName = partnerPackage, certHash = "FF:FF"), "test-client"))
        }
    }

    @Test
    fun `keys without an android restriction accept a caller with no identity`() {
        // unrestricted, and an android key restricted by client_id only: nothing for the verifier to compare
        for (jwt in listOf(createTestJwt(clientType = "unrestricted"), createTestJwt(clientType = "android", clientId = "test-client"))) {
            for (transport in listOf("aidl", "intent")) {
                assertIs<VerificationResult.Success>(verifier.verify(jwt, CallerContext(transport = transport), "test-client"))
            }
        }
    }

    @Test
    fun `an origin restricted key refuses a web caller without an Origin header`() {
        val jwt = createTestJwt(clientType = "web", origins = listOf("https://myapp.com"))
        for (transport in listOf("http", "ws")) {
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport), "test-client"))
        }
    }

    @Test
    fun `an origin restricted key accepts the listed Origin and refuses another`() {
        val jwt = createTestJwt(clientType = "web", origins = listOf("https://myapp.com", "https://other.com"))
        for (transport in listOf("http", "ws")) {
            val ok = verifier.verify(jwt, CallerContext(transport = transport, origin = "https://other.com"), "test-client")
            assertIs<VerificationResult.Success>(ok)
            assertEquals(listOf("https://myapp.com", "https://other.com"), ok.claims.origins)
            assertMismatch(verifier.verify(jwt, CallerContext(transport = transport, origin = "https://evil.com"), "test-client"))
        }
    }

    @Test
    fun `a literal Origin null header is a value, refused unless it is listed`() {
        val restricted = createTestJwt(clientType = "web", origins = listOf("https://myapp.com"))
        // file:// pages and sandboxed iframes send the string "null"
        assertMismatch(verifier.verify(restricted, CallerContext(transport = "http", origin = "null"), "test-client"))

        val listed = createTestJwt(clientType = "web", origins = listOf("null"))
        assertIs<VerificationResult.Success>(verifier.verify(listed, CallerContext(transport = "http", origin = "null"), "test-client"))
        assertMismatch(verifier.verify(listed, CallerContext(transport = "http"), "test-client"))
    }

    @Test
    fun `a web key without origins accepts a caller without Origin, as before`() {
        // Nothing to compare: such a key is not bound to a website (see auth.md).
        val jwt = createTestJwt(clientType = "web")
        for (transport in listOf("http", "ws")) {
            assertIs<VerificationResult.Success>(verifier.verify(jwt, CallerContext(transport = transport), "test-client"))
        }
    }

    @Test
    fun `an unrestricted key accepts web callers without Origin`() {
        val jwt = createTestJwt(clientType = "unrestricted")
        for (transport in listOf("http", "ws")) {
            assertIs<VerificationResult.Success>(verifier.verify(jwt, CallerContext(transport = transport), "test-client"))
        }
    }
}
