package com.example.nexremote.bluetoothhid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class TouchpadInputMode {
  TOUCHPAD,
  KEYBOARD,
}

data class TouchpadUiState(
  val hidSupported: Boolean = true,
  val registered: Boolean = false,
  val connectionState: HidConnectionState = HidConnectionState.DISCONNECTED,
  val connectedDeviceName: String? = null,
  val connectedDeviceAddress: String? = null,
  val bluetoothEnabled: Boolean = false,
  val bondedDevices: List<BondedBtDevice> = emptyList(),
  val deviceConnectStates: Map<String, String> = emptyMap(),
  val permissionsGranted: Boolean = false,
  val permissionDenied: Boolean = false,
  val inputMode: TouchpadInputMode = TouchpadInputMode.TOUCHPAD,
  val showConnectSheet: Boolean = false,
  val showMoreSheet: Boolean = false,
  val errorMessage: String? = null,
)

object TouchpadPointerMath {
  /**
   * Smooth acceleration curve starting at 1.0x for slow precision moves
   * and rising smoothly to 3.0x for fast swipes.
   */
  fun computeAccelerationGain(speedDpPerSec: Float): Float {
    val t = ((abs(speedDpPerSec) - 50f) / 900f).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    return 1.0f + 2.0f * smooth
  }

  /**
   * Smooth scroll speed gain curve starting at 1.0x for slow drags
   * and rising smoothly to 4.0x for fast swipes.
   */
  fun computeScrollGain(speedDpPerSec: Float): Float {
    val t = ((abs(speedDpPerSec) - 80f) / 1120f).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    return 1.0f + 3.0f * smooth
  }
}

@HiltViewModel
class TouchpadViewModel @Inject constructor(
  private val hidManager: BluetoothHidManager,
) : ViewModel() {

  private data class LocalUiState(
    val permissionsGranted: Boolean = false,
    val permissionDenied: Boolean = false,
    val inputMode: TouchpadInputMode = TouchpadInputMode.TOUCHPAD,
    val showConnectSheet: Boolean = false,
    val showMoreSheet: Boolean = false,
  )

  private val localUiState =
    MutableStateFlow(LocalUiState(permissionsGranted = hidManager.hasRequiredRuntimePermissions()))

  private val _nonAsciiToastEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
  val nonAsciiToastEvents: SharedFlow<Unit> = _nonAsciiToastEvents.asSharedFlow()

  private val hidCoreFlow =
    combine(
      hidManager.hidSupported,
      hidManager.registered,
      hidManager.connectionState,
      hidManager.connectedDeviceName,
      hidManager.connectedDeviceAddress,
    ) { supported, registered, connState, devName, devAddr ->
      HidCoreSnapshot(supported, registered, connState, devName, devAddr)
    }

  private val btEnvFlow =
    combine(
      hidManager.bluetoothEnabled,
      hidManager.bondedDevices,
      hidManager.deviceConnectStates,
      hidManager.errorMessage,
    ) { btEnabled, bonded, connectStates, err ->
      BtEnvSnapshot(btEnabled, bonded, connectStates, err)
    }

  val uiState: StateFlow<TouchpadUiState> =
    combine(hidCoreFlow, btEnvFlow, localUiState) { core, env, local ->
      TouchpadUiState(
        hidSupported = core.hidSupported,
        registered = core.registered,
        connectionState = core.connectionState,
        connectedDeviceName = core.connectedDeviceName,
        connectedDeviceAddress = core.connectedDeviceAddress,
        bluetoothEnabled = env.bluetoothEnabled,
        bondedDevices = env.bondedDevices,
        deviceConnectStates = env.deviceConnectStates,
        permissionsGranted = local.permissionsGranted,
        permissionDenied = local.permissionDenied,
        inputMode = local.inputMode,
        showConnectSheet = local.showConnectSheet,
        showMoreSheet = local.showMoreSheet,
        errorMessage = env.errorMessage,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = TouchpadUiState(permissionsGranted = hidManager.hasRequiredRuntimePermissions()),
    )

  fun onScreenStarted() {
    val granted = hidManager.hasRequiredRuntimePermissions()
    localUiState.value =
      localUiState.value.copy(
        permissionsGranted = granted,
        permissionDenied = false,
      )
    hidManager.refreshEnvironmentState()
    if (granted) {
      hidManager.startSession()
    }
  }

  fun onPermissionsResult(granted: Boolean) {
    localUiState.value =
      localUiState.value.copy(
        permissionsGranted = granted,
        permissionDenied = !granted,
      )
    hidManager.refreshEnvironmentState()
    if (granted) {
      hidManager.startSession()
    }
  }

  fun onResume() {
    val granted = hidManager.hasRequiredRuntimePermissions()
    localUiState.value =
      localUiState.value.copy(
        permissionsGranted = granted,
        permissionDenied = if (granted) false else localUiState.value.permissionDenied,
      )
    hidManager.refreshEnvironmentState()
    if (granted) {
      hidManager.startSession()
    }
  }

  fun onScreenStopped() {
    localUiState.value =
      localUiState.value.copy(
        inputMode = TouchpadInputMode.TOUCHPAD,
        showConnectSheet = false,
        showMoreSheet = false,
      )
    hidManager.releaseAllMouseButtons()
  }

  fun toggleInputMode() {
    val next =
      if (localUiState.value.inputMode == TouchpadInputMode.TOUCHPAD) {
        hidManager.releaseAllMouseButtons()
        TouchpadInputMode.KEYBOARD
      } else {
        TouchpadInputMode.TOUCHPAD
      }
    localUiState.value = localUiState.value.copy(inputMode = next)
  }

  fun openConnectSheet() {
    hidManager.refreshEnvironmentState()
    localUiState.value = localUiState.value.copy(showConnectSheet = true)
  }

  fun dismissConnectSheet() {
    localUiState.value = localUiState.value.copy(showConnectSheet = false)
  }

  fun openMoreSheet() {
    localUiState.value = localUiState.value.copy(showMoreSheet = true)
  }

  fun dismissMoreSheet() {
    localUiState.value = localUiState.value.copy(showMoreSheet = false)
  }

  fun connectToBondedDevice(address: String) {
    hidManager.connectToDevice(address)
  }

  fun disconnect() {
    hidManager.disconnectActiveDevice()
  }

  fun clearError() {
    hidManager.clearError()
  }

  fun onRelativeMove(dx: Int, dy: Int) {
    hidManager.sendMouseMove(dx, dy)
  }

  fun onMouseScroll(wheelDelta: Int, panDelta: Int = 0) {
    hidManager.sendMouseScroll(wheelDelta, panDelta)
  }

  fun onLeftButtonDown(down: Boolean) {
    hidManager.setLeftButtonDown(down)
  }

  fun onReleaseAllButtons() {
    hidManager.releaseAllMouseButtons()
  }

  fun onLeftClick() {
    hidManager.sendLeftClick()
  }

  fun onRightClick() {
    hidManager.sendRightClick()
  }

  fun onEnterKey() {
    hidManager.sendKeyPress(HidKeyMap.MOD_NONE, HidKeyMap.KEY_ENTER)
  }

  fun onBackspaceKey() {
    hidManager.sendKeyPress(HidKeyMap.MOD_NONE, HidKeyMap.KEY_BACKSPACE)
  }

  fun onConsumerKey(usageId: Int) {
    hidManager.sendConsumerKey(usageId)
  }

  fun onKeyPress(keyCode: Byte) {
    hidManager.sendKeyPress(HidKeyMap.MOD_NONE, keyCode)
  }

  fun onDpadKeyDown(keyCode: Byte) {
    hidManager.sendKeyDown(HidKeyMap.MOD_NONE, keyCode)
  }

  fun onDpadKeyUp() {
    hidManager.sendKeyRelease()
  }

  fun onPowerButton() {
    hidManager.sendPowerDown()
  }

  fun onSoftKeyboardTextChanged(newText: String) {
    val diff = HidKeyMap.diffSentinelInput(newText)
    repeat(diff.backspaceCount) {
      hidManager.sendKeyPress(HidKeyMap.MOD_NONE, HidKeyMap.KEY_BACKSPACE)
    }
    var warnedUnsupported = false
    for (ch in diff.insertedText) {
      val mapped = HidKeyMap.mapChar(ch)
      if (mapped != null) {
        hidManager.sendKeyPress(mapped.modifier, mapped.keyCode)
      } else if (!warnedUnsupported) {
        warnedUnsupported = true
        _nonAsciiToastEvents.tryEmit(Unit)
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    hidManager.releaseAllMouseButtons()
  }

  private data class HidCoreSnapshot(
    val hidSupported: Boolean,
    val registered: Boolean,
    val connectionState: HidConnectionState,
    val connectedDeviceName: String?,
    val connectedDeviceAddress: String?,
  )

  private data class BtEnvSnapshot(
    val bluetoothEnabled: Boolean,
    val bondedDevices: List<BondedBtDevice>,
    val deviceConnectStates: Map<String, String>,
    val errorMessage: String?,
  )
}
