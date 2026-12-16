package dev.duma.android.hal.service.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.service.auth.AuthManager
import dev.duma.android.hal.service.auth.TokenManager
import dev.duma.android.hal.service.auth.TokenRequest
import dev.duma.android.hal.service.auth.TokenResponse
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.TransportRegistry
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `requestedPermissions` is validated by the handler, so every transport (HTTP, AIDL, WS, Intent) answers alike. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServiceCommandHandlerRequestTokenTest {
    private val caller = CallerContext(transport = "http")
    private val seen = mutableListOf<TokenRequest>()
    private var response: TokenResponse = TokenResponse.Success("t", listOf("x"), null)

    private val handler: ServiceCommandHandler = run {
        val auth = mockk<AuthManager>()
        coEvery { auth.requestToken(any(), any()) } answers { seen += firstArg<TokenRequest>(); response }
        ServiceCommandHandler(
            authManager = auth,
            tokenManager = mockk<TokenManager>(relaxed = true),
            pluginRegistry = PluginRegistry(),
            transportRegistry = TransportRegistry(),
            experimentalConfig = ExperimentalConfig(ApplicationProvider.getApplicationContext<Context>())
        )
    }

    private suspend fun call(permissions: String?): CommandResult {
        val field = permissions?.let { ""","requestedPermissions":$it""" } ?: ""
        return handler.requestToken("""{"clientId":"app"$field}""", caller)
    }

    private fun assertBadRequest(r: CommandResult) {
        assertTrue(r.toString(), r is CommandResult.Failure && r.code == "bad_request")
        assertTrue(seen.isEmpty())
    }

    @Test fun `a JSON null requestedPermissions counts as absent`() = runTest {
        assertTrue(call("null") is CommandResult.Success)
        assertNull(seen.single().requestedPermissions)
    }

    @Test fun `a string requestedPermissions is bad_request`() = runTest { assertBadRequest(call("\"printer\"")) }

    @Test fun `an empty requestedPermissions array is bad_request`() = runTest { assertBadRequest(call("[]")) }

    @Test fun `blank or non-string elements are bad_request`() = runTest {
        assertBadRequest(call("[\"\"]"))
        assertBadRequest(call("[1]"))
    }

    @Test fun `duplicates are removed`() = runTest {
        assertTrue(call("""["a","b","a"]""") is CommandResult.Success)
        assertEquals(listOf("a", "b"), seen.single().requestedPermissions)
    }

    @Test fun `absent requestedPermissions asks for everything`() = runTest {
        call(null)
        assertNull(seen.single().requestedPermissions)
    }

    @Test fun `shutdown of the consent flow is reported as unavailable`() = runTest {
        response = TokenResponse.Error("unavailable", "HAL Service is shutting down")
        val r = call(null) as CommandResult.Failure
        assertEquals(CommandResult.ErrorType.UNAVAILABLE, r.type)
    }
}
