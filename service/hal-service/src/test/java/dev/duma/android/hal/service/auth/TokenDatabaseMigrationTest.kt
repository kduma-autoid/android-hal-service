package dev.duma.android.hal.service.auth

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Version 1 -> 2 adds the access request log and must keep every token (spec: never destroy token data). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TokenDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), TokenDatabase::class.java)

    @Test fun `migrating 1 to 2 keeps the tokens and creates an empty request log`() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL(
                "INSERT INTO tokens (token, clientId, clientType, permissions, grantedBy, grantedAt, expiresAt, boundPackageName, boundCertHash, boundOrigin, clientInfo) " +
                    "VALUES ('abc123', 'Acme Cashier', 'android', 'printer,scale', 'user', 1700000000000, NULL, 'com.acme.cashier', NULL, NULL, '{}')",
            )
            execSQL(
                "INSERT INTO tokens (token, clientId, clientType, permissions, grantedBy, grantedAt, expiresAt, boundPackageName, boundCertHash, boundOrigin, clientInfo) " +
                    "VALUES ('def456', 'pos-frontend', 'web', '*', 'developer_key:dev-42', 1700000100000, 1800000000000, NULL, NULL, 'https://pos.example', '{}')",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate("migration-test", 2, true, TokenDatabase.MIGRATION_1_2)
        db.query("SELECT clientId, token, permissions, boundPackageName, boundOrigin FROM tokens ORDER BY id").use { c ->
            assertEquals(2, c.count)
            c.moveToFirst()
            assertEquals("Acme Cashier", c.getString(0))
            assertEquals("abc123", c.getString(1))
            assertEquals("printer,scale", c.getString(2))
            assertEquals("com.acme.cashier", c.getString(3))
            c.moveToNext()
            assertEquals("pos-frontend", c.getString(0))
            assertEquals("https://pos.example", c.getString(4))
        }
        db.query("SELECT COUNT(*) FROM access_requests").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
    }

    @Test fun `a migrated database accepts request log entries through Room`() {
        helper.createDatabase("migration-test-2", 1).close()
        helper.runMigrationsAndValidate("migration-test-2", 2, true, TokenDatabase.MIGRATION_1_2).close()

        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val room = androidx.room.Room.databaseBuilder(app, TokenDatabase::class.java, "migration-test-2")
            .addMigrations(*TokenDatabase.MIGRATIONS).allowMainThreadQueries().build()
        runBlocking {
            room.accessRequestDao().insert(
                AccessRequestEntity(requestedAt = 1, clientId = "c", packageName = null, origin = null, permissions = "*", decision = "TimedOut", channel = "None", waitedMs = 5),
            )
            assertEquals(1, room.accessRequestDao().getAll().size)
            assertTrue(room.tokenDao().getAll().isEmpty())
        }
        room.close()
    }
}
