package dev.duma.android.hal.transport.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.security.MessageDigest

private val CERT = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x0A, 0x02, 0x82.toByte(), 0x01, 0x01, 0x00, 0x7F)
private const val PACKAGE = "com.example.caller"

private fun signingInfoOf(vararg signers: ByteArray): SigningInfo =
    SigningInfo().also { shadowOf(it).setSignatures(signers.map { cert -> Signature(cert) }.toTypedArray()) }

private fun expectedHash(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

/** Registers [PACKAGE] with [CERT] in the shadow PackageManager, with the signature fields of every API level. */
private fun installCaller(context: Context, cert: ByteArray = CERT) {
    shadowOf(context.packageManager).installPackage(PackageInfo().apply {
        packageName = PACKAGE
        applicationInfo = ApplicationInfo().apply { packageName = PACKAGE }
        @Suppress("DEPRECATION")
        signatures = arrayOf(Signature(cert))
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            signingInfo = signingInfoOf(cert)
        }
    })
}

/** Pure pieces of the caller identity: the signer extractors per API level and the hash format. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallerIdentityTest {

    private fun legacyInfo(vararg signatures: ByteArray?) = PackageInfo().apply {
        @Suppress("DEPRECATION")
        this.signatures = signatures.takeIf { it.isNotEmpty() }?.map { Signature(it) }?.toTypedArray()
    }

    private fun api28Info(vararg signers: ByteArray): PackageInfo {
        return PackageInfo().apply { signingInfo = signingInfoOf(*signers) }
    }

    @Test
    fun `certHashOf is uppercase colon separated SHA-256`() {
        val hash = requireNotNull(CallerIdentity.certHashOf(CERT))
        assertEquals(expectedHash(CERT), hash)
        assertEquals(32 * 3 - 1, hash.length)
        assertEquals(hash.uppercase(), hash)
        assertEquals(
            "E3:B0:C4:42:98:FC:1C:14:9A:FB:F4:C8:99:6F:B9:24:27:AE:41:E4:64:9B:93:4C:A4:95:99:1B:78:52:B8:55",
            CallerIdentity.certHashOf(ByteArray(0))
        )
        assertNull(CallerIdentity.certHashOf(null as ByteArray?))
    }

    @Test
    fun `legacy extractor takes the first signature`() {
        val other = byteArrayOf(1, 2, 3)
        assertEquals(expectedHash(CERT), CallerIdentity.certHashOf(CallerIdentity.firstSignerLegacy(legacyInfo(CERT, other))))
    }

    @Test
    fun `legacy extractor gives null for missing or empty signatures`() {
        assertNull(CallerIdentity.firstSignerLegacy(PackageInfo()))
        @Suppress("DEPRECATION")
        assertNull(CallerIdentity.firstSignerLegacy(PackageInfo().apply { signatures = emptyArray() }))
        assertNull(CallerIdentity.certHashOf(CallerIdentity.firstSignerLegacy(PackageInfo())))
    }

    @Test
    fun `api 28 extractor takes the first current signer`() {
        val other = byteArrayOf(1, 2, 3)
        assertEquals(expectedHash(CERT), CallerIdentity.certHashOf(CallerIdentity.firstSignerOfApi28(api28Info(CERT, other))))
    }

    @Test
    fun `api 28 extractor gives null without signing info or signers`() {
        assertNull(CallerIdentity.firstSignerOfApi28(PackageInfo()))
        assertNull(CallerIdentity.firstSignerOfApi28(api28Info()))
    }

    @Test
    fun `both extractors give the same hash for the same certificate`() {
        assertEquals(
            CallerIdentity.certHashOf(CallerIdentity.firstSignerOfApi28(api28Info(CERT))),
            CallerIdentity.certHashOf(CallerIdentity.firstSignerLegacy(legacyInfo(CERT)))
        )
    }

    @Test
    fun `a linkage error or exception in the lookup gives a null hash instead of escaping`() {
        for (failure in listOf<Throwable>(NoSuchFieldError("signingInfo"), NoSuchMethodError("getApkContentsSigners"), SecurityException("denied"))) {
            val pm = mockk<PackageManager> { every { getPackageInfo(PACKAGE, any<Int>()) } throws failure }
            val context = mockk<Context> { every { packageManager } returns pm }
            assertNull(CallerIdentity.certHashOf(context, PACKAGE))
        }
    }

    @Test
    fun `an unknown package gives a null hash`() {
        assertNull(CallerIdentity.certHashOf(ApplicationProvider.getApplicationContext(), "com.example.missing"))
    }

    @Test
    fun `the lookup through the PackageManager gives the hash of the first signer`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installCaller(context)
        assertEquals(expectedHash(CERT), CallerIdentity.certHashOf(context, PACKAGE))
    }
}

/** A device that has `GET_SIGNING_CERTIFICATES` but not `PackageInfo.signingInfo`: Android 8.1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class CallerIdentityApi27Test {
    @Test
    fun `the lookup uses the legacy signatures and no Error escapes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installCaller(context)
        assertEquals(expectedHash(CERT), CallerIdentity.certHashOf(context, PACKAGE))
    }
}

/** The lowest supported level, Android 7.0. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class CallerIdentityApi24Test {
    @Test
    fun `the lookup uses the legacy signatures and no Error escapes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        installCaller(context)
        assertEquals(expectedHash(CERT), CallerIdentity.certHashOf(context, PACKAGE))
    }
}
