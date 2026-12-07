package dev.duma.android.hal.service.auth

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database of the service: session tokens ([TokenEntity], [TokenDao]) and the access request log
 * ([AccessRequestEntity], [AccessRequestDao]). Schemas are exported to `schemas/` for the migration test.
 *
 * One instance per process ([get]): the service and the UI must share it, or Room's change flows would
 * not see each other's writes.
 */
@Database(entities = [TokenEntity::class, AccessRequestEntity::class], version = 2, exportSchema = true)
abstract class TokenDatabase : RoomDatabase() {
    abstract fun tokenDao(): TokenDao
    abstract fun accessRequestDao(): AccessRequestDao

    companion object {
        const val NAME = "hal-tokens"

        /** Version 2 adds the access request log; the tokens table is untouched. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `access_requests` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`requestedAt` INTEGER NOT NULL, `clientId` TEXT NOT NULL, `packageName` TEXT, `origin` TEXT, " +
                        "`permissions` TEXT NOT NULL, `decision` TEXT NOT NULL, `channel` TEXT NOT NULL, `waitedMs` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_access_requests_requestedAt` ON `access_requests` (`requestedAt`)")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2)

        @Volatile private var instance: TokenDatabase? = null

        fun get(context: Context): TokenDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TokenDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
                .also { instance = it }
        }
    }
}
