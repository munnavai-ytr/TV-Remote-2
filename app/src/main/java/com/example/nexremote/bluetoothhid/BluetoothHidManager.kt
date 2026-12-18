package com.example.nexremote.bluetoothhid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.nexremote.core.common.CrashReportStore
import com.example.nexremote.core.common.NexRemoteLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class HidConnectionState {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
}

data class BondedBtDevice(
  val name: String,
  val address: String,
)

@Singleton
class BluetoothHidManager @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val PREFS_NAME = "nexremote_bluetooth_hid_prefs"
    private const val KEY_LAST_DEVICE_ADDRESS = "last_device_address"
    private const val KEY_LAST_DEVICE_NAME = "last_device_name"
    private const val UNSUPPORTED_MESSAGE = "This phone does not support Bluetooth mouse/keyboard mode"
    private const val DROP_RETRY_DELAY_MS = 3_000L
    private const val MAX_DROP_RETRY_ATTEMPTS = 4
  }

  private val prefs by lazy {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  private val _hidSupported = MutableStateFlow(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
  val hidSupported: StateFlow<Boolean> = _hidSupported.asStateFlow()

  private val _registered = MutableStateFlow(false)
  val registered: StateFlow<Boolean> = _registered.asStateFlow()

  private val _connectionState = MutableStateFlow(HidConnectionState.DISCONNECTED)
  val connectionState: StateFlow<HidConnectionState> = _connectionState.asStateFlow()

  private val _connectedDeviceName = MutableStateFlow<String?>(null)
  val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

  private val _connectedDeviceAddress = MutableStateFlow<String?>(null)
  val connectedDeviceAddress: StateFlow<String?> = _connectedDeviceAddress.asStateFlow()

  private val _bluetoothEnabled = MutableStateFlow(false)
  val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

  private val _bondedDevices = MutableStateFlow<List<BondedBtDevice>>(emptyList())
  val bondedDevices: StateFlow<List<BondedBtDevice>> = _bondedDevices.asStateFlow()

  private val _deviceConnectStates = MutableStateFlow<Map<String, String>>(emptyMap())
  val deviceConnectStates: StateFlow<Map<String, String>> = _deviceConnectStates.asStateFlow()

  private val _errorMessage = MutableStateFlow<String?>(null)
  val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

  @Volatile private var sessionP: HidSessionController? = null
  @Volatile private var btReceiverRegistered = false
  @Volatile private var reportExecutor: ExecutorService? = null
  @Volatile private var reportDispatcher: CoroutineDispatcher? = null
  @Volatile private var reportScope: CoroutineScope? = null
  @Volatile private var senderLoopJob: Job? = null
  private val mouseButtonGeneration = AtomicLong(0L)
  private val startupAutoConnectAttempted = AtomicBoolean(false)
  private val connectLock = Any()
  @Volatile private var pinchCtrlHeld: Boolean = false
  @Volatile private var pinchCtrlReleaseJob: Job? = null
  @Volatile private var pendingConnectAddress: String? = null
  @Volatile private var queuedConnectAddress: String? = null
  @Volatile private var userInitiatedDisconnect: Boolean = false
  @Volatile private var reconnectJob: Job? = null

  private val pipeline =
    HidReportPipeline(
      clockMs = { SystemClock.elapsedRealtime() },
      isConnected = { _connectionState.value == HidConnectionState.CONNECTED },
      sendReport = { reportId, data -> sendReportSync(reportId, data) },
      delayFn = { ms -> delay(ms) },
    )

  private val _isUserDisconnected = MutableStateFlow(false)
  val isUserDisconnected: StateFlow<Boolean> = _isUserDisconnected.asStateFlow()

  private val bluetoothStateReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(ctx: Context?, intent: Intent?) {
        try {
          when (intent?.action) {
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
              val adapter = getBluetoothAdapter()
              val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
              _bluetoothEnabled.value = enabled
              if (enabled) {
                refreshBondedDevices()
                validateSavedLastDeviceAddress(adapter)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                  hasConnectPermission() &&
                  sessionP == null
                ) {
                  startSession()
                }
              } else {
                reconnectJob?.cancel()
                reconnectJob = null
                stopConnectedForegroundService()
                tearDownProxyOnly()
              }
            }
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
              val bondState =
                intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
              if (bondState == BluetoothDevice.BOND_NONE) {
                val device =
                  runCatching {
                    IntentCompat.getParcelableExtra(
                      intent,
                      BluetoothDevice.EXTRA_DEVICE,
                      BluetoothDevice::class.java,
                    )
                  }.getOrNull()
                val saved = prefs.getString(KEY_LAST_DEVICE_ADDRESS, null)
                if (device?.address != null && device.address == saved) {
                  clearSavedLastDevice()
                }
              }
              refreshBondedDevices()
              validateSavedLastDeviceAddress()
            }
          }
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidManager.receiver", t, context)
        }
      }
    }

  fun hasRequiredRuntimePermissions(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val connectGranted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED
    val advertiseGranted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) ==
        PackageManager.PERMISSION_GRANTED
    return connectGranted && advertiseGranted
  }

  fun hasConnectPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) ==
        PackageManager.PERMISSION_GRANTED
    }
  }

  fun clearError() {
    _errorMessage.value = null
  }

  fun refreshEnvironmentState() {
    val adapter = getBluetoothAdapter()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || adapter == null) {
      _hidSupported.value = false
      _bluetoothEnabled.value = false
      return
    }
    val enabled = runCatching { adapter.isEnabled }.getOrDefault(false)
    _bluetoothEnabled.value = enabled
    refreshBondedDevices()
    validateSavedLastDeviceAddress(adapter)
    if (enabled && hasRequiredRuntimePermissions() && sessionP == null && _hidSupported.value) {
      startSession()
    }
  }

  @SuppressLint("MissingPermission")
  fun refreshBondedDevices() {
    val adapter = getBluetoothAdapter()
    if (adapter == null || !hasConnectPermission()) {
      _bondedDevices.value = emptyList()
      return
    }
    try {
      val enabled = adapter.isEnabled
      _bluetoothEnabled.value = enabled
      if (!enabled) {
        _bondedDevices.value = emptyList()
        return
      }
      val list =
        adapter.bondedDevices
          ?.map { dev ->
            val devName =
              runCatching { dev.name?.takeIf { it.isNotBlank() } }.getOrNull() ?: dev.address
            BondedBtDevice(name = devName, address = dev.address)
          }
          ?.sortedBy { it.name.lowercase() }
          ?: emptyList()
      _bondedDevices.value = list
    } catch (se: SecurityException) {
      _errorMessage.value = "Bluetooth permission is required to list paired devices."
    } catch (t: Throwable) {
      _errorMessage.value = t.localizedMessage ?: "Unable to read paired Bluetooth devices."
    }
  }

  fun startSession() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
      _hidSupported.value = false
      _errorMessage.value = UNSUPPORTED_MESSAGE
      return
    }
    val adapter = getBluetoothAdapter()
    if (adapter == null) {
      _hidSupported.value = false
      _errorMessage.value = UNSUPPORTED_MESSAGE
      return
    }

    registerBluetoothReceiverIfNeeded()
    val enabled = runCatching { adapter.isEnabled }.getOrDefault(false)
    _bluetoothEnabled.value = enabled
    refreshBondedDevices()
    validateSavedLastDeviceAddress(adapter)

    if (!hasConnectPermission()) {
      return
    }
    if (!enabled) {
      return
    }
    if (sessionP != null) {
      return
    }

    ensureReportScope()
    val controller = HidSessionController(adapter)
    sessionP = controller
    val proxyAccepted = controller.openAndRegister()
    if (!proxyAccepted) {
      sessionP = null
      _hidSupported.value = false
      _errorMessage.value = UNSUPPORTED_MESSAGE
    }
  }

  fun stopSession() {
    reconnectJob?.cancel()
    reconnectJob = null
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    senderLoopJob?.cancel()
    senderLoopJob = null
    stopConnectedForegroundService()
    unregisterBluetoothReceiverSafely()
    releaseHeldInputsSync()
    tearDownProxyOnly()
    reportScope?.cancel()
    reportScope = null
    runCatching { (reportDispatcher as? ExecutorCoroutineDispatcher)?.close() }
    reportDispatcher = null
    runCatching { reportExecutor?.shutdownNow() }
    reportExecutor = null
    _errorMessage.value = null
  }

  private fun clearSavedLastDevice() {
    prefs.edit()
      .remove(KEY_LAST_DEVICE_ADDRESS)
      .remove(KEY_LAST_DEVICE_NAME)
      .apply()
  }

  @SuppressLint("MissingPermission")
  internal fun validateSavedLastDeviceAddress(adapter: BluetoothAdapter? = getBluetoothAdapter()): String? {
    val saved = prefs.getString(KEY_LAST_DEVICE_ADDRESS, null)?.trim()
    if (saved.isNullOrBlank()) return null
    if (!BluetoothAdapter.checkBluetoothAddress(saved)) {
      NexRemoteLogger.w("BluetoothHid", "Clearing invalid saved Bluetooth address: $saved")
      clearSavedLastDevice()
      return null
    }
    if (adapter != null && hasConnectPermission() && runCatching { adapter.isEnabled }.getOrDefault(false)) {
      val bonded = runCatching { adapter.bondedDevices }.getOrNull()
      if (bonded != null && bonded.none { it.address == saved }) {
        NexRemoteLogger.w("BluetoothHid", "Clearing unbonded saved Bluetooth address: $saved")
        clearSavedLastDevice()
        return null
      }
    }
    return saved
  }

  fun lastConnectedDeviceAddress(): String? = validateSavedLastDeviceAddress()

  fun connectToDevice(address: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
      _hidSupported.value = false
      _errorMessage.value = UNSUPPORTED_MESSAGE
      return
    }
    if (!hasConnectPermission()) {
      _errorMessage.value = "Bluetooth permission is required before connecting."
      return
    }
    if (!BluetoothAdapter.checkBluetoothAddress(address)) {
      _errorMessage.value = "Invalid Bluetooth device address."
      return
    }
    synchronized(connectLock) {
      if (_connectionState.value == HidConnectionState.CONNECTING || pendingConnectAddress != null) {
        NexRemoteLogger.d(
          "BluetoothHid",
          "Ignoring connect request for $address; attempt already in progress ($pendingConnectAddress)",
        )
        return
      }
      userInitiatedDisconnect = false
      _isUserDisconnected.value = false
      reconnectJob?.cancel()
      reconnectJob = null
      val controller = sessionP
      if (controller == null || !_registered.value) {
        if (queuedConnectAddress != null) {
          NexRemoteLogger.d(
            "BluetoothHid",
            "Ignoring connect request for $address; connect already queued ($queuedConnectAddress)",
          )
          return
        }
        queuedConnectAddress = address
        if (controller == null) {
          startSession()
        }
        return
      }
      queuedConnectAddress = null
      controller.connectAddress(address)
    }
  }

  fun disconnectActiveDevice() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
    userInitiatedDisconnect = true
    _isUserDisconnected.value = true
    queuedConnectAddress = null
    reconnectJob?.cancel()
    reconnectJob = null
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    pinchCtrlHeld = false
    mouseButtonGeneration.incrementAndGet()
    val scope = reportScope
    if (scope != null && _connectionState.value == HidConnectionState.CONNECTED) {
      pipeline.requestAllZeroReset()
      scope.launch {
        try {
          pipeline.flushAllZeroReportsNow()
          stopConnectedForegroundService()
          sessionP?.disconnectActive()
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidManager.disconnect", t, context)
        }
      }
    } else {
      pipeline.clearAllStateOnly()
      stopConnectedForegroundService()
      sessionP?.disconnectActive()
    }
  }

  fun releaseAllInputs() {
    mouseButtonGeneration.incrementAndGet()
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    pinchCtrlHeld = false
    pipeline.requestAllZeroReset()
    if (_connectionState.value == HidConnectionState.CONNECTED) {
      reportScope?.launch {
        try {
          pipeline.flushAllZeroReportsNow()
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidManager.releaseAllInputs", t, context)
        }
      }
    } else {
      pipeline.clearAllStateOnly()
    }
  }

  fun isConsumerTapInFlight(): Boolean = pipeline.isConsumerTapInFlight()

  fun isKeyboardTapInFlight(): Boolean = pipeline.isKeyboardTapInFlight()

  fun sendMouseMove(dx: Int, dy: Int) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    if (dx == 0 && dy == 0) return
    ensureReportScope()
    pipeline.accumulateMouseMove(dx, dy)
  }

  fun sendMouseScroll(wheelDelta: Int, panDelta: Int = 0) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    if (wheelDelta == 0 && panDelta == 0) return
    ensureReportScope()
    pipeline.accumulateScroll(wheelDelta, panDelta)
  }

  fun sendPinchZoom(wheelDelta: Int) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    if (wheelDelta == 0) return
    ensureReportScope()
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    if (!pinchCtrlHeld) {
      pinchCtrlHeld = true
      pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.KEYBOARD,
          reportId = HidDescriptors.REPORT_ID_KEYBOARD,
          data = HidDescriptors.keyboardReport(HidKeyMap.MOD_LEFT_CTRL, 0x00),
          isRelease = false,
          holdAfterPressMs = 0L,
          userHolding = true,
          keyboardModifier = HidKeyMap.MOD_LEFT_CTRL,
          keyboardKey = 0x00,
        )
      )
    } else {
      pipeline.setKeyboardUserHolding(true)
    }
    pipeline.accumulateScroll(
      wheel = wheelDelta.coerceIn(-ScrollTuning.PINCH_MAX_NOTCHES_PER_REPORT, ScrollTuning.PINCH_MAX_NOTCHES_PER_REPORT),
      pan = 0,
    )
  }

  fun schedulePinchCtrlRelease(delayMs: Long = 150L) {
    pinchCtrlReleaseJob?.cancel()
    if (!pinchCtrlHeld) return
    pipeline.setKeyboardUserHolding(false)
    val scope = reportScope ?: run {
      pinchCtrlHeld = false
      return
    }
    pinchCtrlReleaseJob =
      scope.launch {
        try {
          delay(delayMs)
          if (pinchCtrlHeld) {
            pinchCtrlHeld = false
            if (_connectionState.value == HidConnectionState.CONNECTED) {
              pipeline.enqueue(
                QueuedHidEvent(
                  kind = HidChannelKind.KEYBOARD,
                  reportId = HidDescriptors.REPORT_ID_KEYBOARD,
                  data = HidDescriptors.emptyKeyboardReport(),
                  isRelease = true,
                )
              )
            }
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidManager.pinchRelease", t, context)
        }
      }
  }

  fun releasePinchCtrlNow() {
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    if (!pinchCtrlHeld) return
    pinchCtrlHeld = false
    if (_connectionState.value != HidConnectionState.CONNECTED) {
      pipeline.setKeyboardUserHolding(false)
      return
    }
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.emptyKeyboardReport(),
        isRelease = true,
      )
    )
  }

  fun setLeftButtonDown(down: Boolean) {
    if (_connectionState.value != HidConnectionState.CONNECTED) {
      if (!down) {
        mouseButtonGeneration.incrementAndGet()
        pipeline.requestAllZeroReset()
        pipeline.clearAllStateOnly()
      }
      return
    }
    ensureReportScope()
    if (down) {
      pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.MOUSE_BUTTON,
          reportId = HidDescriptors.REPORT_ID_MOUSE,
          data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_LEFT, 0, 0, 0, 0),
          isRelease = false,
          holdAfterPressMs = 0L,
          userHolding = true,
          mouseButtons = HidDescriptors.MOUSE_BUTTON_LEFT,
        )
      )
    } else {
      mouseButtonGeneration.incrementAndGet()
      pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.MOUSE_BUTTON,
          reportId = HidDescriptors.REPORT_ID_MOUSE,
          data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
          isRelease = true,
          mouseButtons = HidDescriptors.MOUSE_BUTTON_NONE,
        )
      )
    }
  }

  fun releaseAllMouseButtons() {
    mouseButtonGeneration.incrementAndGet()
    val wasHeld = pipeline.activeMouseButtons != HidDescriptors.MOUSE_BUTTON_NONE
    if (_connectionState.value != HidConnectionState.CONNECTED) {
      pipeline.clearAllStateOnly()
      return
    }
    if (wasHeld) {
      ensureReportScope()
      pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.MOUSE_BUTTON,
          reportId = HidDescriptors.REPORT_ID_MOUSE,
          data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
          isRelease = true,
          mouseButtons = HidDescriptors.MOUSE_BUTTON_NONE,
        )
      )
    }
  }

  fun sendLeftClick() {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_LEFT, 0, 0, 0, 0),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_MOUSE_CLICK_MS,
        userHolding = false,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_LEFT,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
        isRelease = true,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_NONE,
      )
    )
  }

  fun sendRightClick() {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_RIGHT, 0, 0, 0, 0),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_MOUSE_CLICK_MS,
        userHolding = false,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_RIGHT,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
        isRelease = true,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_NONE,
      )
    )
  }

  fun sendMiddleClick() {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_MIDDLE, 0, 0, 0, 0),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_MOUSE_CLICK_MS,
        userHolding = false,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_MIDDLE,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
        isRelease = true,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_NONE,
      )
    )
  }

  fun sendKeyPress(modifier: Byte, keyCode: Byte) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.keyboardReport(modifier, keyCode),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_KEYBOARD_MS,
        userHolding = false,
        keyboardModifier = modifier,
        keyboardKey = keyCode,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.emptyKeyboardReport(),
        isRelease = true,
      )
    )
  }

  fun sendKeyRepeatStep(modifier: Byte, keyCode: Byte) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    if (pipeline.isKeyboardTapInFlight()) return
    sendKeyPress(modifier, keyCode)
  }

  fun sendKeyDown(modifier: Byte, keyCode: Byte) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.keyboardReport(modifier, keyCode),
        isRelease = false,
        holdAfterPressMs = 0L,
        userHolding = true,
        keyboardModifier = modifier,
        keyboardKey = keyCode,
      )
    )
  }

  fun sendKeyRelease() {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.emptyKeyboardReport(),
        isRelease = true,
      )
    )
  }

  fun sendConsumerKey(usageId: Int) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.consumerReport(usageId),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_CONSUMER_MS,
        userHolding = false,
        consumerUsage = usageId,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.emptyConsumerReport(),
        isRelease = true,
      )
    )
  }

  fun sendConsumerRepeatStep(usageId: Int) {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    if (pipeline.isConsumerTapInFlight()) return
    sendConsumerKey(usageId)
  }

  fun sendPowerDown() {
    if (_connectionState.value != HidConnectionState.CONNECTED) return
    ensureReportScope()
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.SYSTEM_CONTROL,
        reportId = HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
        data = HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_POWER_DOWN),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_SYSTEM_POWER_MS,
        userHolding = false,
        systemControlBits = HidDescriptors.SYSTEM_CONTROL_POWER_DOWN,
      )
    )
    pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.SYSTEM_CONTROL,
        reportId = HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
        data = HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_NONE),
        isRelease = true,
        systemControlBits = HidDescriptors.SYSTEM_CONTROL_NONE,
      )
    )
  }

  private fun sendReportSync(reportId: Int, data: ByteArray): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    return sessionP?.sendReport(reportId = reportId, data = data) ?: false
  }

  private fun releaseHeldInputsSync() {
    mouseButtonGeneration.incrementAndGet()
    pinchCtrlHeld = false
    pipeline.requestAllZeroReset()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
      _connectionState.value == HidConnectionState.CONNECTED
    ) {
      sessionP?.sendReport(
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.emptyKeyboardReport(),
      )
      sessionP?.sendReport(
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
      )
      sessionP?.sendReport(
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.emptyConsumerReport(),
      )
      sessionP?.sendReport(
        reportId = HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
        data = HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_NONE),
      )
    }
    pipeline.clearAllStateOnly()
  }

  private fun ensureReportScope() {
    if (reportScope == null) {
      val executorService = Executors.newSingleThreadExecutor()
      val safeExecutor =
        CrashReportStore.wrapExecutor(
          delegate = executorService,
          component = "BluetoothHidManager.reportExecutor",
          context = context,
        )
      val dispatcher = safeExecutor.asCoroutineDispatcher()
      reportExecutor = executorService
      reportDispatcher = dispatcher
      val scope =
        CoroutineScope(
          SupervisorJob() +
            dispatcher +
            CrashReportStore.coroutineExceptionHandler("BluetoothHidManager.reportScope", context),
        )
      reportScope = scope
      senderLoopJob =
        scope.launch {
          while (isActive) {
            try {
              pipeline.processTick()
            } catch (ce: CancellationException) {
              throw ce
            } catch (t: Throwable) {
              CrashReportStore.recordHandledError("BluetoothHidManager.senderLoop", t, context)
            }
            delay(HidReportPipeline.TICK_INTERVAL_MS)
          }
        }
    }
  }

  private fun tearDownProxyOnly() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      sessionP?.close()
    }
    sessionP = null
    mouseButtonGeneration.incrementAndGet()
    pinchCtrlReleaseJob?.cancel()
    pinchCtrlReleaseJob = null
    pinchCtrlHeld = false
    pipeline.clearAllStateOnly()
    pendingConnectAddress = null
    _registered.value = false
    _connectionState.value = HidConnectionState.DISCONNECTED
    _connectedDeviceName.value = null
    _connectedDeviceAddress.value = null
    _deviceConnectStates.value = emptyMap()
  }

  private fun getBluetoothAdapter(): BluetoothAdapter? =
    runCatching {
      (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }.getOrNull()

  private fun registerBluetoothReceiverIfNeeded() {
    if (btReceiverRegistered) return
    try {
      val filter =
        IntentFilter().apply {
          addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
          addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
      ContextCompat.registerReceiver(
        context,
        bluetoothStateReceiver,
        filter,
        ContextCompat.RECEIVER_EXPORTED,
      )
      btReceiverRegistered = true
    } catch (_: Throwable) {
    }
  }

  private fun unregisterBluetoothReceiverSafely() {
    if (!btReceiverRegistered) return
    try {
      context.unregisterReceiver(bluetoothStateReceiver)
    } catch (_: Throwable) {
    } finally {
      btReceiverRegistered = false
    }
  }

    private fun scheduleDropReconnect(address: String?) {
      if (userInitiatedDisconnect || address.isNullOrBlank()) return
      if (!BluetoothAdapter.checkBluetoothAddress(address)) return
      if (reconnectJob?.isActive == true) return
      if (_connectionState.value == HidConnectionState.CONNECTING || pendingConnectAddress != null) return
      val scope = reportScope ?: return
      reconnectJob =
        scope.launch {
          try {
            repeat(MAX_DROP_RETRY_ATTEMPTS) {
              delay(DROP_RETRY_DELAY_MS)
              if (userInitiatedDisconnect) return@launch
              if (_connectionState.value == HidConnectionState.CONNECTED ||
                _connectionState.value == HidConnectionState.CONNECTING ||
                pendingConnectAddress != null
              ) {
                return@launch
              }
              if (!_registered.value || !hasConnectPermission()) return@launch
              val adapter = getBluetoothAdapter() ?: return@launch
              if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return@launch
              val controller = sessionP ?: return@launch
              controller.connectAddress(address)
            }
          } catch (ce: CancellationException) {
            throw ce
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError("BluetoothHidManager.dropReconnect", t, context)
          }
        }
    }

    private fun startConnectedForegroundService(deviceName: String) {
      runCatching {
        val intent = BluetoothHidService.createStartIntent(context, deviceName)
        ContextCompat.startForegroundService(context, intent)
      }.onFailure { err ->
        CrashReportStore.recordHandledError("BluetoothHidManager.startService", err, context)
      }
    }

    private fun stopConnectedForegroundService() {
      runCatching {
        context.stopService(Intent(context, BluetoothHidService::class.java))
      }
    }

  @RequiresApi(Build.VERSION_CODES.P)
  private inner class HidSessionController(
    private val adapter: BluetoothAdapter,
  ) {
    private val rawCallbackExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val callbackExecutor: Executor =
      CrashReportStore.wrapExecutor(
        delegate = rawCallbackExecutor,
        component = "BluetoothHidManager.callbackExecutor",
        context = context,
      )
    @Volatile private var hidDevice: BluetoothHidDevice? = null
    @Volatile private var activeHostDevice: BluetoothDevice? = null
    @Volatile private var closed = false

    private val sdpSettings =
      BluetoothHidDeviceAppSdpSettings(
        "NexRemote Pro",
        "Touchpad, Keyboard and Media Remote",
        "NexRemote",
        BluetoothHidDevice.SUBCLASS1_COMBO,
        HidDescriptors.COMBO_REPORT_DESCRIPTOR,
      )

    private val hidCallback =
      object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
          try {
            if (closed) return
            _registered.value = registered
            if (!registered) {
              mouseButtonGeneration.incrementAndGet()
              pinchCtrlReleaseJob?.cancel()
              pinchCtrlReleaseJob = null
              pinchCtrlHeld = false
              pipeline.clearAllStateOnly()
              activeHostDevice = null
              pendingConnectAddress = null
              _connectionState.value = HidConnectionState.DISCONNECTED
              _connectedDeviceName.value = null
              _connectedDeviceAddress.value = null
              stopConnectedForegroundService()
              return
            }

            if (pluggedDevice != null) {
              val state =
                runCatching { hidDevice?.getConnectionState(pluggedDevice) }
                  .getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
              if (state == BluetoothProfile.STATE_CONNECTED) {
                handleConnected(pluggedDevice)
                return
              }
            }

            if (activeHostDevice != null ||
              pendingConnectAddress != null ||
              _connectionState.value == HidConnectionState.CONNECTING
            ) {
              return
            }

            // 1. Explicit queued user connect request takes precedence
            val queuedAddress = queuedConnectAddress?.also { queuedConnectAddress = null }
            val targetAddress =
              if (!queuedAddress.isNullOrBlank()) {
                queuedAddress.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
              } else if (!userInitiatedDisconnect &&
                startupAutoConnectAttempted.compareAndSet(false, true)
              ) {
                // 2. Startup auto-connect at most once per app start, only if address is valid & bonded
                validateSavedLastDeviceAddress(adapter)
              } else {
                null
              }

            if (!targetAddress.isNullOrBlank()) {
              val bondedTarget =
                adapter.bondedDevices?.firstOrNull { it.address == targetAddress }
              if (bondedTarget != null) {
                connectDevice(bondedTarget)
              } else if (queuedAddress == null) {
                clearSavedLastDevice()
              }
            }
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onAppStatusChanged",
              throwable = t,
              context = context,
            )
          }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
          try {
            if (closed) return
            when (state) {
              BluetoothProfile.STATE_CONNECTED -> {
                if (device != null) {
                  handleConnected(device)
                }
              }
              BluetoothProfile.STATE_CONNECTING -> {
                val addr = device?.address
                if (addr != null) {
                  pendingConnectAddress = addr
                  _deviceConnectStates.value =
                    _deviceConnectStates.value + (addr to "Connecting...")
                }
                _connectionState.value = HidConnectionState.CONNECTING
              }
              BluetoothProfile.STATE_DISCONNECTING -> {
                _connectionState.value = HidConnectionState.CONNECTING
              }
              BluetoothProfile.STATE_DISCONNECTED -> {
                val addr = device?.address ?: pendingConnectAddress
                val previousActiveAddr = activeHostDevice?.address
                val wasConnectedDrop =
                  previousActiveAddr != null && (addr == null || addr == previousActiveAddr)
                val wasPendingOrSame =
                  addr != null &&
                    (addr == pendingConnectAddress || addr == previousActiveAddr)
                if (previousActiveAddr == addr || activeHostDevice == null) {
                  mouseButtonGeneration.incrementAndGet()
                  pinchCtrlReleaseJob?.cancel()
                  pinchCtrlReleaseJob = null
                  pinchCtrlHeld = false
                  pipeline.clearAllStateOnly()
                  activeHostDevice = null
                  _connectionState.value = HidConnectionState.DISCONNECTED
                  _connectedDeviceName.value = null
                  _connectedDeviceAddress.value = null
                  stopConnectedForegroundService()
                }
                if (addr != null) {
                  val label =
                    if (pendingConnectAddress == addr &&
                      _deviceConnectStates.value[addr] == "Connecting..."
                    ) {
                      "Failed"
                    } else if (wasPendingOrSame) {
                      null
                    } else {
                      null
                    }
                  _deviceConnectStates.value =
                    if (label != null) _deviceConnectStates.value + (addr to label)
                    else _deviceConnectStates.value - addr
                  if (pendingConnectAddress == addr) {
                    pendingConnectAddress = null
                  }
                }
                if (wasConnectedDrop && !userInitiatedDisconnect) {
                  scheduleDropReconnect(addr ?: previousActiveAddr)
                }
              }
            }
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onConnectionStateChanged",
              throwable = t,
              context = context,
            )
          }
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(
          device: BluetoothDevice?,
          type: Byte,
          id: Byte,
          bufferSize: Int,
        ) {
          try {
            if (device == null || closed) return
            val report =
              when (id.toInt()) {
                HidDescriptors.REPORT_ID_MOUSE ->
                  HidDescriptors.mouseReport(pipeline.activeMouseButtons, 0, 0, 0, 0)
                HidDescriptors.REPORT_ID_CONSUMER ->
                  HidDescriptors.emptyConsumerReport()
                HidDescriptors.REPORT_ID_SYSTEM_CONTROL ->
                  HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_NONE)
                else -> HidDescriptors.emptyKeyboardReport()
              }
            hidDevice?.replyReport(device, type, id, report)
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onGetReport",
              throwable = t,
              context = context,
            )
          }
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(
          device: BluetoothDevice?,
          type: Byte,
          id: Byte,
          data: ByteArray?,
        ) {
          try {
            if (device == null || closed) return
            hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onSetReport",
              throwable = t,
              context = context,
            )
          }
        }

        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
          try {
            // Protocol mode updates acknowledged; combo report descriptor works in report mode
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onSetProtocol",
              throwable = t,
              context = context,
            )
          }
        }

        override fun onInterruptData(
          device: BluetoothDevice?,
          reportId: Byte,
          data: ByteArray?,
        ) {
          try {
            // Optional LED output report from host (Caps/Num/Scroll Lock) ignored safely
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onInterruptData",
              throwable = t,
              context = context,
            )
          }
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice?) {
          try {
            if (closed) return
            mouseButtonGeneration.incrementAndGet()
            pinchCtrlReleaseJob?.cancel()
            pinchCtrlReleaseJob = null
            pinchCtrlHeld = false
            pipeline.clearAllStateOnly()
            val unpluggedAddr = device?.address ?: activeHostDevice?.address
            if (device == null || activeHostDevice?.address == device.address) {
              activeHostDevice = null
              _connectionState.value = HidConnectionState.DISCONNECTED
              _connectedDeviceName.value = null
              _connectedDeviceAddress.value = null
              stopConnectedForegroundService()
            }
            device?.address?.let { addr ->
              _deviceConnectStates.value = _deviceConnectStates.value - addr
            }
            if (!userInitiatedDisconnect) {
              scheduleDropReconnect(unpluggedAddr)
            }
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError(
              component = "BluetoothHidManager.onVirtualCableUnplug",
              throwable = t,
              context = context,
            )
          }
        }
      }

    private val profileListener =
      object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
          try {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val hid = proxy as? BluetoothHidDevice
            if (hid == null || closed) {
              if (hid != null) {
                runCatching { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid) }
              }
              return
            }
            hidDevice = hid
            val regOk = hid.registerApp(sdpSettings, null, null, callbackExecutor, hidCallback)
            if (!regOk) {
              _errorMessage.value = "Could not register Bluetooth HID keyboard/mouse service."
            }
          } catch (se: SecurityException) {
            CrashReportStore.recordHandledError("BluetoothHidManager.onServiceConnected", se, context)
            _errorMessage.value = "Bluetooth permission denied while registering HID mode."
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError("BluetoothHidManager.onServiceConnected", t, context)
            _errorMessage.value = t.localizedMessage ?: "Failed to register Bluetooth HID service."
          }
        }

        override fun onServiceDisconnected(profile: Int) {
          try {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = null
            activeHostDevice = null
            pendingConnectAddress = null
            mouseButtonGeneration.incrementAndGet()
            pinchCtrlReleaseJob?.cancel()
            pinchCtrlReleaseJob = null
            pinchCtrlHeld = false
            pipeline.clearAllStateOnly()
            _registered.value = false
            _connectionState.value = HidConnectionState.DISCONNECTED
            _connectedDeviceName.value = null
            _connectedDeviceAddress.value = null
            stopConnectedForegroundService()
          } catch (t: Throwable) {
            CrashReportStore.recordHandledError("BluetoothHidManager.onServiceDisconnected", t, context)
          }
        }
      }

    fun openAndRegister(): Boolean {
      return try {
        adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
      } catch (se: SecurityException) {
        CrashReportStore.recordHandledError("BluetoothHidManager.openAndRegister", se, context)
        _errorMessage.value = "Bluetooth permission is required to start Touchpad mode."
        false
      } catch (t: Throwable) {
        CrashReportStore.recordHandledError("BluetoothHidManager.openAndRegister", t, context)
        _errorMessage.value = t.localizedMessage ?: UNSUPPORTED_MESSAGE
        false
      }
    }

    @SuppressLint("MissingPermission")
    fun connectAddress(address: String) {
      try {
        if (!_registered.value) return
        val device = adapter.bondedDevices?.firstOrNull { it.address == address }
        if (device == null) {
          _deviceConnectStates.value = _deviceConnectStates.value + (address to "Failed")
          _errorMessage.value = "Selected Bluetooth device is not paired."
          return
        }
        connectDevice(device)
      } catch (se: SecurityException) {
        CrashReportStore.recordHandledError("BluetoothHidManager.connectAddress", se, context)
        _errorMessage.value = "Bluetooth permission is required to connect."
      } catch (t: Throwable) {
        CrashReportStore.recordHandledError("BluetoothHidManager.connectAddress", t, context)
        _deviceConnectStates.value = _deviceConnectStates.value + (address to "Failed")
        _errorMessage.value = t.localizedMessage ?: "Failed to connect to Bluetooth device."
      }
    }

    @SuppressLint("MissingPermission")
    private fun connectDevice(device: BluetoothDevice) {
      if (!_registered.value || closed) return
      val hid = hidDevice ?: return
      synchronized(connectLock) {
        if (pendingConnectAddress != null || _connectionState.value == HidConnectionState.CONNECTING) {
          return
        }
        try {
          pendingConnectAddress = device.address
          _connectionState.value = HidConnectionState.CONNECTING
          _deviceConnectStates.value =
            _deviceConnectStates.value + (device.address to "Connecting...")
          val initiated = hid.connect(device)
          if (!initiated) {
            pendingConnectAddress = null
            _connectionState.value = HidConnectionState.DISCONNECTED
            _deviceConnectStates.value = _deviceConnectStates.value + (device.address to "Failed")
          }
        } catch (se: SecurityException) {
          CrashReportStore.recordHandledError("BluetoothHidManager.connectDevice", se, context)
          pendingConnectAddress = null
          _connectionState.value = HidConnectionState.DISCONNECTED
          _errorMessage.value = "Bluetooth Connect permission is required."
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidManager.connectDevice", t, context)
          pendingConnectAddress = null
          _connectionState.value = HidConnectionState.DISCONNECTED
          _deviceConnectStates.value = _deviceConnectStates.value + (device.address to "Failed")
          _errorMessage.value = t.localizedMessage ?: "Unable to connect to Bluetooth device."
        }
      }
    }

    @SuppressLint("MissingPermission")
    private fun handleConnected(device: BluetoothDevice) {
      userInitiatedDisconnect = false
      _isUserDisconnected.value = false
      reconnectJob?.cancel()
      reconnectJob = null
      activeHostDevice = device
      pendingConnectAddress = null
      val displayName =
        runCatching { device.name?.takeIf { it.isNotBlank() } }.getOrNull() ?: device.address
      _connectionState.value = HidConnectionState.CONNECTED
      _connectedDeviceName.value = displayName
      _connectedDeviceAddress.value = device.address
      _deviceConnectStates.value = mapOf(device.address to "Connected")
      _errorMessage.value = null
      prefs.edit()
        .putString(KEY_LAST_DEVICE_ADDRESS, device.address)
        .putString(KEY_LAST_DEVICE_NAME, displayName)
        .apply()
      startConnectedForegroundService(displayName)
      // Send all-zero reports for all 4 report IDs right after connection is (re)established
      releaseAllInputs()
    }

    @SuppressLint("MissingPermission")
    fun disconnectActive() {
      val hid = hidDevice ?: return
      val target = activeHostDevice ?: return
      try {
        hid.disconnect(target)
      } catch (se: SecurityException) {
        CrashReportStore.recordHandledError("BluetoothHidManager.disconnectActive", se, context)
        _errorMessage.value = "Bluetooth permission is required to disconnect."
      } catch (t: Throwable) {
        CrashReportStore.recordHandledError("BluetoothHidManager.disconnectActive", t, context)
        _errorMessage.value = t.localizedMessage ?: "Failed to disconnect."
      }
    }

    @SuppressLint("MissingPermission")
    fun sendReport(reportId: Int, data: ByteArray): Boolean {
      val hid = hidDevice ?: return false
      val target = activeHostDevice ?: return false
      if (closed) return false
      return try {
        hid.sendReport(target, reportId, data)
      } catch (se: SecurityException) {
        _errorMessage.value = "Bluetooth permission is required to send input."
        false
      } catch (_: Throwable) {
        false
      }
    }

    @SuppressLint("MissingPermission")
    fun close() {
      closed = true
      val hid = hidDevice
      val target = activeHostDevice
      hidDevice = null
      activeHostDevice = null
      if (hid != null) {
        if (target != null) {
          try {
            hid.disconnect(target)
          } catch (_: Throwable) {
          }
        }
        try {
          hid.unregisterApp()
        } catch (_: Throwable) {
        }
        try {
          adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (_: Throwable) {
        }
      }
      runCatching { rawCallbackExecutor.shutdownNow() }
    }
  }
}
