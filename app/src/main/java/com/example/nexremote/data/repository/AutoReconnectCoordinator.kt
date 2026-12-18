package com.example.nexremote.data.repository

import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.HidConnectionState
import com.example.nexremote.core.common.CrashReportStore
import com.example.nexremote.core.common.DispatcherProvider
import com.example.nexremote.core.common.NexRemoteLogger
import com.example.nexremote.core.network.NetworkMonitor
import com.example.nexremote.domain.model.ConnectionState
import com.example.nexremote.domain.model.DeviceBrand
import com.example.nexremote.domain.model.DeviceType
import com.example.nexremote.domain.model.ProtocolType
import com.example.nexremote.domain.model.TvDevice
import com.example.nexremote.domain.repository.DeviceRepository
import com.example.nexremote.domain.repository.RemoteSessionRepository
import com.example.nexremote.domain.repository.SettingsRepository
import com.example.nexremote.drivers.BluetoothHidRemoteDriver
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

object ReconnectBackoffPolicy {
  const val MAX_ATTEMPTS = 5
  private val attemptDelaysMs = listOf(0L, 1_500L, 3_000L, 6_000L, 12_000L)

  fun delayForAttemptMs(attempt: Int): Long {
    if (attempt <= 1) return 0L
    val idx = (attempt - 1).coerceIn(0, attemptDelaysMs.lastIndex)
    return attemptDelaysMs[idx]
  }
}

/**
 * Coordinates automatic reconnection to the last paired Android TV / Google TV / compatible Box
 * (including persistent Bluetooth HID boxes) on app startup and connectivity recovery.
 */
@Singleton
class AutoReconnectCoordinator @Inject constructor(
  private val deviceRepository: DeviceRepository,
  private val sessionRepository: RemoteSessionRepository,
  private val settingsRepository: SettingsRepository,
  private val networkMonitor: NetworkMonitor,
  private val bluetoothHidManager: BluetoothHidManager,
  dispatchers: DispatcherProvider,
) {
  private val scope =
    CoroutineScope(
      SupervisorJob() +
        dispatchers.io +
        CrashReportStore.coroutineExceptionHandler("AutoReconnectCoordinator"),
    )
  private val started = AtomicBoolean(false)
  private var reconnectJob: Job? = null

  fun start() {
    if (!started.compareAndSet(false, true)) return

    // 0. Persist connected Bluetooth HID box as a saved device and sync RemoteSessionRepository
    scope.launch {
      combine(
        bluetoothHidManager.connectionState,
        bluetoothHidManager.connectedDeviceAddress,
        bluetoothHidManager.connectedDeviceName,
      ) { state, address, name -> Triple(state, address, name) }
        .distinctUntilChanged()
        .collect { (hidState, address, name) ->
          try {
            if (hidState == HidConnectionState.CONNECTED && !address.isNullOrBlank()) {
              val deviceId = BluetoothHidRemoteDriver.savedDeviceIdForAddress(address)
              val existing =
                deviceRepository.getDeviceById(deviceId)
                  ?: deviceRepository.observeSavedDevices().first().firstOrNull {
                    it.protocol == ProtocolType.BLUETOOTH_HID && it.bluetoothAddress == address
                  }
              val displayName =
                existing?.name?.takeIf { it.isNotBlank() }
                  ?: name?.takeIf { it.isNotBlank() }
                  ?: address
              val btDevice =
                TvDevice(
                  id = existing?.id ?: deviceId,
                  name = displayName,
                  brand = DeviceBrand.ANDROID_BOX,
                  deviceType = DeviceType.ANDROID_TV_BOX,
                  ipAddress = null,
                  port = 0,
                  protocol = ProtocolType.BLUETOOTH_HID,
                  lastConnectedEpochMs = System.currentTimeMillis(),
                  isPaired = true,
                  bluetoothAddress = address,
                  capabilities = BluetoothHidRemoteDriver.CAPABILITIES,
                )
              deviceRepository.saveOrUpdateDevice(btDevice)

              val activeConn = sessionRepository.activeConnection.value
              val activeDev = sessionRepository.activeDevice.value
              val shouldSyncSession =
                activeConn is ConnectionState.Disconnected ||
                  activeDev?.id == btDevice.id ||
                  (activeDev?.protocol == ProtocolType.BLUETOOTH_HID && activeConn !is ConnectionState.Connected)
              if (shouldSyncSession && !sessionRepository.isUserDisconnected.value) {
                sessionRepository.connect(btDevice)
              }
            }
          } catch (ce: CancellationException) {
            throw ce
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "AutoReconnectCoordinator.btSaveCollector",
              throwable = t,
            )
          }
        }
    }

    // 1. Trigger on startup / Wi-Fi becoming available (including IP/SSID transitions)
    scope.launch {
      networkMonitor.state
        .map { it.isLocalNetworkAvailable to it.localIpv4Address }
        .distinctUntilChanged()
        .collect { (lanUp, _) ->
          try {
            val state = sessionRepository.activeConnection.value
            if ((state is ConnectionState.Disconnected || state is ConnectionState.Error) &&
              !sessionRepository.isUserDisconnected.value &&
              reconnectJob?.isActive != true
            ) {
              val preferred =
                (state as? ConnectionState.Error)?.device ?: sessionRepository.activeDevice.value
              if (lanUp || preferred?.protocol == ProtocolType.BLUETOOTH_HID) {
                launchBoundedReconnect(preferredDevice = preferred)
              } else {
                val fallback = selectReconnectTarget()
                if (fallback?.protocol == ProtocolType.BLUETOOTH_HID) {
                  launchBoundedReconnect(preferredDevice = fallback)
                }
              }
            }
          } catch (ce: CancellationException) {
            throw ce
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "AutoReconnectCoordinator.networkCollector",
              throwable = t,
            )
          }
        }
    }

    // 2. Recover cleanly when an active session drops unexpectedly
    scope.launch {
      sessionRepository.activeConnection.collect { state ->
        try {
          val candidate =
            when (state) {
              is ConnectionState.Error ->
                state.device?.takeIf {
                  !state.isProtocolPending &&
                    (it.isPaired ||
                      it.protocol == ProtocolType.ADB_NETWORK ||
                      it.protocol == ProtocolType.BLUETOOTH_HID)
                }
              ConnectionState.Disconnected ->
                sessionRepository.activeDevice.value?.takeIf {
                  it.isPaired ||
                    it.protocol == ProtocolType.ADB_NETWORK ||
                    it.protocol == ProtocolType.BLUETOOTH_HID
                }
              else -> null
            }
          val transportAvailable =
            (candidate?.protocol == ProtocolType.BLUETOOTH_HID &&
              !bluetoothHidManager.isUserDisconnected.value) ||
              (candidate?.protocol != ProtocolType.BLUETOOTH_HID &&
                networkMonitor.state.value.isLocalNetworkAvailable)
          if (candidate != null &&
            !sessionRepository.isUserDisconnected.value &&
            transportAvailable &&
            reconnectJob?.isActive != true
          ) {
            launchBoundedReconnect(preferredDevice = candidate)
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError(
            component = "AutoReconnectCoordinator.sessionCollector",
            throwable = t,
          )
        }
      }
    }
  }

  private fun launchBoundedReconnect(preferredDevice: TvDevice?) {
    reconnectJob?.cancel()
    reconnectJob =
      scope.launch {
        val settings = settingsRepository.settings.first()
        if (!settings.autoReconnectEnabled) return@launch

        val target = preferredDevice ?: selectReconnectTarget() ?: return@launch
        val isBt = target.protocol == ProtocolType.BLUETOOTH_HID
        if (isBt) {
          if (target.bluetoothAddress.isNullOrBlank()) return@launch
          if (bluetoothHidManager.isUserDisconnected.value) return@launch
          if (!bluetoothHidManager.hasConnectPermission() ||
            !bluetoothHidManager.bluetoothEnabled.value
          ) {
            return@launch
          }
        } else if ((!target.isPaired && target.protocol != ProtocolType.ADB_NETWORK) ||
          target.ipAddress.isNullOrBlank()
        ) {
          return@launch
        }

        for (attempt in 1..ReconnectBackoffPolicy.MAX_ATTEMPTS) {
          if (sessionRepository.isUserDisconnected.value) return@launch
          if (isBt && bluetoothHidManager.isUserDisconnected.value) return@launch
          if (!isBt && !networkMonitor.state.value.isLocalNetworkAvailable) return@launch
          val current = sessionRepository.activeConnection.value
          if (current is ConnectionState.Connected) return@launch

          val waitMs = ReconnectBackoffPolicy.delayForAttemptMs(attempt)
          if (waitMs > 0L) {
            sessionRepository.setReconnecting(target, attempt, ReconnectBackoffPolicy.MAX_ATTEMPTS)
            delay(waitMs)
          } else {
            sessionRepository.setReconnecting(target, attempt, ReconnectBackoffPolicy.MAX_ATTEMPTS)
          }

          if (sessionRepository.isUserDisconnected.value) return@launch
          if (!isBt && !networkMonitor.state.value.isLocalNetworkAvailable) return@launch

          NexRemoteLogger.d(
            "Reconnect",
            "Auto-reconnect attempt $attempt/${ReconnectBackoffPolicy.MAX_ATTEMPTS} for ${target.name}",
          )
          when (val result = sessionRepository.connect(target)) {
            is ConnectionState.Connected -> {
              deviceRepository.updateLastConnected(result.device.id, System.currentTimeMillis())
              return@launch
            }
            is ConnectionState.AuthenticationFailed,
            is ConnectionState.PairingRequired,
            is ConnectionState.Unsupported -> {
              NexRemoteLogger.w(
                "Reconnect",
                "Stopping auto-reconnect due to terminal auth/protocol state: $result",
              )
              return@launch
            }
            is ConnectionState.Error,
            ConnectionState.Disconnected,
            is ConnectionState.Connecting,
            is ConnectionState.Reconnecting -> Unit
          }
        }
      }
  }

  private suspend fun selectReconnectTarget(): TvDevice? {
    val saved = deviceRepository.observeSavedDevices().first()
    return saved
      .filter { device ->
        if (device.protocol == ProtocolType.BLUETOOTH_HID) {
          !device.bluetoothAddress.isNullOrBlank()
        } else {
          !device.ipAddress.isNullOrBlank() &&
            ((device.isPaired && !device.credentialRefId.isNullOrBlank() &&
              (device.protocol == ProtocolType.ANDROID_TV_REMOTE_V2 || device.protocol == ProtocolType.SAMSUNG_TIZEN_WS)) ||
              device.protocol == ProtocolType.ADB_NETWORK ||
              device.deviceType == DeviceType.ANDROID_TV_BOX ||
              device.deviceType == DeviceType.WALTON_TV_WITH_BOX ||
              device.deviceType == DeviceType.SAMSUNG_SMART_TV)
        }
      }
      .maxByOrNull { it.lastConnectedEpochMs ?: 0L }
  }
}
