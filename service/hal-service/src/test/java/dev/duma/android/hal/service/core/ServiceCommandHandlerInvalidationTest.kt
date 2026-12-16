package dev.duma.android.hal.service.core

import dev.duma.android.hal.service.auth.TokenInvalidations
import dev.duma.android.hal.service.auth.TokenManager
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The handler hands transports the token-invalidation hook backed by the [TokenManager]. */
class ServiceCommandHandlerInvalidationTest {

    @Test
    fun `listener registered on the handler sees revocations and stops after close`() = runTest {
        val dao = mockk<dev.duma.android.hal.service.auth.TokenDao>(relaxed = true)
        coEvery { dao.deleteAllOfClient(any()) } returns emptyList()
        val manager = TokenManager(dao, TokenInvalidations())
        val handler = ServiceCommandHandler(
            authManager = mockk(relaxed = true),
            tokenManager = manager,
            pluginRegistry = mockk(relaxed = true),
            transportRegistry = mockk(relaxed = true),
            experimentalConfig = mockk(relaxed = true)
        )
        val seen = mutableListOf<Pair<String, String>>()
        val subscription = handler.addTokenInvalidationListener { t, r -> seen += t to r }

        manager.revokeToken("abc")
        subscription.close()
        manager.revokeToken("def")

        assertEquals(listOf("abc" to "token_revoked"), seen)
    }
}
