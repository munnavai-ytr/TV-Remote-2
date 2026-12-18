package com.example.nexremote

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.example.BuildConfig
import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.BluetoothHidService
import com.example.nexremote.core.common.CrashReportStore
import com.example.nexremote.data.local.db.SafeRoomOpenHelperFactory
import com.example.nexremote.domain.model.AppSettings
import com.example.nexremote.domain.model.DefaultRemoteLayout
import com.example.nexremote.domain.model.LanguagePreference
import com.example.nexremote.domain.repository.SettingsRepository
import com.example.nexremote.presentation.screens.settings.SettingsScreen
import com.example.nexremote.presentation.screens.settings.SettingsViewModel
import com.example.nexremote.presentation.theme.NexRemoteTheme
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5CrashSafetyTest {

  @get:Rule val composeRule = createComposeRule()

  private val app: Application = RuntimeEnvironment.getApplication()
  private val context: Context = app
  private var originalUncaughtHandler: Thread.UncaughtExceptionHandler? = null

  @Before
  fun setUp() {
    originalUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler()
    CrashReportStore.init(context)
    CrashReportStore.clearLastCrashReport(context)
    context.getSharedPreferences("nexremote_bluetooth_hid_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @After
  fun tearDown() {
    Thread.setDefaultUncaughtExceptionHandler(originalUncaughtHandler)
    CrashReportStore.clearLastCrashReport(context)
  }

  @Test
  fun `uncaught exception handler writes full crash report with causes, keeps latest, and calls previous`() {
    var previousCalledWith: Throwable? = null
    val previousHandler =
      Thread.UncaughtExceptionHandler { _, throwable ->
        previousCalledWith = throwable
      }
    Thread.setDefaultUncaughtExceptionHandler(previousHandler)

    CrashReportStore.installUncaughtExceptionHandler(app)
    val installed = Thread.getDefaultUncaughtExceptionHandler()!!

    val firstCrash = IllegalStateException("First crash")
    installed.uncaughtException(Thread.currentThread(), firstCrash)

    val cause = IllegalArgumentException("Root BT cause")
    val secondCrash = RuntimeException("Bluetooth connect crash", cause)
    installed.uncaughtException(Thread.currentThread(), secondCrash)

    assertEquals(secondCrash, previousCalledWith)

    val report = CrashReportStore.readLastCrashReport(context)
    assertNotNull(report)
    val text = report!!
    assertTrue(text.contains("Timestamp:"))
    assertTrue(text.contains("App Version: ${BuildConfig.VERSION_NAME}"))
    assertTrue(text.contains("Device Model:"))
    assertTrue(text.contains("Android Version: Android"))
    assertTrue(text.contains("Bluetooth connect crash"))
    assertTrue(text.contains("Caused by: java.lang.IllegalArgumentException: Root BT cause"))
    assertFalse(text.contains("First crash"))
  }

  @Test
  fun `coroutineExceptionHandler and wrapExecutor log handled error instead of crashing`() = runBlocking {
    val scope =
      CoroutineScope(
        SupervisorJob() + CrashReportStore.coroutineExceptionHandler("TestScope", context),
      )
    val job =
      scope.launch {
        throw IllegalStateException("Coroutine boom")
      }
    job.join()

    val safeExecutor =
      CrashReportStore.wrapExecutor(
        delegate = { runnable -> runnable.run() },
        component = "TestExecutor",
        context = context,
      )
    safeExecutor.execute {
      throw SecurityException("Callback executor boom")
    }

    val report = CrashReportStore.readLastCrashReport(context).orEmpty()
    assertTrue(report.contains("handled error [TestScope]"))
    assertTrue(report.contains("Coroutine boom"))
    assertTrue(report.contains("handled error [TestExecutor]"))
    assertTrue(report.contains("Callback executor boom"))
  }

  @Test
  fun `settings screen hides crash card when empty and shows copy and clear when crash exists`() {
    val vmWithoutCrash = SettingsViewModel(FakeSettingsRepository(), context)
    assertNull(vmWithoutCrash.lastCrashReport.value)

    val sampleCrash = "=== UNCAUGHT CRASH ===\njava.lang.IllegalStateException: Boom"
    CrashReportStore.crashFile(context).writeText(sampleCrash)

    val vmWithCrash = SettingsViewModel(FakeSettingsRepository(), context)
    composeRule.setContent {
      NexRemoteTheme {
        SettingsScreen(viewModel = vmWithCrash)
      }
    }
    composeRule.waitForIdle()

    composeRule.onNode(hasScrollToNodeAction())
      .performScrollToNode(hasTestTag("setting_last_crash_clear"))
    composeRule.onNodeWithTag("setting_last_crash_card").assertIsDisplayed()
    composeRule.onNodeWithTag("setting_last_crash_copy").assertIsDisplayed()
    composeRule.onNodeWithTag("setting_last_crash_clear").assertIsDisplayed()

    composeRule.onNodeWithTag("setting_last_crash_clear").performClick()
    composeRule.waitForIdle()

    assertNull(CrashReportStore.readLastCrashReport(context))
    assertNull(vmWithCrash.lastCrashReport.value)
    composeRule.onNodeWithTag("setting_last_crash_card").assertDoesNotExist()
  }

  @Test
  fun `safe room open helper deletes corrupt database and retries once on integrity error`() {
    val dbName = "nexremote_test_recovery.db"
    val dbFile = context.getDatabasePath(dbName)
    dbFile.parentFile?.mkdirs()
    dbFile.writeText("corrupt-bytes")
    assertTrue(dbFile.exists())

    var createCount = 0
    lateinit var dummyDb: SupportSQLiteDatabase
    dummyDb =
      Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
      ) { proxy, method, args ->
        when (method.name) {
          "equals" -> proxy === args?.firstOrNull()
          "hashCode" -> System.identityHashCode(proxy)
          "toString" -> "DummySupportSQLiteDatabase"
          "isOpen" -> true
          "getVersion" -> 1
          else -> null
        }
      } as SupportSQLiteDatabase

    val fakeDelegateFactory =
      SupportSQLiteOpenHelper.Factory { config ->
        createCount += 1
        val attempt = createCount
        object : SupportSQLiteOpenHelper {
          override val databaseName: String? = config.name
          override val writableDatabase: SupportSQLiteDatabase
            get() {
              if (attempt == 1) {
                throw IllegalStateException("Room cannot verify the data integrity.")
              }
              return dummyDb
            }
          override val readableDatabase: SupportSQLiteDatabase
            get() = writableDatabase

          override fun setWriteAheadLoggingEnabled(enabled: Boolean) {}

          override fun close() {}
        }
      }

    val safeFactory = SafeRoomOpenHelperFactory(context, fakeDelegateFactory)
    val callback =
      object : SupportSQLiteOpenHelper.Callback(1) {
        override fun onCreate(db: SupportSQLiteDatabase) {}

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
      }
    val config =
      SupportSQLiteOpenHelper.Configuration.builder(context)
        .name(dbName)
        .callback(callback)
        .build()

    val helper = safeFactory.create(config)
    val opened = helper.writableDatabase
    assertEquals(dummyDb, opened)
    assertEquals(2, createCount)
    assertFalse(dbFile.exists())
    assertTrue(CrashReportStore.readLastCrashReport(context).orEmpty().contains("RoomDatabase"))

    // Also verify SQLiteException triggers delete + retry
    createCount = 0
    dbFile.writeText("corrupt-sqlite")
    val sqliteFactory =
      SupportSQLiteOpenHelper.Factory { cfg ->
        createCount += 1
        val attempt = createCount
        object : SupportSQLiteOpenHelper {
          override val databaseName: String? = cfg.name
          override val writableDatabase: SupportSQLiteDatabase
            get() {
              if (attempt == 1) throw SQLiteException("file is not a database")
              return dummyDb
            }
          override val readableDatabase: SupportSQLiteDatabase
            get() = writableDatabase

          override fun setWriteAheadLoggingEnabled(enabled: Boolean) {}

          override fun close() {}
        }
      }
    val sqliteSafeHelper = SafeRoomOpenHelperFactory(context, sqliteFactory).create(config)
    assertEquals(dummyDb, sqliteSafeHelper.readableDatabase)
    assertEquals(2, createCount)
    assertFalse(dbFile.exists())
  }

  @Test
  fun `bluetooth hid manager clears invalid saved address and ignores invalid connect safely`() {
    val prefs = context.getSharedPreferences("nexremote_bluetooth_hid_prefs", Context.MODE_PRIVATE)
    prefs.edit()
      .putString("last_device_address", "NOT-A-VALID-MAC")
      .putString("last_device_name", "Broken Box")
      .commit()

    val manager = BluetoothHidManager(context)
    val validated = manager.validateSavedLastDeviceAddress(adapter = null)
    assertNull(validated)
    assertNull(prefs.getString("last_device_address", null))
    assertNull(prefs.getString("last_device_name", null))

    // Valid MAC remains when adapter is not inspected/disabled
    prefs.edit().putString("last_device_address", "AA:BB:CC:DD:EE:FF").commit()
    assertEquals("AA:BB:CC:DD:EE:FF", manager.validateSavedLastDeviceAddress(adapter = null))

    // Invalid connect address sets safe error message instead of throwing
    manager.connectToDevice("BAD_ADDR")
    assertNotNull(manager.errorMessage.value)
  }

  @Test
  fun `bluetooth hid service onStartCommand handles disconnect action safely without crashing`() {
    val service = Robolectric.buildService(BluetoothHidService::class.java).get()
    service.bluetoothHidManager = BluetoothHidManager(context)
    val disconnectIntent =
      Intent(context, BluetoothHidService::class.java).apply {
        action = BluetoothHidService.ACTION_DISCONNECT
      }
    val result = service.onStartCommand(disconnectIntent, 0, 1)
    assertEquals(android.app.Service.START_NOT_STICKY, result)
  }

  private class FakeSettingsRepository : SettingsRepository {
    private val state = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = state

    override suspend fun setHapticFeedback(enabled: Boolean) {
      state.value = state.value.copy(hapticFeedbackEnabled = enabled)
    }

    override suspend fun setSoundEffects(enabled: Boolean) {
      state.value = state.value.copy(soundEffectsEnabled = enabled)
    }

    override suspend fun setAutoReconnect(enabled: Boolean) {
      state.value = state.value.copy(autoReconnectEnabled = enabled)
    }

    override suspend fun setKeepScreenAwake(enabled: Boolean) {
      state.value = state.value.copy(keepScreenAwake = enabled)
    }

    override suspend fun setDefaultRemoteLayout(layout: DefaultRemoteLayout) {
      state.value = state.value.copy(defaultRemoteLayout = layout)
    }

    override suspend fun setLanguagePreference(language: LanguagePreference) {
      state.value = state.value.copy(languagePreference = language)
    }
  }
}
