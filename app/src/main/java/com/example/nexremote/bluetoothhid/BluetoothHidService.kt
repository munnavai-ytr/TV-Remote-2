package com.example.nexremote.bluetoothhid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.nexremote.core.common.CrashReportStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@AndroidEntryPoint
class BluetoothHidService : Service() {
  @Inject lateinit var bluetoothHidManager: BluetoothHidManager

  private val serviceScope =
    CoroutineScope(
      SupervisorJob() +
        Dispatchers.Main.immediate +
        CrashReportStore.coroutineExceptionHandler("BluetoothHidService"),
    )
  private var stateObserverJob: Job? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    return try {
      if (intent?.action == ACTION_DISCONNECT) {
        runCatching { bluetoothHidManager.disconnectActiveDevice() }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
        return START_NOT_STICKY
      }

      val boxName =
        intent?.getStringExtra(EXTRA_DEVICE_NAME)?.takeIf { it.isNotBlank() }
          ?: bluetoothHidManager.connectedDeviceName.value
          ?: "TV Box"

      ensureNotificationChannel()
      val notification = buildNotification(boxName)
      val serviceType =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
          0
        }
      try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
      } catch (t: Throwable) {
        CrashReportStore.recordHandledError(
          component = "BluetoothHidService.startForeground",
          throwable = t,
          context = applicationContext,
        )
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
        return START_NOT_STICKY
      }

      observeConnectionState()
      START_STICKY
    } catch (t: Throwable) {
      CrashReportStore.recordHandledError(
        component = "BluetoothHidService.onStartCommand",
        throwable = t,
        context = applicationContext,
      )
      runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
      runCatching { stopSelf() }
      START_NOT_STICKY
    }
  }

  private fun observeConnectionState() {
    if (stateObserverJob?.isActive == true) return
    stateObserverJob =
      serviceScope.launch {
        bluetoothHidManager.connectionState.collect { state ->
          try {
            if (state == HidConnectionState.DISCONNECTED) {
              runCatching {
                ServiceCompat.stopForeground(
                  this@BluetoothHidService,
                  ServiceCompat.STOP_FOREGROUND_REMOVE,
                )
              }
              runCatching { stopSelf() }
            } else if (state == HidConnectionState.CONNECTED) {
              val name = bluetoothHidManager.connectedDeviceName.value ?: "TV Box"
              val manager = getSystemService(NotificationManager::class.java)
              manager?.notify(NOTIFICATION_ID, buildNotification(name))
            }
          } catch (ce: CancellationException) {
            throw ce
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidService.observer",
              throwable = t,
              context = applicationContext,
            )
          }
        }
      }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      val existing = manager.getNotificationChannel(CHANNEL_ID)
      if (existing == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = "Keeps Bluetooth HID remote connection active"
            setShowBadge(false)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun buildNotification(boxName: String): Notification {
    val openAppIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openAppPendingIntent =
      PendingIntent.getActivity(
        this,
        0,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val disconnectIntent =
      Intent(this, BluetoothHidService::class.java).apply {
        action = ACTION_DISCONNECT
      }
    val disconnectPendingIntent =
      PendingIntent.getService(
        this,
        1,
        disconnectIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
      .setContentTitle("NexRemote Bluetooth")
      .setContentText("Connected to $boxName")
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openAppPendingIntent)
      .addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        "Disconnect",
        disconnectPendingIntent,
      )
      .build()
  }

  override fun onDestroy() {
    stateObserverJob?.cancel()
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    const val CHANNEL_ID = "bluetooth_hid_connection"
    const val CHANNEL_NAME = "Bluetooth connection"
    const val NOTIFICATION_ID = 4102
    const val ACTION_DISCONNECT = "com.example.nexremote.bluetoothhid.ACTION_DISCONNECT"
    const val EXTRA_DEVICE_NAME = "extra_device_name"

    fun createStartIntent(context: Context, deviceName: String): Intent =
      Intent(context, BluetoothHidService::class.java).apply {
        putExtra(EXTRA_DEVICE_NAME, deviceName)
      }
  }
}
