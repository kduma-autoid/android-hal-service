package dev.duma.android.hal.service.auth

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.transport.core.CallerContext
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Assert.*

/**
 * Tests for [TokenManager] — token creation, validation with binding checks,
 * expiration, and revocation. Uses Robolectric with in-memory Room database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TokenManagerTest {

    private lateinit var db: TokenDatabase
    private lateinit var manager: TokenManager

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TokenDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        manager = TokenManager(db.tokenDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `create and validate token`() = runTest {
        val token = manager.createToken(
            clientId = "test-app",
            permissions = listOf("printer"),
            grantedBy = "developer_key",
            duration = "permanent",
            boundPackageName = "com.test.app",
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.validateToken(token.token, CallerContext(
            transport = "aidl", packageName = "com.test.app"
        ))
        assertNotNull(result)
        assertEquals("test-app", result!!.clientId)
    }

    @Test
    fun `token binding rejects wrong package`() = runTest {
        val token = manager.createToken(
            clientId = "test-app",
            permissions = listOf("printer"),
            grantedBy = "developer_key",
            duration = "permanent",
            boundPackageName = "com.test.app",
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.validateToken(token.token, CallerContext(
            transport = "aidl", packageName = "com.evil.app"
        ))
        assertNull(result)
    }

    @Test
    fun `token binding rejects wrong origin`() = runTest {
        val token = manager.createToken(
            clientId = "web-app",
            permissions = listOf("scanner"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = "https://myapp.com"
        )

        val result = manager.validateToken(token.token, CallerContext(
            transport = "ws", origin = "https://evil.com"
        ))
        assertNull(result)
    }

    @Test
    fun `expired token is rejected`() = runTest {
        val token = manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "day",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        db.tokenDao().updateExpiry(token.token, System.currentTimeMillis() - 1000)

        val result = manager.validateToken(token.token, CallerContext(transport = "http"))
        assertNull(result)
    }

    @Test
    fun `revoke token`() = runTest {
        val token = manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "developer_key",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        manager.revokeToken(token.token)

        val result = manager.validateToken(token.token, CallerContext(transport = "http"))
        assertNull(result)
    }

    @Test
    fun `unrestricted token works from any context`() = runTest {
        val token = manager.createToken(
            clientId = "unrestricted",
            permissions = listOf("printer"),
            grantedBy = "developer_key",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        assertNotNull(manager.validateToken(token.token, CallerContext(
            transport = "aidl", packageName = "com.any.app"
        )))
        assertNotNull(manager.validateToken(token.token, CallerContext(
            transport = "ws", origin = "https://any.com"
        )))
    }

    @Test
    fun `findExistingToken returns matching token`() = runTest {
        val token = manager.createToken(
            clientId = "test-app",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = "com.test.app",
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test-app",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = "com.test.app",
            boundCertHash = null,
            boundOrigin = null
        )
        assertNotNull(result)
        assertEquals(token.token, result!!.token)
    }

    @Test
    fun `findExistingToken returns null when no match`() = runTest {
        val result = manager.findExistingToken(
            clientId = "nonexistent",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNull(result)
    }

    @Test
    fun `findExistingToken ignores expired tokens`() = runTest {
        val token = manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "day",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        db.tokenDao().updateExpiry(token.token, System.currentTimeMillis() - 1000)

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNull(result)
    }

    @Test
    fun `findExistingToken with wildcard covers specific request`() = runTest {
        manager.createToken(
            clientId = "test",
            permissions = listOf("*"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNotNull(result)
    }

    @Test
    fun `findExistingToken with subset permissions returns null`() = runTest {
        manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer", "scanner"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNull(result)
    }

    @Test
    fun `findExistingToken with superset permissions returns match`() = runTest {
        manager.createToken(
            clientId = "test",
            permissions = listOf("printer", "scanner"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNotNull(result)
    }

    @Test
    fun `findExistingToken rejects wrong binding`() = runTest {
        manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = "com.test.app",
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = "com.other.app",
            boundCertHash = null,
            boundOrigin = null
        )
        assertNull(result)
    }

    @Test
    fun `findExistingToken with prefix permission matching`() = runTest {
        manager.createToken(
            clientId = "test",
            permissions = listOf("printer"),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer.status"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNotNull(result)
    }

    @Test
    fun `a token minted with no permissions is not reused for any request`() = runTest {
        // Stored as "", which split(",") turns into [""] — an entry that startsWith-matches anything.
        val empty = manager.createToken(
            clientId = "test",
            permissions = emptyList(),
            grantedBy = "user",
            duration = "permanent",
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertTrue(empty.permissionList.isEmpty())

        val result = manager.findExistingToken(
            clientId = "test",
            grantedBy = "user",
            requiredPermissions = listOf("printer"),
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        assertNull(result)
    }

    // --- invalidation listeners (revocation must reach sessions that keep the token in memory) ---

    private suspend fun mint(manager: TokenManager, clientId: String) = manager.createToken(
        clientId = clientId, permissions = listOf("*"), grantedBy = "user", duration = "permanent",
        boundPackageName = null, boundCertHash = null, boundOrigin = null
    )

    @Test
    fun `revokeToken notifies listeners with token_revoked`() = runTest {
        val hub = TokenInvalidations()
        val m = TokenManager(db.tokenDao(), hub)
        val seen = mutableListOf<Pair<String, String>>()
        m.addInvalidationListener { t, r -> seen += t to r }
        val token = mint(m, "app")

        m.revokeToken(token.token)

        assertEquals(listOf(token.token to "token_revoked"), seen)
        assertNull(m.validateToken(token.token, CallerContext(transport = "aidl")))
    }

    @Test
    fun `revokeAllForClient notifies once per deleted token and leaves other clients`() = runTest {
        val hub = TokenInvalidations()
        val m = TokenManager(db.tokenDao(), hub)
        val seen = mutableListOf<String>()
        m.addInvalidationListener { t, _ -> seen += t }
        val a1 = mint(m, "a")
        val a2 = mint(m, "a")
        val b = mint(m, "b")

        m.revokeAllForClient("a")

        assertEquals(setOf(a1.token, a2.token), seen.toSet())
        assertEquals(2, seen.size)
        assertNotNull(m.validateToken(b.token, CallerContext(transport = "aidl")))
    }

    @Test
    fun `closed and throwing listeners do not affect the others`() = runTest {
        val hub = TokenInvalidations()
        val m = TokenManager(db.tokenDao(), hub)
        val seen = mutableListOf<String>()
        m.addInvalidationListener { _, _ -> throw IllegalStateException("boom") }
        val closed = m.addInvalidationListener { t, _ -> seen += "closed:$t" }
        m.addInvalidationListener { t, _ -> seen += t }
        closed.close()
        val token = mint(m, "app")

        m.revokeToken(token.token)

        assertEquals(listOf(token.token), seen)
    }

    @Test
    fun `dashboard revocation reaches the shared hub`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = TokenDatabase.get(context).tokenDao()
        val entity = TokenManager(dao).createToken(
            clientId = "app", permissions = listOf("*"), grantedBy = "user", duration = "permanent",
            boundPackageName = null, boundCertHash = null, boundOrigin = null
        )
        val seen = mutableListOf<Pair<String, String>>()
        val sub = TokenInvalidations.shared.add { t, r -> seen += t to r }
        try {
            val id = dao.getAll().single { it.token == entity.token }.id
            dev.duma.android.hal.service.ui.access.AndroidAccessBackend(context).revoke(id)
        } finally {
            sub.close()
        }
        assertEquals(listOf(entity.token to "token_revoked"), seen)
        assertNull(dao.getByToken(entity.token))
    }

    @Test
    fun `deleteAllOfClient returns exactly the deleted tokens in one transaction`() = runTest {
        val m = TokenManager(db.tokenDao(), TokenInvalidations())
        val a1 = mint(m, "a")
        val a2 = mint(m, "a")
        val b = mint(m, "b")

        val deleted = db.tokenDao().deleteAllOfClient("a")

        assertEquals(setOf(a1.token, a2.token), deleted.toSet())
        assertEquals(listOf(b.token), db.tokenDao().getAll().map { it.token })
        assertTrue(db.tokenDao().deleteAllOfClient("a").isEmpty())
    }

    @Test
    fun `concurrent findOrCreateToken for the same grant creates exactly one row`() = kotlinx.coroutines.runBlocking {
        val m = TokenManager(db.tokenDao(), TokenInvalidations())
        val tokens = (1..24).map {
            async(kotlinx.coroutines.Dispatchers.Default) {
                m.findOrCreateToken("app", listOf("printer"), "user", "day", "com.acme", "cert", null).token
            }
        }.map { it.await() }

        assertEquals(1, tokens.toSet().size)
        assertEquals(1, db.tokenDao().getAll().size)
    }

    @Test
    fun `findOrCreateToken returns a sufficient existing grant and creates for another caller`() = runTest {
        val m = TokenManager(db.tokenDao(), TokenInvalidations())
        val wide = m.findOrCreateToken("app", listOf("*"), "user", "permanent", "com.acme", null, null)
        val narrow = m.findOrCreateToken("app", listOf("printer"), "user", "day", "com.acme", null, null)
        val other = m.findOrCreateToken("app", listOf("printer"), "user", "day", "com.other", null, null)

        assertEquals(wide.token, narrow.token)
        assertNotEquals(wide.token, other.token)
        assertEquals(2, db.tokenDao().getAll().size)
    }
}
