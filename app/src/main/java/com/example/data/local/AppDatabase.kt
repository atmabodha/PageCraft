package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DocumentEntity::class, ScanPageEntity::class, SavedSignatureEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropTopLeftX REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropTopLeftY REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropTopRightX REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropTopRightY REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropBottomRightX REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropBottomRightY REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropBottomLeftX REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN cropBottomLeftY REAL NOT NULL DEFAULT 1.0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN folderTag TEXT NOT NULL DEFAULT 'General'")
                db.execSQL("ALTER TABLE documents ADD COLUMN watermarkText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE documents ADD COLUMN showPageNumbers INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE scan_pages ADD COLUMN annotationsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_signatures (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        imagePath TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "pagecraft_scanner.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
