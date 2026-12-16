package dev.duma.android.hal.client.bridge

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.generated.HalGeneratedPlugins
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalBridgeInitProviderTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        HalGeneratedPlugins.installs.clear()
        HalBridgeInitProvider.resetForTest()
    }

    @Test
    fun installsGeneratedPluginsWithTheApplication() {
        assertTrue(HalBridgeInitProvider.installGeneratedPlugins(app, HalBridgeInitProvider.GENERATED_CLASS, javaClass.classLoader, AtomicBoolean()))
        assertEquals(1, HalGeneratedPlugins.installs.size)
        assertSame(app, HalGeneratedPlugins.installs.single())
    }

    @Test
    fun absentClassIsANoOp() {
        assertFalse(HalBridgeInitProvider.installGeneratedPlugins(app, "dev.duma.android.hal.generated.DoesNotExist", javaClass.classLoader, AtomicBoolean()))
        assertTrue(HalGeneratedPlugins.installs.isEmpty())
    }

    @Test
    fun missingInstallMethodDoesNotCrash() {
        // java.lang.String exists but has no install(Application)
        assertFalse(HalBridgeInitProvider.installGeneratedPlugins(app, "java.lang.String", javaClass.classLoader, AtomicBoolean()))
    }

    @Test
    fun installIsIdempotent() {
        val flag = AtomicBoolean()
        assertTrue(HalBridgeInitProvider.installGeneratedPlugins(app, HalBridgeInitProvider.GENERATED_CLASS, javaClass.classLoader, flag))
        assertFalse(HalBridgeInitProvider.installGeneratedPlugins(app, HalBridgeInitProvider.GENERATED_CLASS, javaClass.classLoader, flag))
        assertEquals(1, HalGeneratedPlugins.installs.size)
    }

    @Test
    fun throwingInstallIsSwallowed() {
        ThrowingPlugins.reset()
        assertFalse(HalBridgeInitProvider.installGeneratedPlugins(app, ThrowingPlugins::class.java.name, javaClass.classLoader, AtomicBoolean()))
        assertEquals(1, ThrowingPlugins.calls)
    }

    @Test
    fun providerOnCreateInstallsOnce() {
        Robolectric.buildContentProvider(HalBridgeInitProvider::class.java).create()
        assertEquals(1, HalGeneratedPlugins.installs.size)
        Robolectric.buildContentProvider(HalBridgeInitProvider::class.java).create()
        assertEquals(1, HalGeneratedPlugins.installs.size)
    }

    object ThrowingPlugins {
        var calls = 0
        fun reset() { calls = 0 }

        @JvmStatic
        fun install(application: Application) {
            calls++
            error("boom")
        }
    }
}
