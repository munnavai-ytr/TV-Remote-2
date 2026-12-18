package com.example.nexremote.core.common

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Thread-safe crash and handled-error store writing diagnostic reports to `filesDir/last_crash.txt`.
 */
object CrashReportStore {
  const val FILE_NAME = "last_crash.txt"
  private const val TAG = "NexRemoteCrash"
  private const val MAX_FILE_BYTES = 64 * 1024

  private val fileLock = Any()
  @Volatile private var appContext: Context? = null
  @Volatile private var installedHandler: Thread.UncaughtExceptionHandler? = null

  fun init(context: Context) {
    appContext = context.applicationContext ?: context
  }

  fun crashFile(context: Context): File = File(context.filesDir, FILE_NAME)

  fun installUncaughtExceptionHandler(application: Application) {
    init(application)
    val current = Thread.getDefaultUncaughtExceptionHandler()
    if (current != null && current === installedHandler) return

    val previous = current
    val handler =
      Thread.UncaughtExceptionHandler { thread, throwable ->
        try {
          writeUncaughtCrash(application, thread, throwable)
        } catch (_: Throwable) {
          // Never fail inside the uncaught exception handler
        } finally {
          previous?.uncaughtException(thread, throwable)
        }
      }
    installedHandler = handler
    Thread.setDefaultUncaughtExceptionHandler(handler)
  }

  fun writeUncaughtCrash(
    context: Context,
    thread: Thread,
    throwable: Throwable,
  ) {
    val report =
      formatEntry(
        header = "UNCAUGHT CRASH",
        threadName = thread.name,
        throwable = throwable,
      )
    synchronized(fileLock) {
      runCatching {
        val file = crashFile(context)
        file.parentFile?.mkdirs()
        file.writeText(report, Charsets.UTF_8)
      }
    }
    runCatching { Log.e(TAG, report) }
  }

  fun recordHandledError(
    component: String,
    throwable: Throwable,
    context: Context? = null,
  ) {
    if (throwable is CancellationException) return
    val ctx = context?.applicationContext ?: context ?: appContext
    NexRemoteLogger.w(component, "Handled error: ${throwable.message}", throwable)
    val entry =
      formatEntry(
        header = "handled error [$component]",
        threadName = Thread.currentThread().name,
        throwable = throwable,
      )
    if (ctx == null) return
    synchronized(fileLock) {
      runCatching {
        val file = crashFile(ctx)
        file.parentFile?.mkdirs()
        val existing = if (file.exists()) file.readText(Charsets.UTF_8) else ""
        val combined =
          if (existing.isBlank()) {
            entry
          } else {
            "$existing\n$entry"
          }
        val bounded =
          if (combined.length > MAX_FILE_BYTES) {
            "...(truncated older entries)...\n" + combined.takeLast(MAX_FILE_BYTES)
          } else {
            combined
          }
        file.writeText(bounded, Charsets.UTF_8)
      }
    }
  }

  fun readLastCrashReport(context: Context? = null): String? {
    val ctx = context ?: appContext ?: return null
    return synchronized(fileLock) {
      runCatching {
        val file = crashFile(ctx)
        if (!file.exists()) null else file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
      }.getOrNull()
    }
  }

  fun clearLastCrashReport(context: Context? = null) {
    val ctx = context ?: appContext ?: return
    synchronized(fileLock) {
      runCatching {
        val file = crashFile(ctx)
        if (file.exists()) {
          file.delete()
        }
      }
    }
  }

  fun coroutineExceptionHandler(
    component: String,
    context: Context? = null,
  ): CoroutineExceptionHandler =
    CoroutineExceptionHandler { _, throwable ->
      if (throwable is CancellationException) return@CoroutineExceptionHandler
      recordHandledError(component = component, throwable = throwable, context = context)
    }

  fun wrapExecutor(
    delegate: Executor,
    component: String,
    context: Context? = null,
  ): Executor = Executor { command ->
    delegate.execute {
      try {
        command.run()
      } catch (t: Throwable) {
        recordHandledError(component = component, throwable = t, context = context)
      }
    }
  }

  fun formatEntry(
    header: String,
    threadName: String,
    throwable: Throwable,
  ): String {
    val timestamp =
      SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
    val deviceModel =
      listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }
        .joinToString(" ")
        .ifBlank { "Unknown" } +
        if (!Build.DEVICE.isNullOrBlank()) " (${Build.DEVICE})" else ""
    val androidVersion = "Android ${Build.VERSION.RELEASE ?: "?"} (SDK ${Build.VERSION.SDK_INT})"
    val appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val stackTrace = renderFullStackTrace(throwable)

    return buildString {
      appendLine("=== $header ===")
      appendLine("Timestamp: $timestamp")
      appendLine("App Version: $appVersion")
      appendLine("Device Model: $deviceModel")
      appendLine("Android Version: $androidVersion")
      appendLine("Thread: $threadName")
      appendLine("Stack Trace:")
      append(stackTrace)
      if (!stackTrace.endsWith('\n')) appendLine()
    }
  }

  private fun renderFullStackTrace(throwable: Throwable): String {
    val sw = StringWriter()
    PrintWriter(sw).use { pw ->
      throwable.printStackTrace(pw)
      pw.flush()
    }
    return sw.toString()
  }
}
