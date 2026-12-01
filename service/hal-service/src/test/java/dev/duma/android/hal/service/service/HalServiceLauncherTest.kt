package dev.duma.android.hal.service.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HalServiceLauncherTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val services = shadowOf(app)

    @After
    fun reset() {
        HalServiceLauncher.onStarted()
    }

    @Test
    fun `stops a started service at once`() {
        HalServiceLauncher.start(app)
        assertNotNull(services.nextStartedService)
        assertFalse(HalServiceLauncher.onStarted())

        HalServiceLauncher.stop(app)
        assertNotNull(services.nextStoppedService)
    }

    @Test
    fun `puts off a stop that comes before the service has started`() {
        HalServiceLauncher.start(app)
        HalServiceLauncher.stop(app)
        assertNull("stopping now would kill the process", services.nextStoppedService)

        assertTrue(HalServiceLauncher.onStarted())
        assertFalse("only once", HalServiceLauncher.onStarted())
    }

    @Test
    fun `starting again cancels a put-off stop`() {
        HalServiceLauncher.start(app)
        HalServiceLauncher.stop(app)
        HalServiceLauncher.start(app)

        assertNotNull(services.nextStartedService)
        assertNull("already starting", services.nextStartedService)
        assertFalse(HalServiceLauncher.onStarted())
    }

    @Test
    fun `a stop after restarting a running service waits as well`() {
        HalServiceLauncher.start(app)
        HalServiceLauncher.onStarted()
        HalServiceLauncher.start(app)
        HalServiceLauncher.stop(app)

        assertNull(services.nextStoppedService)
        assertTrue(HalServiceLauncher.onStarted())
    }
}
