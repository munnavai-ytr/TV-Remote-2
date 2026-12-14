package com.example.nexremote.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [TvDeviceEntity::class, WaltonGroupEntity::class],
  version = 2,
  exportSchema = false,
)
abstract class NexRemoteDatabase : RoomDatabase() {
  abstract fun tvDeviceDao(): TvDeviceDao

  abstract fun waltonGroupDao(): WaltonGroupDao

  companion object {
    val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE devices ADD COLUMN bluetoothAddress TEXT")
        }
      }
  }
}
