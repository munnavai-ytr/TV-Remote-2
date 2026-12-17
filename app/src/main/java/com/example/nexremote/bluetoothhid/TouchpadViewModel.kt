package com.example.nexremote.bluetoothhid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

enum class TouchpadInputMode {
  TOUCHPAD,
  KEYBOARD,
}

enum class TwoFingerGestureDecision {
  UNDECIDED,
  SCROLL,
  PINCH,
}

enum class ThreeFingerSwipeAction {
  NONE,
  BACK,
  FORWARD,
  HOME,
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
  val ctrlArmed: Boolean = false,
  val altArmed: Boolean = false,
  val showConnectSheet: Boolean = false,
  val showMoreSheet: Boolean = false,
  val errorMessage: String? = null,
)

object ScrollTuning {
  const val NOTCH_DISTANCE_DP: Float = 36f
  const val MIN_GAIN: Float = 1.0f
  const val MAX_GAIN: Float = 1.5f
  const val GAIN_START_SPEED_DP_PER_SEC: Float = 80f
  const val FULL_GAIN_SPEED_DP_PER_SEC: Float = 1200f

  const val MAX_NOTCHES_PER_REPORT: Int = 2
  const val MIN_REPORT_INTERVAL_MS: Long = 40L

  const val MOMENTUM_MIN_START_SPEED_NOTCHES_PER_SEC: Float = 8f
  const val MOMENTUM_MAX_INITIAL_SPEED_NOTCHES_PER_SEC: Float = 10f
  const val MOMENTUM_DECAY_PER_FRAME: Float = 0.88f
  const val MOMENTUM_FRAME_INTERVAL_MS: Long = 16L
  const val MOMENTUM_STOP_SPEED_NOTCHES_PER_SEC: Float = 1.5f
  const val MOMENTUM_MAX_TOTAL_NOTCHES: Int = 5

  const val PINCH_NOTCH_DISTANCE_DP: Float = 40f
  const val PINCH_MAX_NOTCHES_PER_REPORT: Int = 1
  const val PINCH_MIN_REPORT_INTERVAL_MS: Long = 60L
}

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
   * and rising smoothly to 1.5x at 1200 dp/s.
   */
  fun computeScrollGain(speedDpPerSec: Float): Float {
    val span =
      (ScrollTuning.FULL_GAIN_SPEED_DP_PER_SEC - ScrollTuning.GAIN_START_SPEED_DP_PER_SEC)
        .coerceAtLeast(1f)
    val t = ((abs(speedDpPerSec) - ScrollTuning.GAIN_START_SPEED_DP_PER_SEC) / span).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    return ScrollTuning.MIN_GAIN + (ScrollTuning.MAX_GAIN - ScrollTuning.MIN_GAIN) * smooth
  }

  /**
   * Once two fingers have moved at least [thresholdPx] (12dp), classifies the gesture
   * as PINCH when inter-finger distance changed more than their average position,
   * otherwise SCROLL.
   */
  fun classifyTwoFingerGesture(
    avgDistancePx: Float,
    spreadDeltaPx: Float,
    thresholdPx: Float,
  ): TwoFingerGestureDecision {
    if (max(avgDistancePx, spreadDeltaPx) < thresholdPx) {
      return TwoFingerGestureDecision.UNDECIDED
    }
    return if (spreadDeltaPx > avgDistancePx) {
      TwoFingerGestureDecision.PINCH
    } else {
      TwoFingerGestureDecision.SCROLL
    }
  }

  /**
   * Classifies a three-finger swipe once total displacement crosses [thresholdPx] (>48dp).
   */
  fun classifyThreeFingerSwipe(
    netDxPx: Float,
    netDyPx: Float,
    thresholdPx: Float,
  ): ThreeFingerSwipeAction {
    if (hypot(netDxPx, netDyPx) <= thresholdPx) {
      return ThreeFingerSwipeAction.NONE
    }
    return if (abs(netDxPx) >= abs(netDyPx)) {
      if (netDxPx < 0f) ThreeFingerSwipeAction.BACK else ThreeFingerSwipeAction.FORWARD
    } else {
      if (netDyPx < 0f) ThreeFingerSwipeAction.HOME else ThreeFingerSwipeAction.NONE
    }
  }

  fun isWithinTapAndDragWindow(
    elapsedMs: Long,
    distancePx: Float,
    maxDistancePx: Float,
    maxWindowMs: Long = 250L,
  ): Boolean {
    return elapsedMs in 0L..maxWindowMs && distancePx <= maxDistancePx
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
    val ctrlArmed: Boolean = false,
    val altArmed: Boolean = false,
    val showConnectSheet: Boolean = false,
    val showMoreSheet: Boolean = false,
  )

  private val localUiState =
    MutableStateFlow(LocalUiState(permissionsGranted = hidManager.hasRequiredRuntimePermissions()))

  private val _nonAsciiToastEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
  val nonAsciiToastEvents: SharedFlow<Unit> = _nonAsciiToastEvents.asSharedFlow()

  init {
    hidManager.connectionState
      .onEach { connState ->
        if (connState != HidConnectionState.CONNECTED) {
          clearStickyModifiers()
        }
      }
      .launchIn(viewModelScope)
  }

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
        ctrlArmed = local.ctrlArmed,
        altArmed = local.altArmed,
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
        ctrlArmed = false,
        altArmed = false,
        showConnectSheet = false,
        showMoreSheet = false,
      )
    hidManager.releaseAllInputs()
  }

  fun onScreenPaused() {
    hidManager.releaseAllInputs()
  }

  fun toggleInputMode() {
    val next =
      if (localUiState.value.inputMode == TouchpadInputMode.TOUCHPAD) {
        hidManager.releaseAllInputs()
        TouchpadInputMode.KEYBOARD
      } else {
        TouchpadInputMode.TOUCHPAD
      }
    localUiState.value =
      localUiState.value.copy(
        inputMode = next,
        ctrlArmed = false,
        altArmed = false,
      )
  }

  fun toggleCtrlSticky() {
    val current = localUiState.value
    localUiState.value = current.copy(ctrlArmed = !current.ctrlArmed)
  }

  fun toggleAltSticky() {
    val current = localUiState.value
    localUiState.value = current.copy(altArmed = !current.altArmed)
  }

  fun clearStickyModifiers() {
    val current = localUiState.value
    if (current.ctrlArmed || current.altArmed) {
      localUiState.value = current.copy(ctrlArmed = false, altArmed = false)
    }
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

  fun onPinchZoom(wheelDelta: Int) {
    hidManager.sendPinchZoom(wheelDelta)
  }

  fun onPinchEnd() {
    hidManager.schedulePinchCtrlRelease(150L)
  }

  fun onReleasePinchCtrlNow() {
    hidManager.releasePinchCtrlNow()
  }

  fun onLeftButtonDown(down: Boolean) {
    hidManager.setLeftButtonDown(down)
  }

  fun onReleaseAllButtons() {
    hidManager.releaseAllMouseButtons()
  }

  fun onReleaseAllInputs() {
    hidManager.releaseAllInputs()
  }

  fun onLeftClick() {
    hidManager.sendLeftClick()
  }

  fun onRightClick() {
    hidManager.sendRightClick()
  }

  fun onMiddleClick() {
    hidManager.sendMiddleClick()
  }

  fun onEnterKey() {
    val mod = consumeArmedModifiers()
    hidManager.sendKeyPress(mod, HidKeyMap.KEY_ENTER)
  }

  fun onBackspaceKey() {
    val mod = consumeArmedModifiers()
    hidManager.sendKeyPress(mod, HidKeyMap.KEY_BACKSPACE)
  }

  fun onConsumerKey(usageId: Int) {
    hidManager.sendConsumerKey(usageId)
  }

  fun onConsumerRepeatStep(usageId: Int) {
    hidManager.sendConsumerRepeatStep(usageId)
  }

  fun onKeyPress(keyCode: Byte) {
    val mod = consumeArmedModifiers()
    hidManager.sendKeyPress(mod, keyCode)
  }

  fun onKeyRepeatStep(keyCode: Byte) {
    val mod = consumeArmedModifiers()
    hidManager.sendKeyRepeatStep(mod, keyCode)
  }

  fun onDpadKeyDown(keyCode: Byte) {
    val mod = consumeArmedModifiers()
    hidManager.sendKeyDown(mod, keyCode)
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
      val mod = consumeArmedModifiers()
      hidManager.sendKeyPress(mod, HidKeyMap.KEY_BACKSPACE)
    }
    var warnedUnsupported = false
    for (ch in diff.insertedText) {
      val mapped = HidKeyMap.mapChar(ch)
      if (mapped != null) {
        val extraMod = consumeArmedModifiers()
        val combinedMod = (mapped.modifier.toInt() or extraMod.toInt()).toByte()
        hidManager.sendKeyPress(combinedMod, mapped.keyCode)
      } else if (!warnedUnsupported) {
        warnedUnsupported = true
        _nonAsciiToastEvents.tryEmit(Unit)
      }
    }
  }

  private fun consumeArmedModifiers(): Byte {
    val current = localUiState.value
    if (!current.ctrlArmed && !current.altArmed) {
      return HidKeyMap.MOD_NONE
    }
    val mask =
      ((if (current.ctrlArmed) HidKeyMap.MOD_LEFT_CTRL.toInt() else 0) or
        (if (current.altArmed) HidKeyMap.MOD_LEFT_ALT.toInt() else 0)).toByte()
    localUiState.value = current.copy(ctrlArmed = false, altArmed = false)
    return mask
  }

  override fun onCleared() {
    super.onCleared()
    hidManager.releaseAllInputs()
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
