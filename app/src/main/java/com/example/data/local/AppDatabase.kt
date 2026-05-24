package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        UserEntity::class,
        CheckpointEntity::class,
        FindingEntity::class,
        SosAlertEntity::class,
        NotificationEntity::class,
        VesselEntity::class,
        VesselDocumentEntity::class,
        HistoryShiftEntity::class,
        ShiftStateEntity::class,
        FindingUpdateEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun checkpointDao(): CheckpointDao
    abstract fun findingDao(): FindingDao
    abstract fun sosAlertDao(): SosAlertDao
    abstract fun notificationDao(): NotificationDao
    abstract fun vesselDao(): VesselDao
    abstract fun vesselDocumentDao(): VesselDocumentDao
    abstract fun historyShiftDao(): HistoryShiftDao
    abstract fun shiftStateDao(): ShiftStateDao
    abstract fun findingUpdateDao(): FindingUpdateDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Tidak ada perubahan tabel; versi dinaikkan untuk mengganti destructive migration
                // dengan jalur migrasi eksplisit sebelum aplikasi digunakan production.
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Users table: admin state tracking
                database.execSQL("ALTER TABLE users ADD COLUMN adminStateDirty INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE users ADD COLUMN adminStateUpdatedAt INTEGER NOT NULL DEFAULT 0")

                // Findings table: sync identity and multi-photo
                database.execSQL("ALTER TABLE findings ADD COLUMN clientId TEXT DEFAULT NULL")
                database.execSQL("ALTER TABLE findings ADD COLUMN remoteId TEXT DEFAULT NULL")
                database.execSQL("ALTER TABLE findings ADD COLUMN reporterName TEXT DEFAULT NULL")
                database.execSQL("ALTER TABLE findings ADD COLUMN photoPathsJson TEXT DEFAULT NULL")

                // Checkpoints table: multi-photo
                database.execSQL("ALTER TABLE checkpoints ADD COLUMN photoPathsJson TEXT DEFAULT NULL")

                // Finding updates table
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS finding_updates (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        clientId TEXT NOT NULL,
                        findingClientId TEXT NOT NULL,
                        text TEXT NOT NULL,
                        photoPath TEXT DEFAULT NULL,
                        operatorName TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        isCloseAction INTEGER NOT NULL DEFAULT 0,
                        isSynced INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_finding_updates_findingClientId ON finding_updates(findingClientId)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                System.loadLibrary("sqlcipher")
                val passphrase = DatabaseKeyProvider.getOrCreatePassphrase(context.applicationContext)
                val factory = SupportOpenHelperFactory(passphrase)
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "smartpatrol_database"
                )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_7_8, MIGRATION_8_9)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
