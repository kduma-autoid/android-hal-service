package dev.duma.android.hal.service.auth

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccessRequestLogTest {
    private lateinit var db: TokenDatabase
    private var now = 1_000_000_000_000L
    private lateinit var log: AccessRequestLog

    private val day = 24L * 60 * 60 * 1000

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TokenDatabase::class.java)
            .allowMainThreadQueries().build()
        log = AccessRequestLog(db.accessRequestDao()) { now }
    }

    @After fun tearDown() = db.close()

    private suspend fun record(at: Long = now, decision: AccessDecision = AccessDecision.Denied, client: String = "app") =
        log.record(at, client, "com.acme", null, listOf("printer.print", "scale.read"), decision, GrantChannel.Overlay)

    @Test fun `records who asked, for what, the outcome and the channel`() = runBlocking {
        now += 12_000
        log.record(now - 12_000, "Acme", "com.acme", "https://acme.example", listOf("printer.print", "scale.read"), AccessDecision.AllowedToday, GrantChannel.Activity)
        val e = db.accessRequestDao().getAll().single()
        assertEquals("Acme", e.clientId)
        assertEquals("com.acme", e.packageName)
        assertEquals("https://acme.example", e.origin)
        assertEquals("printer.print,scale.read", e.permissions)
        assertEquals(AccessDecision.AllowedToday, e.decisionEnum)
        assertEquals(GrantChannel.Activity, e.channelEnum)
        assertEquals(12_000, e.waitedMs)
    }

    @Test fun `asking for everything is stored as a star`() = runBlocking {
        log.record(now, "app", null, null, null, AccessDecision.Denied, GrantChannel.Overlay)
        assertEquals("*", db.accessRequestDao().getAll().single().permissions)
    }

    @Test fun `keeps only the newest entries up to the limit`() = runBlocking {
        repeat(AccessRequestLog.MAX_ENTRIES + 10) { i -> record(at = now - (AccessRequestLog.MAX_ENTRIES + 10 - i) * 1000L, client = "c$i") }
        val all = db.accessRequestDao().getAll()
        assertEquals(AccessRequestLog.MAX_ENTRIES, all.size)
        assertEquals("c${AccessRequestLog.MAX_ENTRIES + 9}", all.first().clientId)
        assertFalse(all.any { it.clientId == "c0" })
    }

    @Test fun `drops entries older than thirty days when the next one is recorded`() = runBlocking {
        record(at = now - 31 * day, client = "old")
        record(at = now - 29 * day, client = "recent")
        record(at = now, client = "new")
        assertEquals(listOf("new", "recent"), db.accessRequestDao().getAll().map { it.clientId })
    }

    @Test fun `counts requests nobody saw within a window`() = runBlocking {
        record(at = now - 2 * day, decision = AccessDecision.NotShown)
        record(at = now - 1000, decision = AccessDecision.NotShown)
        record(at = now - 1000, decision = AccessDecision.TimedOut)
        assertEquals(1, db.accessRequestDao().countNotShownSince(now - day))
        assertEquals(2, db.accessRequestDao().countNotShownSince(now - 3 * day))
    }

    @Test fun `tells the widget after a stored entry, and a failing hook does not matter`() = runBlocking {
        var told = 0
        AccessRequestLog(db.accessRequestDao(), onRecorded = { told++ }) { now }.record(now, "a", null, null, null, AccessDecision.Denied, GrantChannel.Overlay)
        assertEquals(1, told)
        AccessRequestLog(db.accessRequestDao(), onRecorded = { error("widget") }) { now }.record(now, "b", null, null, null, AccessDecision.Denied, GrantChannel.Overlay)
        assertEquals(2, db.accessRequestDao().getAll().size)
    }

    @Test fun `getRecent returns the newest first and honours the limit`() = runBlocking {
        listOf("a", "b", "c", "d").forEachIndexed { i, c -> record(at = now + i, client = c) }
        assertEquals(listOf("d", "c", "b"), db.accessRequestDao().getRecent(3).map { it.clientId })
    }

    @Test fun `a failing database does not fail the caller`() = runBlocking {
        val broken = object : AccessRequestDao by db.accessRequestDao() {
            override suspend fun insert(entity: AccessRequestEntity): Long = throw IllegalStateException("disk full")
        }
        AccessRequestLog(broken) { now }.record(now, "app", null, null, null, AccessDecision.Denied, GrantChannel.Overlay)
        assertEquals(0, db.accessRequestDao().getAll().size)
    }

    @Test fun `client supplied strings and the permission list are bounded`() = runBlocking {
        val huge = "y".repeat(100_000)
        val perms = List(500) { "p$it.${huge}" }
        log.record(now, huge, huge, huge, perms, AccessDecision.Denied, GrantChannel.Overlay)
        val e = db.accessRequestDao().getAll().single()
        assertEquals(AccessRequestLog.MAX_FIELD, e.clientId.length)
        assertEquals(AccessRequestLog.MAX_FIELD, e.packageName!!.length)
        assertEquals(AccessRequestLog.MAX_FIELD, e.origin!!.length)
        val stored = e.permissions.split(",")
        assertEquals(AccessRequestLog.MAX_PERMISSIONS, stored.size)
        assertTrue(stored.all { it.length == AccessRequestLog.MAX_FIELD })
    }
}
