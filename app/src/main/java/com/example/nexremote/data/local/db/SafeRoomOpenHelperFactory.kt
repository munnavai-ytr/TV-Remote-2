package com.example.nexremote.data.local.db

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.nexremote.core.common.CrashReportStore

/**
 * Wraps Room's [SupportSQLiteOpenHelper] so that opening failures such as
 * "Room cannot verify the data integrity" ([IllegalStateException]) or [SQLiteException]
 * delete `nexremote.db` and retry once cleanly instead of crashing the app.
 */
class SafeRoomOpenHelperFactory(
  context: Context,
  private val delegateFactory: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
  private val appContext = context.applicationContext ?: context

  override fun create(
    configuration: SupportSQLiteOpenHelper.Configuration,
  ): SupportSQLiteOpenHelper {
    val initial = delegateFactory.create(configuration)
    return SafeRoomOpenHelper(appContext, delegateFactory, configuration, initial)
  }

  private class SafeRoomOpenHelper(
    private val appContext: Context,
    private val factory: SupportSQLiteOpenHelper.Factory,
    private val configuration: SupportSQLiteOpenHelper.Configuration,
    initialDelegate: SupportSQLiteOpenHelper,
  ) : SupportSQLiteOpenHelper {
    private val openLock = Any()
    @Volatile private var activeDelegate: SupportSQLiteOpenHelper = initialDelegate
    @Volatile private var walEnabled: Boolean? = null

    override val databaseName: String?
      get() = activeDelegate.databaseName

    override val writableDatabase: SupportSQLiteDatabase
      get() = openWithSingleRetry(writable = true)

    override val readableDatabase: SupportSQLiteDatabase
      get() = openWithSingleRetry(writable = false)

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
      walEnabled = enabled
      activeDelegate.setWriteAheadLoggingEnabled(enabled)
    }

    override fun close() {
      synchronized(openLock) {
        runCatching { activeDelegate.close() }
      }
    }

    private fun openWithSingleRetry(writable: Boolean): SupportSQLiteDatabase {
      synchronized(openLock) {
        val current = activeDelegate
        return try {
          if (writable) current.writableDatabase else current.readableDatabase
        } catch (err: Throwable) {
          if (err !is IllegalStateException && err !is SQLiteException) {
            throw err
          }
          CrashReportStore.recordHandledError("RoomDatabase", err, appContext)
          runCatching { current.close() }
          val dbName = configuration.name
          if (!dbName.isNullOrBlank()) {
            runCatching { appContext.deleteDatabase(dbName) }
          }
          val fresh = factory.create(configuration)
          walEnabled?.let { enabled ->
            runCatching { fresh.setWriteAheadLoggingEnabled(enabled) }
          }
          activeDelegate = fresh
          if (writable) fresh.writableDatabase else fresh.readableDatabase
        }
      }
    }
  }
}
