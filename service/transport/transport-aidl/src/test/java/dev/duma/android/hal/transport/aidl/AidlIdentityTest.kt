package dev.duma.android.hal.transport.aidl

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import dev.duma.android.hal.transport.core.TransportConfig
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val CERT = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x0A, 0x02, 0x82.toByte(), 0x01, 0x01, 0x00, 0x7F)

private fun signingInfoOf(vararg signers: ByteArray): SigningInfo =
    SigningInfo().also { shadowOf(it).setSignatures(signers.map { cert -> Signature(cert) }.toTypedArray()) }

private fun expectedHash(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

/** Pure pieces of the caller identity: the signer extractors per API level and the hash format. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AidlIdentityTest {

    private fun legacyInfo(vararg signatures: ByteArray?) = PackageInfo().apply {
        @Suppress("DEPRECATION")
        this.signatures = signatures.takeIf { it.isNotEmpty() }?.map { Signature(it) }?.toTypedArray()
    }

    private fun api28Info(vararg signers: ByteArray): PackageInfo {
        return PackageInfo().apply { signingInfo = signingInfoOf(*signers) }
    }

    @Test
    fun `certHashOf is uppercase colon separated SHA-256`() {
        val hash = assertNotNull(certHashOf(CERT))
        assertEquals(expectedHash(CERT), hash)
        assertEquals(32 * 3 - 1, hash.length)
        assertEquals(hash.uppercase(), hash)
        assertEquals("E3:B0:C4:42:98:FC:1C:14:9A:FB:F4:C8:99:6F:B9:24:27:AE:41:E4:64:9B:93:4C:A4:95:99:1B:78:52:B8:55", certHashOf(ByteArray(0)))
        assertNull(certHashOf(null))
    }

    @Test
    fun `legacy extractor takes the first signature`() {
        val other = byteArrayOf(1, 2, 3)
        assertEquals(expectedHash(CERT), certHashOf(firstSignerLegacy(legacyInfo(CERT, other))))
    }

    @Test
    fun `legacy extractor gives null for missing or empty signatures`() {
        assertNull(firstSignerLegacy(PackageInfo()))
        @Suppress("DEPRECATION")
        assertNull(firstSignerLegacy(PackageInfo().apply { signatures = emptyArray() }))
        assertNull(certHashOf(firstSignerLegacy(PackageInfo())))
    }

    @Test
    fun `api 28 extractor takes the first current signer`() {
        val other = byteArrayOf(1, 2, 3)
        assertEquals(expectedHash(CERT), certHashOf(firstSignerOfApi28(api28Info(CERT, other))))
    }

    @Test
    fun `api 28 extractor gives null without signing info or signers`() {
        assertNull(firstSignerOfApi28(PackageInfo()))
        assertNull(firstSignerOfApi28(api28Info()))
    }

    @Test
    fun `a linkage error or exception in the lookup gives a null hash instead of escaping`() {
        for (failure in listOf<Throwable>(NoSuchFieldError("signingInfo"), NoSuchMethodError("getApkContentsSigners"), SecurityException("denied"))) {
            val pm = mockk<PackageManager> {
                every { getPackagesForUid(UID) } returns arrayOf(PACKAGE)
                every { getPackageInfo(PACKAGE, any<Int>()) } throws failure
            }
            val context = mockk<Context> { every { packageManager } returns pm }
            val caller = identifyCaller(context, UID)
            assertEquals(PACKAGE, caller.packageName)
            assertNull(caller.certHash)
            assertEquals(UID, caller.callingUid)
        }
    }

    @Test
    fun `both extractors give the same hash for the same certificate`() {
        assertEquals(
            certHashOf(firstSignerOfApi28(api28Info(CERT))),
            certHashOf(firstSignerLegacy(legacyInfo(CERT)))
        )
    }
}

private const val UID = 10_321
private const val PACKAGE = "com.example.caller"

/**
 * Opens a session through the real default [AidlEnvironment] (so the real [identifyCaller]), with the
 * calling app registered in the shadow PackageManager, and returns the identity the session captured.
 */
private fun identityCapturedByOpenSession(): dev.duma.android.hal.transport.core.CallerContext {
    val context: Context = ApplicationProvider.getApplicationContext()
    shadowOf(context.packageManager).installPackage(PackageInfo().apply {
        packageName = PACKAGE
        applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = PACKAGE; uid = UID }
        @Suppress("DEPRECATION")
        signatures = arrayOf(Signature(CERT))
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            signingInfo = signingInfoOf(CERT)
        }
    })
    val transport = AidlTransport(AidlEnvironment(callingUid = { UID }))
    transport.start(FakeHandler(), TransportConfig(context = context))
    try {
        val session = transport.binder.let { it as dev.duma.android.hal.client.contract.IHalService }
            .openSession(FakeCallback()) as AidlSession
        return session.caller
    } finally {
        transport.stop()
    }
}

/** A device that has `GET_SIGNING_CERTIFICATES` but not `PackageInfo.signingInfo`: Android 8.1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class AidlIdentityApi27Test {
    @Test
    fun `openSession identifies the caller and no Error escapes`() {
        val caller = identityCapturedByOpenSession()
        assertEquals(PACKAGE, caller.packageName)
        assertEquals(expectedHash(CERT), caller.certHash)
    }
}

/** The lowest supported level, Android 7.0. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class AidlIdentityApi24Test {
    @Test
    fun `openSession identifies the caller and no Error escapes`() {
        val caller = identityCapturedByOpenSession()
        assertEquals(PACKAGE, caller.packageName)
        assertEquals(expectedHash(CERT), caller.certHash)
    }
}

/** The 28+ path must keep producing the same hash for the same certificate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AidlIdentityApi34Test {
    @Test
    fun `openSession identifies the caller through signingInfo`() {
        val caller = identityCapturedByOpenSession()
        assertEquals(PACKAGE, caller.packageName)
        assertEquals(expectedHash(CERT), caller.certHash)
    }
}
