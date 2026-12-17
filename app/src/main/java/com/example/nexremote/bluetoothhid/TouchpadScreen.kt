package com.example.nexremote.bluetoothhid

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nexremote.presentation.guide.GuideTargets
import com.example.nexremote.presentation.guide.guideTarget
import com.example.nexremote.presentation.theme.AmberSignal
import com.example.nexremote.presentation.theme.CoralDanger
import com.example.nexremote.presentation.theme.EmeraldOnline
import com.example.nexremote.presentation.theme.HairlineBorder
import com.example.nexremote.presentation.theme.HairlineSubtle
import com.example.nexremote.presentation.theme.MutedTertiary
import com.example.nexremote.presentation.theme.NexMonoTextStyle
import com.example.nexremote.presentation.theme.NexSpacing
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

interface HardwareVolumeKeyHost {
  fun setVolumeKeyInterceptor(handler: ((KeyEvent) -> Boolean)?)
}

private enum class ScrollAxis {
  VERTICAL,
  HORIZONTAL,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TouchpadScreen(
  onBackClick: () -> Unit,
  modifier: Modifier = Modifier,
  onOpenTutorial: () -> Unit = {},
  viewModel: TouchpadViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val view = LocalView.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val density = LocalDensity.current
  val scope = rememberCoroutineScope()

  // Keep screen awake while TouchpadScreen is active
  DisposableEffect(view) {
    val window = context.findActivity()?.window
    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    view.keepScreenOn = true
    onDispose {
      view.keepScreenOn = false
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  // Start session when supported/permitted; keep connection alive across navigation
  DisposableEffect(viewModel) {
    viewModel.onScreenStarted()
    onDispose {
      viewModel.onScreenStopped()
    }
  }

  var isForeground by remember {
    mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
  }

  // Track foreground state and refresh permissions/Bluetooth on resume
  DisposableEffect(lifecycleOwner) {
    val observer =
      LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_RESUME -> {
            isForeground = true
            viewModel.onResume()
          }
          Lifecycle.Event.ON_PAUSE -> {
            isForeground = false
            viewModel.onScreenPaused()
          }
          Lifecycle.Event.ON_STOP -> {
            isForeground = false
            viewModel.onReleaseAllInputs()
          }
          else -> Unit
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      isForeground = false
      viewModel.onScreenPaused()
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  // Intercept hardware Volume + / - keys while TouchpadScreen is open and in foreground
  val volumeRepeatJob = remember { mutableStateOf<Job?>(null) }
  val activeVolumeKeyCode = remember { mutableStateOf<Int?>(null) }
  val latestForeground by rememberUpdatedState(isForeground)

  fun cancelHardwareVolumeRepeat() {
    activeVolumeKeyCode.value = null
    volumeRepeatJob.value?.cancel()
    volumeRepeatJob.value = null
  }

  fun handleHardwareVolumeEvent(keyEvent: KeyEvent): Boolean {
    if (!latestForeground) {
      cancelHardwareVolumeRepeat()
      return false
    }
    val usage =
      when (keyEvent.keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> HidDescriptors.CONSUMER_USAGE_VOLUME_UP
        KeyEvent.KEYCODE_VOLUME_DOWN -> HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN
        else -> return false
      }
    when (keyEvent.action) {
      KeyEvent.ACTION_DOWN -> {
        if (keyEvent.isCanceled) {
          cancelHardwareVolumeRepeat()
          return true
        }
        if (keyEvent.repeatCount == 0 && activeVolumeKeyCode.value != keyEvent.keyCode) {
          activeVolumeKeyCode.value = keyEvent.keyCode
          volumeRepeatJob.value?.cancel()
          viewModel.onConsumerKey(usage)
          volumeRepeatJob.value =
            scope.launch {
              delay(400L)
              while (isActive && latestForeground) {
                viewModel.onConsumerRepeatStep(usage)
                delay(200L)
              }
            }
        }
        return true
      }
      KeyEvent.ACTION_UP -> {
        if (activeVolumeKeyCode.value == keyEvent.keyCode || keyEvent.isCanceled) {
          cancelHardwareVolumeRepeat()
        }
        return true
      }
      else -> {
        if (keyEvent.isCanceled) {
          cancelHardwareVolumeRepeat()
        }
      }
    }
    return true
  }

  DisposableEffect(context, isForeground) {
    val volumeHost = context.findActivity() as? HardwareVolumeKeyHost
    if (isForeground) {
      volumeHost?.setVolumeKeyInterceptor { keyEvent -> handleHardwareVolumeEvent(keyEvent) }
    } else {
      cancelHardwareVolumeRepeat()
      volumeHost?.setVolumeKeyInterceptor(null)
    }
    onDispose {
      cancelHardwareVolumeRepeat()
      volumeHost?.setVolumeKeyInterceptor(null)
    }
  }

  // Ensure any held inputs or pinch Ctrl modifier are released if switching modes
  LaunchedEffect(state.inputMode) {
    if (state.inputMode != TouchpadInputMode.TOUCHPAD) {
      viewModel.onReleaseAllInputs()
    }
  }

  // Show toast once when user types unsupported non-US characters (e.g. Bengali / emoji)
  LaunchedEffect(viewModel) {
    viewModel.nonAsciiToastEvents.collect {
      Toast.makeText(
          context,
          "Only English letters, numbers and symbols can be typed.",
          Toast.LENGTH_SHORT,
        )
        .show()
    }
  }

  val bluetoothPermissionsLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      val allGranted = result.values.isNotEmpty() && result.values.all { it }
      viewModel.onPermissionsResult(allGranted)
    }

  val enableBluetoothLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      viewModel.onResume()
    }

  val discoverableLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      viewModel.onResume()
    }

  // Request BLUETOOTH_CONNECT & BLUETOOTH_ADVERTISE on open (Android 12+)
  LaunchedEffect(state.hidSupported) {
    if (state.hidSupported &&
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
      !state.permissionsGranted
    ) {
      bluetoothPermissionsLauncher.launch(
        arrayOf(
          Manifest.permission.BLUETOOTH_CONNECT,
          Manifest.permission.BLUETOOTH_ADVERTISE,
        )
      )
    }
  }

  var hiddenEditText by remember { mutableStateOf<EditText?>(null) }

  // Manage soft keyboard visibility strictly according to inputMode
  LaunchedEffect(state.inputMode, hiddenEditText, state.hidSupported, state.permissionsGranted) {
    val edit = hiddenEditText ?: return@LaunchedEffect
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    if (state.hidSupported && state.permissionsGranted && state.inputMode == TouchpadInputMode.KEYBOARD) {
      edit.requestFocus()
      edit.setSelection(edit.text?.length ?: 0)
      imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
    } else {
      imm?.hideSoftInputFromWindow(edit.windowToken, 0)
      edit.clearFocus()
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .onPreviewKeyEvent { keyEvent -> handleHardwareVolumeEvent(keyEvent.nativeKeyEvent) }
        .padding(NexSpacing.md),
  ) {
    when {
      !state.hidSupported -> {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, HairlineBorder),
          modifier = Modifier.align(Alignment.Center).padding(NexSpacing.lg),
        ) {
          Column(
            modifier = Modifier.padding(NexSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NexSpacing.md),
          ) {
            Text(
              text = "This phone does not support Bluetooth mouse/keyboard mode",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("bt_touchpad_unsupported_message"),
            )
            OutlinedButton(
              onClick = onBackClick,
              border = BorderStroke(1.dp, HairlineBorder),
              modifier = Modifier.testTag("bt_touchpad_unsupported_back_button"),
            ) {
              Text("Go Back")
            }
          }
        }
      }

      !state.permissionsGranted && state.permissionDenied -> {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, HairlineBorder),
          modifier = Modifier.align(Alignment.Center).padding(NexSpacing.lg),
        ) {
          Column(
            modifier = Modifier.padding(NexSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NexSpacing.md),
          ) {
            Text(
              text = "Bluetooth Nearby Devices permission is required to act as a wireless touchpad and keyboard.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("bt_touchpad_permission_denied_text"),
            )
            Button(
              onClick = {
                val intent =
                  Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                  }
                runCatching { context.startActivity(intent) }
              },
              modifier = Modifier.testTag("bt_touchpad_open_settings_button"),
            ) {
              Text("Open App Settings")
            }
          }
        }
      }

      else -> {
        // Hidden 1dp transparent EditText with sentinel buffer for KEYBOARD mode
        if (state.inputMode == TouchpadInputMode.KEYBOARD) {
          AndroidView(
            factory = { ctx ->
              EditText(ctx).apply {
                inputType =
                  InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                background = null
                isCursorVisible = false
                setTextColor(android.graphics.Color.TRANSPARENT)
                setHintTextColor(android.graphics.Color.TRANSPARENT)
                setText(HidKeyMap.SENTINEL_BUFFER)
                setSelection(HidKeyMap.SENTINEL_BUFFER.length)

                var isResetting = false
                addTextChangedListener(
                  object : TextWatcher {
                    override fun beforeTextChanged(
                      s: CharSequence?,
                      start: Int,
                      count: Int,
                      after: Int,
                    ) = Unit

                    override fun onTextChanged(
                      s: CharSequence?,
                      start: Int,
                      before: Int,
                      count: Int,
                    ) = Unit

                    override fun afterTextChanged(s: Editable?) {
                      if (isResetting || s == null) return
                      val current = s.toString()
                      if (current == HidKeyMap.SENTINEL_BUFFER) return
                      viewModel.onSoftKeyboardTextChanged(current)
                      isResetting = true
                      setText(HidKeyMap.SENTINEL_BUFFER)
                      setSelection(HidKeyMap.SENTINEL_BUFFER.length)
                      isResetting = false
                    }
                  }
                )

                setOnEditorActionListener { _, actionId, event ->
                  if (actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_ACTION_SEND ||
                    actionId == EditorInfo.IME_ACTION_NEXT ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                  ) {
                    viewModel.onEnterKey()
                    true
                  } else {
                    false
                  }
                }

                setOnKeyListener { _, keyCode, event ->
                  if (event?.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ENTER) {
                    viewModel.onEnterKey()
                    true
                  } else {
                    false
                  }
                }
              }
            },
            update = { edit ->
              hiddenEditText = edit
            },
            modifier =
              Modifier
                .size(1.dp)
                .alpha(0f)
                .testTag("bt_touchpad_hidden_input"),
          )
        } else {
          DisposableEffect(Unit) {
            hiddenEditText = null
            onDispose {}
          }
        }

        val isConnected = state.connectionState == HidConnectionState.CONNECTED
        val latestConnected by rememberUpdatedState(isConnected)
        val latestInputMode by rememberUpdatedState(state.inputMode)

        val tapSlopPx = with(density) { 10.dp.toPx() }
        val twoFingerSlopPx = with(density) { 12.dp.toPx() }
        val tapDragWindowPx = with(density) { 40.dp.toPx() }
        val threeFingerSwipePx = with(density) { 48.dp.toPx() }
        val pinchNotchPx = with(density) { ScrollTuning.PINCH_NOTCH_DISTANCE_DP.dp.toPx() }
        val scrollNotchPx = with(density) { ScrollTuning.NOTCH_DISTANCE_DP.dp.toPx() }
        val densityVal = density.density.coerceAtLeast(1f)

        val sharedMomentumJob = remember { mutableStateOf<Job?>(null) }
        DisposableEffect(Unit) {
          onDispose {
            sharedMomentumJob.value?.cancel()
            sharedMomentumJob.value = null
            viewModel.onReleaseAllInputs()
          }
        }

        fun launchScrollMomentum(axis: ScrollAxis, initialVelNotchesPerSec: Float) {
          sharedMomentumJob.value?.cancel()
          if (abs(initialVelNotchesPerSec) <= ScrollTuning.MOMENTUM_MIN_START_SPEED_NOTCHES_PER_SEC) {
            return
          }
          sharedMomentumJob.value =
            scope.launch {
              var vel =
                initialVelNotchesPerSec.coerceIn(
                  -ScrollTuning.MOMENTUM_MAX_INITIAL_SPEED_NOTCHES_PER_SEC,
                  ScrollTuning.MOMENTUM_MAX_INITIAL_SPEED_NOTCHES_PER_SEC,
                )
              var accum = 0f
              var totalNotchesSent = 0
              var lastMomentumEmitMs = 0L
              while (
                isActive &&
                  abs(vel) >= ScrollTuning.MOMENTUM_STOP_SPEED_NOTCHES_PER_SEC &&
                  totalNotchesSent < ScrollTuning.MOMENTUM_MAX_TOTAL_NOTCHES &&
                  latestConnected &&
                  latestForeground
              ) {
                delay(ScrollTuning.MOMENTUM_FRAME_INTERVAL_MS)
                accum += vel * (ScrollTuning.MOMENTUM_FRAME_INTERVAL_MS / 1000f)
                val nowMs = System.currentTimeMillis()
                val intervalElapsed =
                  lastMomentumEmitMs == 0L ||
                    (nowMs - lastMomentumEmitMs) >= ScrollTuning.MIN_REPORT_INTERVAL_MS
                if (intervalElapsed) {
                  val rawNotches = accum.toInt()
                  val remainingBudget = ScrollTuning.MOMENTUM_MAX_TOTAL_NOTCHES - totalNotchesSent
                  if (rawNotches != 0 && remainingBudget > 0) {
                    val capped =
                      rawNotches.coerceIn(
                        -ScrollTuning.MAX_NOTCHES_PER_REPORT,
                        ScrollTuning.MAX_NOTCHES_PER_REPORT,
                      )
                    val step =
                      if (abs(capped) > remainingBudget) {
                        if (capped > 0) remainingBudget else -remainingBudget
                      } else {
                        capped
                      }
                    if (step != 0) {
                      accum = (accum - step).coerceIn(-0.99f, 0.99f)
                      totalNotchesSent += abs(step)
                      lastMomentumEmitMs = nowMs
                      if (axis == ScrollAxis.VERTICAL) {
                        viewModel.onMouseScroll(wheelDelta = step, panDelta = 0)
                      } else {
                        viewModel.onMouseScroll(wheelDelta = 0, panDelta = step)
                      }
                    }
                  }
                }
                vel *= ScrollTuning.MOMENTUM_DECAY_PER_FRAME
              }
            }
        }

        val surfaceColor =
          if (state.inputMode == TouchpadInputMode.KEYBOARD) {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
          } else {
            MaterialTheme.colorScheme.surface
          }

        // Main touchpad surface + right-edge vertical scroll strip
        Surface(
          shape = MaterialTheme.shapes.large,
          color = surfaceColor,
          border = BorderStroke(1.dp, HairlineBorder),
          modifier = Modifier.fillMaxSize(),
        ) {
          Row(modifier = Modifier.fillMaxSize()) {
            // Left/Main touchpad pointer surface
            Box(
              modifier =
                Modifier
                  .weight(1f)
                  .fillMaxHeight()
                  .pointerInput(state.inputMode, isConnected) {
                    if (latestInputMode != TouchpadInputMode.TOUCHPAD) return@pointerInput

                    try {
                      awaitPointerEventScope {
                        val startPositions = mutableMapOf<PointerId, Offset>()
                        var maxPointers = 0
                        var firstDownMs = 0L
                        var maxTravelPx = 0f
                        var isDragging = false
                        var isTapDragging = false
                        var dragHapticFired = false
                        var lastSingleTapUpMs = 0L
                        var lastSingleTapPos = Offset.Zero
                        var lastSingleFingerPos = Offset.Zero
                        var isScrolling = false
                        var lockedAxis: ScrollAxis? = null
                        var twoFingerDecision = TwoFingerGestureDecision.UNDECIDED
                        var twoFingerAnchorAvg = Offset.Zero
                        var twoFingerAnchorSpread = 0f
                        var lastTwoFingerSpread = 0f
                        var pinchNotchRemainder = 0f
                        var lastPinchEmitNs = 0L
                        var pinchActivatedInGesture = false
                        var twoFingerNetDx = 0f
                        var twoFingerNetDy = 0f
                        var threeFingerNetDx = 0f
                        var threeFingerNetDy = 0f
                        var threeFingerSwipeFired = false
                        var scrollNotchRemainder = 0f
                        var lastScrollSampleMs = 0L
                        var lastScrollEmitNs = 0L
                        var smoothedVelNotchesPerSec = 0f
                        var lastScrollVelMs = 0L
                        var remX = 0f
                        var remY = 0f
                        var bufferedDx = 0f
                        var bufferedDy = 0f
                        var lastEmitNs = 0L
                        var lastSampleMs = 0L
                        var longPressJob: Job? = null
                        var gestureActive = false

                        fun resetState() {
                          longPressJob?.cancel()
                          longPressJob = null
                          startPositions.clear()
                          maxPointers = 0
                          firstDownMs = 0L
                          maxTravelPx = 0f
                          isDragging = false
                          isTapDragging = false
                          dragHapticFired = false
                          isScrolling = false
                          lockedAxis = null
                          twoFingerDecision = TwoFingerGestureDecision.UNDECIDED
                          twoFingerAnchorAvg = Offset.Zero
                          twoFingerAnchorSpread = 0f
                          lastTwoFingerSpread = 0f
                          pinchNotchRemainder = 0f
                          lastPinchEmitNs = 0L
                          pinchActivatedInGesture = false
                          twoFingerNetDx = 0f
                          twoFingerNetDy = 0f
                          threeFingerNetDx = 0f
                          threeFingerNetDy = 0f
                          threeFingerSwipeFired = false
                          scrollNotchRemainder = 0f
                          lastScrollSampleMs = 0L
                          lastScrollEmitNs = 0L
                          smoothedVelNotchesPerSec = 0f
                          lastScrollVelMs = 0L
                          remX = 0f
                          remY = 0f
                          bufferedDx = 0f
                          bufferedDy = 0f
                          lastEmitNs = 0L
                          lastSampleMs = 0L
                          gestureActive = false
                        }

                        fun flushMove(force: Boolean) {
                          val nowNs = System.nanoTime()
                          if (!force && nowNs - lastEmitNs < 16_000_000L) return
                          remX += bufferedDx
                          remY += bufferedDy
                          bufferedDx = 0f
                          bufferedDy = 0f
                          val ix = remX.toInt()
                          val iy = remY.toInt()
                          remX -= ix
                          remY -= iy
                          lastEmitNs = nowNs
                          if ((ix != 0 || iy != 0) && latestConnected) {
                            viewModel.onRelativeMove(ix, iy)
                          }
                        }

                        fun flushScroll(axis: ScrollAxis, force: Boolean) {
                          val nowNs = System.nanoTime()
                          val minIntervalNs = ScrollTuning.MIN_REPORT_INTERVAL_MS * 1_000_000L
                          if (lastScrollEmitNs > 0L && nowNs - lastScrollEmitNs < minIntervalNs) {
                            return
                          }
                          if (!force && abs(scrollNotchRemainder) < 1f) return
                          val notches =
                            scrollNotchRemainder
                              .toInt()
                              .coerceIn(
                                -ScrollTuning.MAX_NOTCHES_PER_REPORT,
                                ScrollTuning.MAX_NOTCHES_PER_REPORT,
                              )
                          if (notches != 0) {
                            scrollNotchRemainder =
                              (scrollNotchRemainder - notches).coerceIn(-0.99f, 0.99f)
                            lastScrollEmitNs = nowNs
                            if (latestConnected) {
                              if (axis == ScrollAxis.VERTICAL) {
                                viewModel.onMouseScroll(wheelDelta = notches, panDelta = 0)
                              } else {
                                viewModel.onMouseScroll(wheelDelta = 0, panDelta = notches)
                              }
                            }
                          }
                        }

                        fun flushPinch(force: Boolean) {
                          val nowNs = System.nanoTime()
                          val minIntervalNs = ScrollTuning.PINCH_MIN_REPORT_INTERVAL_MS * 1_000_000L
                          if (lastPinchEmitNs > 0L && nowNs - lastPinchEmitNs < minIntervalNs) {
                            return
                          }
                          if (!force && abs(pinchNotchRemainder) < 1f) return
                          val notches =
                            pinchNotchRemainder
                              .toInt()
                              .coerceIn(
                                -ScrollTuning.PINCH_MAX_NOTCHES_PER_REPORT,
                                ScrollTuning.PINCH_MAX_NOTCHES_PER_REPORT,
                              )
                          if (notches != 0) {
                            pinchNotchRemainder =
                              (pinchNotchRemainder - notches).coerceIn(-0.99f, 0.99f)
                            lastPinchEmitNs = nowNs
                            if (latestConnected) {
                              viewModel.onPinchZoom(wheelDelta = notches)
                            }
                          }
                        }

                        while (true) {
                          val event = awaitPointerEvent()
                          val changes = event.changes
                          val pressedChanges = changes.filter { it.pressed }
                          val nowMs = System.currentTimeMillis()

                          if (gestureActive && (!latestForeground || changes.isEmpty())) {
                            viewModel.onReleaseAllInputs()
                            resetState()
                            continue
                          }

                          if (!gestureActive && pressedChanges.isNotEmpty()) {
                            sharedMomentumJob.value?.cancel()
                            sharedMomentumJob.value = null
                            gestureActive = true
                            firstDownMs = nowMs
                            lastSampleMs = nowMs
                            lastScrollSampleMs = nowMs
                            lastEmitNs = System.nanoTime()
                            lastScrollEmitNs = 0L
                            lastPinchEmitNs = 0L
                            maxPointers = pressedChanges.size
                            pressedChanges.forEach { c ->
                              startPositions[c.id] = c.position
                            }
                            when (pressedChanges.size) {
                              1 -> {
                                val downPos = pressedChanges.first().position
                                lastSingleFingerPos = downPos
                                val elapsedSinceTap = nowMs - lastSingleTapUpMs
                                val distFromTap = (downPos - lastSingleTapPos).getDistance()
                                val withinTapDrag =
                                  lastSingleTapUpMs > 0L &&
                                    TouchpadPointerMath.isWithinTapAndDragWindow(
                                      elapsedMs = elapsedSinceTap,
                                      distancePx = distFromTap,
                                      maxDistancePx = tapDragWindowPx,
                                    )
                                lastSingleTapUpMs = 0L
                                if (withinTapDrag) {
                                  isTapDragging = true
                                  isDragging = true
                                  dragHapticFired = false
                                  if (latestConnected) {
                                    viewModel.onLeftButtonDown(true)
                                  }
                                } else {
                                  longPressJob =
                                    scope.launch {
                                      delay(350L)
                                      if (gestureActive &&
                                        maxPointers == 1 &&
                                        maxTravelPx < tapSlopPx &&
                                        !isDragging &&
                                        latestInputMode == TouchpadInputMode.TOUCHPAD
                                      ) {
                                        isDragging = true
                                        if (latestConnected) {
                                          viewModel.onLeftButtonDown(true)
                                          performStrongHaptic(view)
                                        }
                                      }
                                    }
                                }
                              }
                              2 -> {
                                lastSingleTapUpMs = 0L
                                val p0 = pressedChanges[0].position
                                val p1 = pressedChanges[1].position
                                twoFingerAnchorAvg = (p0 + p1) / 2f
                                twoFingerAnchorSpread = (p0 - p1).getDistance()
                                lastTwoFingerSpread = twoFingerAnchorSpread
                                twoFingerDecision = TwoFingerGestureDecision.UNDECIDED
                              }
                              else -> {
                                lastSingleTapUpMs = 0L
                                threeFingerNetDx = 0f
                                threeFingerNetDy = 0f
                                threeFingerSwipeFired = false
                              }
                            }
                          } else if (gestureActive) {
                            for (c in pressedChanges) {
                              if (c.id !in startPositions) {
                                startPositions[c.id] = c.position
                              }
                              val origin = startPositions[c.id]
                              if (origin != null) {
                                maxTravelPx = max(maxTravelPx, (c.position - origin).getDistance())
                              }
                            }
                            if (pressedChanges.size > maxPointers) {
                              val prevMax = maxPointers
                              maxPointers = pressedChanges.size
                              longPressJob?.cancel()
                              longPressJob = null
                              // Higher finger count immediately cancels cursor movement & drag
                              bufferedDx = 0f
                              bufferedDy = 0f
                              remX = 0f
                              remY = 0f
                              lastScrollSampleMs = nowMs
                              if (isDragging) {
                                isDragging = false
                                isTapDragging = false
                                if (latestConnected) {
                                  viewModel.onLeftButtonDown(false)
                                } else {
                                  viewModel.onReleaseAllButtons()
                                }
                              }
                              if (maxPointers == 2 && prevMax < 2 && pressedChanges.size == 2) {
                                val p0 = pressedChanges[0].position
                                val p1 = pressedChanges[1].position
                                twoFingerAnchorAvg = (p0 + p1) / 2f
                                twoFingerAnchorSpread = (p0 - p1).getDistance()
                                lastTwoFingerSpread = twoFingerAnchorSpread
                                twoFingerDecision = TwoFingerGestureDecision.UNDECIDED
                                twoFingerNetDx = 0f
                                twoFingerNetDy = 0f
                                pinchNotchRemainder = 0f
                                pinchActivatedInGesture = false
                              }
                              if (maxPointers >= 3 && prevMax < 3) {
                                // 3rd finger cancels any two-finger scroll/pinch state and switches category
                                isScrolling = false
                                lockedAxis = null
                                scrollNotchRemainder = 0f
                                smoothedVelNotchesPerSec = 0f
                                if (twoFingerDecision == TwoFingerGestureDecision.PINCH || pinchActivatedInGesture) {
                                  viewModel.onReleasePinchCtrlNow()
                                }
                                twoFingerDecision = TwoFingerGestureDecision.UNDECIDED
                                pinchNotchRemainder = 0f
                                pinchActivatedInGesture = false
                                sharedMomentumJob.value?.cancel()
                                sharedMomentumJob.value = null
                                threeFingerNetDx = 0f
                                threeFingerNetDy = 0f
                                threeFingerSwipeFired = false
                              }
                            }
                          }

                          if (maxPointers == 1 && pressedChanges.size == 1) {
                            val c = pressedChanges.first()
                            lastSingleFingerPos = c.position
                            if (isTapDragging && !dragHapticFired && maxTravelPx >= tapSlopPx) {
                              dragHapticFired = true
                              if (latestConnected) {
                                performStrongHaptic(view)
                              }
                            }
                            val delta = c.positionChange()
                            if (delta != Offset.Zero) {
                              c.consume()
                              if (maxTravelPx >= tapSlopPx && !isDragging) {
                                longPressJob?.cancel()
                                longPressJob = null
                              }
                              val dtMs = (nowMs - lastSampleMs).coerceIn(1L, 100L)
                              lastSampleMs = nowMs
                              val distDp = delta.getDistance() / densityVal
                              val speedDpPerSec = (distDp / dtMs.toFloat()) * 1000f
                              val gain = TouchpadPointerMath.computeAccelerationGain(speedDpPerSec)
                              val scale = (1.6f / densityVal) * gain
                              bufferedDx += delta.x * scale
                              bufferedDy += delta.y * scale
                              flushMove(force = false)
                            }
                          } else if (maxPointers == 2 && pressedChanges.size == 2) {
                            longPressJob?.cancel()
                            longPressJob = null
                            bufferedDx = 0f
                            bufferedDy = 0f
                            remX = 0f
                            remY = 0f

                            val p0 = pressedChanges[0].position
                            val p1 = pressedChanges[1].position
                            val currentAvg = (p0 + p1) / 2f
                            val currentSpread = (p0 - p1).getDistance()

                            var sumDx = 0f
                            var sumDy = 0f
                            var anyMoved = false
                            for (c in pressedChanges) {
                              val delta = c.positionChange()
                              if (delta != Offset.Zero) {
                                anyMoved = true
                                sumDx += delta.x
                                sumDy += delta.y
                                c.consume()
                              }
                            }

                            if (anyMoved) {
                              val avgDx = sumDx / 2f
                              val avgDy = sumDy / 2f
                              twoFingerNetDx += avgDx
                              twoFingerNetDy += avgDy

                              if (twoFingerDecision == TwoFingerGestureDecision.UNDECIDED) {
                                val avgDist = (currentAvg - twoFingerAnchorAvg).getDistance()
                                val spreadDelta = abs(currentSpread - twoFingerAnchorSpread)
                                val decision =
                                  TouchpadPointerMath.classifyTwoFingerGesture(
                                    avgDistancePx = avgDist,
                                    spreadDeltaPx = spreadDelta,
                                    thresholdPx = twoFingerSlopPx,
                                  )
                                when (decision) {
                                  TwoFingerGestureDecision.PINCH -> {
                                    twoFingerDecision = TwoFingerGestureDecision.PINCH
                                    pinchActivatedInGesture = true
                                    lastTwoFingerSpread = twoFingerAnchorSpread
                                    lastPinchEmitNs = 0L
                                  }
                                  TwoFingerGestureDecision.SCROLL -> {
                                    twoFingerDecision = TwoFingerGestureDecision.SCROLL
                                    isScrolling = true
                                    lockedAxis =
                                      if (abs(twoFingerNetDy) >= abs(twoFingerNetDx)) {
                                        ScrollAxis.VERTICAL
                                      } else {
                                        ScrollAxis.HORIZONTAL
                                      }
                                    lastScrollSampleMs = nowMs
                                  }
                                  TwoFingerGestureDecision.UNDECIDED -> Unit
                                }
                              }

                              if (twoFingerDecision == TwoFingerGestureDecision.PINCH) {
                                val spreadStep = currentSpread - lastTwoFingerSpread
                                lastTwoFingerSpread = currentSpread
                                pinchNotchRemainder += spreadStep / pinchNotchPx
                                flushPinch(force = false)
                              } else if (twoFingerDecision == TwoFingerGestureDecision.SCROLL) {
                                val axis = lockedAxis
                                if (isScrolling && axis != null) {
                                  val dtMs = (nowMs - lastScrollSampleMs).coerceIn(1L, 100L)
                                  lastScrollSampleMs = nowMs
                                  val rawDeltaPx =
                                    if (axis == ScrollAxis.VERTICAL) avgDy else -avgDx
                                  if (rawDeltaPx != 0f) {
                                    val speedDpPerSec =
                                      (abs(rawDeltaPx) / densityVal) / (dtMs / 1000f)
                                    val gain = TouchpadPointerMath.computeScrollGain(speedDpPerSec)
                                    val notchDelta = (rawDeltaPx / scrollNotchPx) * gain
                                    scrollNotchRemainder += notchDelta

                                    val instVel = notchDelta / (dtMs / 1000f)
                                    smoothedVelNotchesPerSec =
                                      smoothedVelNotchesPerSec * 0.65f + instVel * 0.35f
                                    lastScrollVelMs = nowMs

                                    flushScroll(axis = axis, force = false)
                                  }
                                }
                              }
                            }
                          } else if (maxPointers >= 3 && pressedChanges.isNotEmpty()) {
                            longPressJob?.cancel()
                            longPressJob = null
                            bufferedDx = 0f
                            bufferedDy = 0f
                            remX = 0f
                            remY = 0f

                            var sumDx = 0f
                            var sumDy = 0f
                            var anyMoved = false
                            for (c in pressedChanges) {
                              val delta = c.positionChange()
                              if (delta != Offset.Zero) {
                                anyMoved = true
                                sumDx += delta.x
                                sumDy += delta.y
                                c.consume()
                              }
                            }

                            if (maxPointers == 3 && pressedChanges.size == 3 && anyMoved) {
                              threeFingerNetDx += sumDx / 3f
                              threeFingerNetDy += sumDy / 3f
                              if (!threeFingerSwipeFired &&
                                hypot(threeFingerNetDx, threeFingerNetDy) > threeFingerSwipePx
                              ) {
                                threeFingerSwipeFired = true
                                when (
                                  TouchpadPointerMath.classifyThreeFingerSwipe(
                                    netDxPx = threeFingerNetDx,
                                    netDyPx = threeFingerNetDy,
                                    thresholdPx = threeFingerSwipePx,
                                  )
                                ) {
                                  ThreeFingerSwipeAction.BACK -> {
                                    if (latestConnected) {
                                      viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_BACK)
                                    }
                                  }
                                  ThreeFingerSwipeAction.FORWARD -> {
                                    if (latestConnected) {
                                      viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_FORWARD)
                                    }
                                  }
                                  ThreeFingerSwipeAction.HOME -> {
                                    if (latestConnected) {
                                      viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_HOME)
                                    }
                                  }
                                  ThreeFingerSwipeAction.NONE -> Unit
                                }
                              }
                            }
                          }

                          // All fingers lifted
                          if (gestureActive && pressedChanges.isEmpty()) {
                            longPressJob?.cancel()
                            longPressJob = null

                            when {
                              maxPointers >= 3 -> {
                                if (maxPointers == 3 &&
                                  !threeFingerSwipeFired &&
                                  nowMs - firstDownMs <= 250L &&
                                  maxTravelPx < twoFingerSlopPx
                                ) {
                                  if (latestConnected) {
                                    viewModel.onMiddleClick()
                                    performStrongHaptic(view)
                                  }
                                }
                              }
                              maxPointers == 2 -> {
                                val axis = lockedAxis
                                if (twoFingerDecision == TwoFingerGestureDecision.PINCH) {
                                  flushPinch(force = true)
                                  viewModel.onPinchEnd()
                                } else if (isScrolling && axis != null) {
                                  flushScroll(axis = axis, force = true)
                                  if (nowMs - lastScrollVelMs <= 100L) {
                                    launchScrollMomentum(axis, smoothedVelNotchesPerSec)
                                  }
                                } else if (nowMs - firstDownMs <= 250L &&
                                  maxTravelPx < twoFingerSlopPx
                                ) {
                                  if (latestConnected) {
                                    viewModel.onRightClick()
                                    performStrongHaptic(view)
                                  }
                                }
                              }
                              maxPointers == 1 -> {
                                flushMove(force = true)
                                if (isDragging) {
                                  if (latestConnected) {
                                    viewModel.onLeftButtonDown(false)
                                  } else {
                                    viewModel.onReleaseAllButtons()
                                  }
                                } else if (nowMs - firstDownMs <= 200L &&
                                  maxTravelPx < tapSlopPx
                                ) {
                                  if (latestConnected) {
                                    viewModel.onLeftClick()
                                    performLightClickHaptic(view)
                                  }
                                  lastSingleTapUpMs = nowMs
                                  lastSingleTapPos = lastSingleFingerPos
                                }
                              }
                            }
                            resetState()
                          }
                        }
                      }
                    } finally {
                      viewModel.onReleaseAllInputs()
                    }
                  }
                  .guideTarget(GuideTargets.TOUCHPAD_SURFACE)
                  .testTag("bt_touchpad_surface"),
            )

            // Subtle divider separating touchpad and vertical scroll strip
            Box(
              modifier =
                Modifier
                  .width(1.dp)
                  .fillMaxHeight()
                  .background(HairlineSubtle),
            )

            // Dedicated right-edge vertical scroll strip (~28dp wide)
            Box(
              contentAlignment = Alignment.Center,
              modifier =
                Modifier
                  .width(28.dp)
                  .fillMaxHeight()
                  .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                  .pointerInput(state.inputMode, isConnected) {
                    if (latestInputMode != TouchpadInputMode.TOUCHPAD) return@pointerInput

                    try {
                      awaitPointerEventScope {
                        var stripActive = false
                        var notchRemainder = 0f
                        var lastSampleMs = 0L
                        var lastEmitNs = 0L
                        var smoothedVel = 0f
                        var lastVelMs = 0L

                        fun flushStripScroll(force: Boolean) {
                          val nowNs = System.nanoTime()
                          val minIntervalNs = ScrollTuning.MIN_REPORT_INTERVAL_MS * 1_000_000L
                          if (lastEmitNs > 0L && nowNs - lastEmitNs < minIntervalNs) return
                          if (!force && abs(notchRemainder) < 1f) return
                          val notches =
                            notchRemainder
                              .toInt()
                              .coerceIn(
                                -ScrollTuning.MAX_NOTCHES_PER_REPORT,
                                ScrollTuning.MAX_NOTCHES_PER_REPORT,
                              )
                          if (notches != 0) {
                            notchRemainder = (notchRemainder - notches).coerceIn(-0.99f, 0.99f)
                            lastEmitNs = nowNs
                            if (latestConnected) {
                              viewModel.onMouseScroll(wheelDelta = notches, panDelta = 0)
                            }
                          }
                        }

                        while (true) {
                          val event = awaitPointerEvent()
                          val pressedChanges = event.changes.filter { it.pressed }
                          val nowMs = System.currentTimeMillis()

                          if (stripActive && (!latestForeground || event.changes.isEmpty())) {
                            stripActive = false
                            notchRemainder = 0f
                            smoothedVel = 0f
                            viewModel.onReleaseAllInputs()
                            continue
                          }

                          if (!stripActive && pressedChanges.isNotEmpty()) {
                            sharedMomentumJob.value?.cancel()
                            sharedMomentumJob.value = null
                            stripActive = true
                            notchRemainder = 0f
                            lastSampleMs = nowMs
                            lastEmitNs = 0L
                            smoothedVel = 0f
                            lastVelMs = nowMs
                          }

                          if (stripActive && pressedChanges.isNotEmpty()) {
                            val primary = pressedChanges.first()
                            val dy = primary.positionChange().y
                            pressedChanges.forEach { it.consume() }
                            if (dy != 0f) {
                              val dtMs = (nowMs - lastSampleMs).coerceIn(1L, 100L)
                              lastSampleMs = nowMs
                              val speedDpPerSec = (abs(dy) / densityVal) / (dtMs / 1000f)
                              val gain = TouchpadPointerMath.computeScrollGain(speedDpPerSec)
                              val notchDelta = (dy / scrollNotchPx) * gain
                              notchRemainder += notchDelta
                              val instVel = notchDelta / (dtMs / 1000f)
                              smoothedVel = smoothedVel * 0.65f + instVel * 0.35f
                              lastVelMs = nowMs
                              flushStripScroll(force = false)
                            }
                          }

                          if (stripActive && pressedChanges.isEmpty()) {
                            flushStripScroll(force = true)
                            if (nowMs - lastVelMs <= 100L) {
                              launchScrollMomentum(ScrollAxis.VERTICAL, smoothedVel)
                            }
                            stripActive = false
                            notchRemainder = 0f
                            smoothedVel = 0f
                          }
                        }
                      }
                    } finally {
                      viewModel.onReleaseAllInputs()
                    }
                  }
                  .guideTarget(GuideTargets.TOUCHPAD_SCROLL_STRIP)
                  .testTag("bt_touchpad_scroll_strip"),
            ) {
              Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                repeat(9) {
                  Box(
                    modifier =
                      Modifier
                        .width(12.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(MutedTertiary.copy(alpha = 0.45f)),
                  )
                }
              }
            }
          }
        }

        // Top-left status pill
        val dotColor =
          when (state.connectionState) {
            HidConnectionState.CONNECTED -> EmeraldOnline
            HidConnectionState.CONNECTING -> AmberSignal
            HidConnectionState.DISCONNECTED -> MutedTertiary
          }
        val statusLabel =
          when (state.connectionState) {
            HidConnectionState.CONNECTED ->
              "Connected: ${state.connectedDeviceName ?: "TV Box"}"
            HidConnectionState.CONNECTING ->
              "Connecting..."
            HidConnectionState.DISCONNECTED ->
              "Not connected - tap to connect"
          }

        Row(
          modifier =
            Modifier
              .align(Alignment.TopStart)
              .fillMaxWidth()
              .padding(start = NexSpacing.md, top = NexSpacing.md, end = 38.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier =
              Modifier
                .weight(1f, fill = false)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(999.dp))
                .clickable { viewModel.openConnectSheet() }
                .guideTarget(GuideTargets.TOUCHPAD_STATUS_PILL)
                .testTag("bt_touchpad_status_pill"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Box(
                modifier =
                  Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
              )
              Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          IconButton(
            onClick = onOpenTutorial,
            modifier =
              Modifier
                .minimumInteractiveComponentSize()
                .guideTarget(GuideTargets.TOUCHPAD_TUTORIAL_ICON)
                .testTag("bt_touchpad_tutorial_button"),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
              border = BorderStroke(1.dp, HairlineBorder),
              modifier = Modifier.size(34.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                  contentDescription = "Open 3D Tutorial",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }

        // Bottom stack: slim dark glass quick button dock + (in KEYBOARD mode) special keys row directly above soft keyboard
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .fillMaxWidth()
              .padding(horizontal = NexSpacing.xs, vertical = NexSpacing.xs),
        ) {
          Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier =
              Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .testTag("bt_touchpad_dock"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
              horizontalArrangement = Arrangement.spacedBy(2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              DockQuickButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                testTag = "bt_dock_back",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_BACK),
                onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_BACK) },
              )
              DockQuickButton(
                icon = Icons.Rounded.Home,
                contentDescription = "Home/Exit",
                testTag = "bt_dock_home",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_HOME),
                onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_HOME) },
              )
              DockRepeatButton(
                icon = Icons.AutoMirrored.Rounded.VolumeDown,
                contentDescription = "Volume -",
                testTag = "bt_dock_vol_down",
                isForeground = isForeground,
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_VOL_DOWN),
                onStep = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN) },
                onRepeatStep = {
                  viewModel.onConsumerRepeatStep(HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN)
                },
              )
              DockRepeatButton(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "Volume +",
                testTag = "bt_dock_vol_up",
                isForeground = isForeground,
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_VOL_UP),
                onStep = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_VOLUME_UP) },
                onRepeatStep = {
                  viewModel.onConsumerRepeatStep(HidDescriptors.CONSUMER_USAGE_VOLUME_UP)
                },
              )
              DockQuickButton(
                icon = Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = "Mute",
                testTag = "bt_dock_mute",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_MUTE),
                onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_MUTE) },
              )
              DockQuickButton(
                icon = Icons.Rounded.PlayArrow,
                contentDescription = "Play/Pause",
                testTag = "bt_dock_play_pause",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_PLAY_PAUSE),
                onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_PLAY_PAUSE) },
              )
              DockQuickButton(
                icon = Icons.Rounded.MoreHoriz,
                contentDescription = "More",
                testTag = "bt_dock_more",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_MORE),
                onClick = { viewModel.openMoreSheet() },
              )
              DockQuickButton(
                icon =
                  if (state.inputMode == TouchpadInputMode.TOUCHPAD) {
                    Icons.Rounded.Keyboard
                  } else {
                    Icons.Rounded.TouchApp
                  },
                contentDescription =
                  if (state.inputMode == TouchpadInputMode.TOUCHPAD) {
                    "Switch to Keyboard mode"
                  } else {
                    "Switch to Touchpad mode"
                  },
                active = state.inputMode == TouchpadInputMode.KEYBOARD,
                testTag = "bt_touchpad_mode_toggle",
                modifier = Modifier.weight(1f).guideTarget(GuideTargets.TOUCHPAD_DOCK_KEYBOARD),
                onClick = { viewModel.toggleInputMode() },
              )
            }
          }

          if (state.inputMode == TouchpadInputMode.KEYBOARD) {
            KeyboardSpecialKeysRow(
              ctrlArmed = state.ctrlArmed,
              altArmed = state.altArmed,
              isForeground = isForeground,
              onToggleCtrl = { viewModel.toggleCtrlSticky() },
              onToggleAlt = { viewModel.toggleAltSticky() },
              onKeyPress = { keyCode -> viewModel.onKeyPress(keyCode) },
              onKeyRepeatStep = { keyCode -> viewModel.onKeyRepeatStep(keyCode) },
            )
          }
        }
      }
    }
  }

  if (state.showMoreSheet) {
    val moreSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { viewModel.dismissMoreSheet() },
      sheetState = moreSheetState,
      containerColor = MaterialTheme.colorScheme.surface,
    ) {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(horizontal = NexSpacing.lg, vertical = NexSpacing.md)
            .testTag("bt_more_sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NexSpacing.md),
      ) {
        // D-pad block (Up, Down, Left, Right, OK) with hold-to-repeat on arrows
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(NexSpacing.sm),
        ) {
          MoreSheetDpadArrow(
            icon = Icons.Rounded.KeyboardArrowUp,
            contentDescription = "Up",
            testTag = "bt_more_dpad_up",
            isForeground = isForeground,
            onTap = { viewModel.onKeyPress(HidKeyMap.KEY_UP_ARROW) },
            onHoldStart = { viewModel.onDpadKeyDown(HidKeyMap.KEY_UP_ARROW) },
            onHoldEnd = { viewModel.onDpadKeyUp() },
          )
          Row(
            horizontalArrangement = Arrangement.spacedBy(NexSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MoreSheetDpadArrow(
              icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
              contentDescription = "Left",
              testTag = "bt_more_dpad_left",
              isForeground = isForeground,
              onTap = { viewModel.onKeyPress(HidKeyMap.KEY_LEFT_ARROW) },
              onHoldStart = { viewModel.onDpadKeyDown(HidKeyMap.KEY_LEFT_ARROW) },
              onHoldEnd = { viewModel.onDpadKeyUp() },
            )
            MoreSheetActionButton(
              label = "OK",
              contentDescription = "OK",
              testTag = "bt_more_dpad_ok",
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
              shape = CircleShape,
              width = 64.dp,
              height = 56.dp,
              onClick = { viewModel.onKeyPress(HidKeyMap.KEY_ENTER) },
            )
            MoreSheetDpadArrow(
              icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = "Right",
              testTag = "bt_more_dpad_right",
              isForeground = isForeground,
              onTap = { viewModel.onKeyPress(HidKeyMap.KEY_RIGHT_ARROW) },
              onHoldStart = { viewModel.onDpadKeyDown(HidKeyMap.KEY_RIGHT_ARROW) },
              onHoldEnd = { viewModel.onDpadKeyUp() },
            )
          }
          MoreSheetDpadArrow(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Down",
            testTag = "bt_more_dpad_down",
            isForeground = isForeground,
            onTap = { viewModel.onKeyPress(HidKeyMap.KEY_DOWN_ARROW) },
            onHoldStart = { viewModel.onDpadKeyDown(HidKeyMap.KEY_DOWN_ARROW) },
            onHoldEnd = { viewModel.onDpadKeyUp() },
          )
        }

        // Playback transport row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(NexSpacing.sm),
        ) {
          MoreSheetIconTile(
            icon = Icons.Rounded.SkipPrevious,
            label = "Prev",
            contentDescription = "Previous",
            testTag = "bt_more_previous",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_PREVIOUS) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.FastRewind,
            label = "Rew",
            contentDescription = "Rewind",
            testTag = "bt_more_rewind",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_REWIND) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.Stop,
            label = "Stop",
            contentDescription = "Stop",
            testTag = "bt_more_stop",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_STOP) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.FastForward,
            label = "FF",
            contentDescription = "Fast-forward",
            testTag = "bt_more_fast_forward",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_FAST_FORWARD) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.SkipNext,
            label = "Next",
            contentDescription = "Next",
            testTag = "bt_more_next",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_NEXT) },
          )
        }

        // Channel, Search, Menu, Power row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(NexSpacing.sm),
        ) {
          MoreSheetActionButton(
            label = "CH+",
            contentDescription = "Channel +",
            testTag = "bt_more_channel_up",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_CHANNEL_UP) },
          )
          MoreSheetActionButton(
            label = "CH-",
            contentDescription = "Channel -",
            testTag = "bt_more_channel_down",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_CHANNEL_DOWN) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.Search,
            label = "Search",
            contentDescription = "Search",
            testTag = "bt_more_search",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_SEARCH) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.Menu,
            label = "Menu",
            contentDescription = "Menu",
            testTag = "bt_more_menu",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_MENU) },
          )
          MoreSheetIconTile(
            icon = Icons.Rounded.PowerSettingsNew,
            label = "Power",
            contentDescription = "Power",
            contentColor = CoralDanger,
            testTag = "bt_more_power",
            modifier = Modifier.weight(1f),
            onClick = { viewModel.onPowerButton() },
          )
        }

        Spacer(modifier = Modifier.height(NexSpacing.md))
      }
    }
  }

  if (state.showConnectSheet) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { viewModel.dismissConnectSheet() },
      sheetState = sheetState,
      containerColor = MaterialTheme.colorScheme.surface,
    ) {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(horizontal = NexSpacing.lg, vertical = NexSpacing.md),
        verticalArrangement = Arrangement.spacedBy(NexSpacing.md),
      ) {
        Text(
          text = "Bluetooth Touchpad & Keyboard",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        Text(
          text =
            "On the box: Settings > Remote & accessories (or Bluetooth) > Add accessory. Then pick this phone, or choose the box below.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.testTag("bt_sheet_instructions"),
        )

        if (!state.errorMessage.isNullOrBlank()) {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.errorContainer,
            border = BorderStroke(1.dp, CoralDanger.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(NexSpacing.md),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = state.errorMessage!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = { viewModel.clearError() }) {
                Text("Dismiss")
              }
            }
          }
        }

        if (!state.bluetoothEnabled) {
          Button(
            onClick = {
              runCatching {
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("bt_sheet_enable_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Bluetooth,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(NexSpacing.sm))
            Text("Turn On Bluetooth")
          }
        } else {
          if (state.connectionState == HidConnectionState.CONNECTED) {
            Button(
              onClick = { viewModel.disconnect() },
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.errorContainer,
                  contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
              modifier = Modifier.fillMaxWidth().testTag("bt_sheet_disconnect_button"),
            ) {
              Text("Disconnect")
            }
          }

          if (state.bondedDevices.isEmpty()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(1.dp, HairlineBorder),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "No paired Bluetooth devices yet. Tap Pair new device or Make phone visible below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(NexSpacing.md),
              )
            }
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxWidth().height(200.dp),
              verticalArrangement = Arrangement.spacedBy(NexSpacing.sm),
            ) {
              items(state.bondedDevices, key = { it.address }) { device ->
                val devStateLabel =
                  when {
                    state.connectionState == HidConnectionState.CONNECTED &&
                      state.connectedDeviceAddress == device.address -> "Connected"
                    else -> state.deviceConnectStates[device.address]
                  }
                Surface(
                  shape = MaterialTheme.shapes.small,
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  border = BorderStroke(1.dp, HairlineBorder),
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .minimumInteractiveComponentSize()
                      .clickable { viewModel.connectToBondedDevice(device.address) }
                      .testTag("bt_sheet_device_${device.address}"),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = NexSpacing.md, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = device.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = device.address,
                        style = NexMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    if (!devStateLabel.isNullOrBlank()) {
                      Text(
                        text = devStateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color =
                          when (devStateLabel) {
                            "Connected" -> EmeraldOnline
                            "Failed" -> CoralDanger
                            else -> AmberSignal
                          },
                      )
                    }
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NexSpacing.sm),
          ) {
            OutlinedButton(
              onClick = {
                runCatching {
                  context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
              },
              border = BorderStroke(1.dp, HairlineBorder),
              modifier = Modifier.weight(1f).testTag("bt_sheet_pair_new_button"),
            ) {
              Text("Pair new device")
            }

            OutlinedButton(
              onClick = {
                val intent =
                  Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                  }
                runCatching { discoverableLauncher.launch(intent) }
              },
              border = BorderStroke(1.dp, HairlineBorder),
              modifier = Modifier.weight(1f).testTag("bt_sheet_discoverable_button"),
            ) {
              Text("Make phone visible (2 min)")
            }
          }
        }

        Spacer(modifier = Modifier.height(NexSpacing.md))
      }
    }
  }
}

@Composable
private fun DockQuickButton(
  icon: ImageVector,
  contentDescription: String,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  active: Boolean = false,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.88f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "dock_btn_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        when {
          pressed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
          active -> MaterialTheme.colorScheme.primaryContainer
          else -> Color.Transparent
        },
      label = "dock_btn_bg",
    )
  val tintColor by
    animateColorAsState(
      targetValue =
        when {
          pressed || active -> MaterialTheme.colorScheme.primary
          else -> MaterialTheme.colorScheme.onSurface
        },
      label = "dock_btn_tint",
    )

  Surface(
    onClick = onClick,
    interactionSource = interactionSource,
    shape = CircleShape,
    color = bgColor,
    modifier = modifier.height(40.dp).scale(scale).testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tintColor,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}

@Composable
private fun DockRepeatButton(
  icon: ImageVector,
  contentDescription: String,
  testTag: String,
  isForeground: Boolean,
  onStep: () -> Unit,
  onRepeatStep: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val latestOnStep by rememberUpdatedState(onStep)
  val latestOnRepeatStep by rememberUpdatedState(onRepeatStep)
  val latestForeground by rememberUpdatedState(isForeground)
  var longRepeatTriggered by remember { mutableStateOf(false) }
  val repeatScope = rememberCoroutineScope()
  val repeatJobRef = remember { mutableStateOf<Job?>(null) }

  LaunchedEffect(isForeground) {
    if (!isForeground) {
      repeatJobRef.value?.cancel()
      repeatJobRef.value = null
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      repeatJobRef.value?.cancel()
      repeatJobRef.value = null
    }
  }

  LaunchedEffect(interactionSource) {
    interactionSource.interactions.collect { interaction ->
      when (interaction) {
        is PressInteraction.Press -> {
          longRepeatTriggered = false
          repeatJobRef.value?.cancel()
          repeatJobRef.value =
            repeatScope.launch {
              delay(400L)
              if (isActive && latestForeground) {
                longRepeatTriggered = true
                while (isActive && latestForeground) {
                  latestOnRepeatStep()
                  delay(200L)
                }
              }
            }
        }
        is PressInteraction.Release -> {
          repeatJobRef.value?.cancel()
          repeatJobRef.value = null
        }
        is PressInteraction.Cancel -> {
          repeatJobRef.value?.cancel()
          repeatJobRef.value = null
          longRepeatTriggered = false
        }
      }
    }
  }

  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.88f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "dock_rep_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
        else Color.Transparent,
      label = "dock_rep_bg",
    )
  val tintColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurface,
      label = "dock_rep_tint",
    )

  Surface(
    onClick = {
      if (longRepeatTriggered) {
        longRepeatTriggered = false
        return@Surface
      }
      latestOnStep()
    },
    interactionSource = interactionSource,
    shape = CircleShape,
    color = bgColor,
    modifier = modifier.height(40.dp).scale(scale).testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tintColor,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}

@Composable
private fun MoreSheetDpadArrow(
  icon: ImageVector,
  contentDescription: String,
  testTag: String,
  isForeground: Boolean,
  onTap: () -> Unit,
  onHoldStart: () -> Unit,
  onHoldEnd: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val latestTap by rememberUpdatedState(onTap)
  val latestHoldStart by rememberUpdatedState(onHoldStart)
  val latestHoldEnd by rememberUpdatedState(onHoldEnd)
  val latestForeground by rememberUpdatedState(isForeground)
  var longPressTriggered by remember { mutableStateOf(false) }
  val holdScope = rememberCoroutineScope()
  val holdJobRef = remember { mutableStateOf<Job?>(null) }

  LaunchedEffect(isForeground) {
    if (!isForeground) {
      holdJobRef.value?.cancel()
      holdJobRef.value = null
      if (longPressTriggered) {
        longPressTriggered = false
        latestHoldEnd()
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      holdJobRef.value?.cancel()
      holdJobRef.value = null
      if (longPressTriggered) {
        longPressTriggered = false
        latestHoldEnd()
      }
    }
  }

  LaunchedEffect(interactionSource) {
    interactionSource.interactions.collect { interaction ->
      when (interaction) {
        is PressInteraction.Press -> {
          longPressTriggered = false
          holdJobRef.value?.cancel()
          holdJobRef.value =
            holdScope.launch {
              delay(400L)
              if (isActive && latestForeground) {
                longPressTriggered = true
                latestHoldStart()
              }
            }
        }
        is PressInteraction.Release,
        is PressInteraction.Cancel -> {
          holdJobRef.value?.cancel()
          holdJobRef.value = null
          if (longPressTriggered) {
            latestHoldEnd()
          }
          if (interaction is PressInteraction.Cancel) {
            longPressTriggered = false
          }
        }
      }
    }
  }

  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.91f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "dpad_arrow_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
      label = "dpad_arrow_bg",
    )

  Surface(
    onClick = {
      if (longPressTriggered) {
        longPressTriggered = false
        return@Surface
      }
      latestTap()
    },
    interactionSource = interactionSource,
    shape = CircleShape,
    color = bgColor,
    border = BorderStroke(1.dp, HairlineBorder),
    modifier = Modifier.size(56.dp).scale(scale).testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint =
          if (pressed) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(26.dp),
      )
    }
  }
}

@Composable
private fun MoreSheetIconTile(
  icon: ImageVector,
  label: String,
  contentDescription: String,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.92f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "more_tile_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
      label = "more_tile_bg",
    )

  Surface(
    onClick = onClick,
    interactionSource = interactionSource,
    shape = RoundedCornerShape(14.dp),
    color = bgColor,
    border = BorderStroke(1.dp, HairlineBorder),
    modifier = modifier.height(56.dp).scale(scale).testTag(testTag),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(4.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = if (pressed) MaterialTheme.colorScheme.primary else contentColor,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (pressed) MaterialTheme.colorScheme.primary else contentColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun MoreSheetActionButton(
  label: String,
  contentDescription: String,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
  contentColor: Color = MaterialTheme.colorScheme.onSurface,
  borderColor: Color = HairlineBorder,
  shape: Shape = RoundedCornerShape(14.dp),
  width: Dp? = null,
  height: Dp = 56.dp,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.92f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "more_btn_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
        else containerColor,
      label = "more_btn_bg",
    )

  Surface(
    onClick = onClick,
    interactionSource = interactionSource,
    shape = shape,
    color = bgColor,
    border = BorderStroke(1.dp, borderColor),
    modifier =
      modifier
        .let { m -> if (width != null) m.width(width) else m }
        .height(height)
        .scale(scale)
        .testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun KeyboardSpecialKeysRow(
  ctrlArmed: Boolean,
  altArmed: Boolean,
  isForeground: Boolean,
  onToggleCtrl: () -> Unit,
  onToggleAlt: () -> Unit,
  onKeyPress: (Byte) -> Unit,
  onKeyRepeatStep: (Byte) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
    border = BorderStroke(1.dp, HairlineBorder),
    modifier =
      Modifier
        .fillMaxWidth()
        .focusProperties { canFocus = false }
        .testTag("bt_keyboard_special_keys_row"),
  ) {
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 6.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      SpecialKeyTapChip(
        label = "Esc",
        contentDescription = "Escape",
        testTag = "bt_key_esc",
        onClick = { onKeyPress(HidKeyMap.KEY_ESC) },
      )
      SpecialKeyTapChip(
        label = "Tab",
        contentDescription = "Tab",
        testTag = "bt_key_tab",
        onClick = { onKeyPress(HidKeyMap.KEY_TAB) },
      )
      SpecialKeyToggleChip(
        label = "Ctrl",
        contentDescription = "Control modifier",
        testTag = "bt_key_ctrl",
        armed = ctrlArmed,
        onClick = onToggleCtrl,
      )
      SpecialKeyToggleChip(
        label = "Alt",
        contentDescription = "Alt modifier",
        testTag = "bt_key_alt",
        armed = altArmed,
        onClick = onToggleAlt,
      )
      SpecialKeyRepeatIconChip(
        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
        contentDescription = "Left arrow",
        testTag = "bt_key_left",
        isForeground = isForeground,
        onStep = { onKeyPress(HidKeyMap.KEY_LEFT_ARROW) },
        onRepeatStep = { onKeyRepeatStep(HidKeyMap.KEY_LEFT_ARROW) },
      )
      SpecialKeyRepeatIconChip(
        icon = Icons.Rounded.KeyboardArrowUp,
        contentDescription = "Up arrow",
        testTag = "bt_key_up",
        isForeground = isForeground,
        onStep = { onKeyPress(HidKeyMap.KEY_UP_ARROW) },
        onRepeatStep = { onKeyRepeatStep(HidKeyMap.KEY_UP_ARROW) },
      )
      SpecialKeyRepeatIconChip(
        icon = Icons.Rounded.KeyboardArrowDown,
        contentDescription = "Down arrow",
        testTag = "bt_key_down",
        isForeground = isForeground,
        onStep = { onKeyPress(HidKeyMap.KEY_DOWN_ARROW) },
        onRepeatStep = { onKeyRepeatStep(HidKeyMap.KEY_DOWN_ARROW) },
      )
      SpecialKeyRepeatIconChip(
        icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = "Right arrow",
        testTag = "bt_key_right",
        isForeground = isForeground,
        onStep = { onKeyPress(HidKeyMap.KEY_RIGHT_ARROW) },
        onRepeatStep = { onKeyRepeatStep(HidKeyMap.KEY_RIGHT_ARROW) },
      )
      SpecialKeyTapChip(
        label = "Del",
        contentDescription = "Delete",
        testTag = "bt_key_del",
        onClick = { onKeyPress(HidKeyMap.KEY_DELETE) },
      )
      SpecialKeyTapChip(
        label = "Home",
        contentDescription = "Home key",
        testTag = "bt_key_home",
        onClick = { onKeyPress(HidKeyMap.KEY_HOME) },
      )
      SpecialKeyTapChip(
        label = "End",
        contentDescription = "End key",
        testTag = "bt_key_end",
        onClick = { onKeyPress(HidKeyMap.KEY_END) },
      )
      SpecialKeyTapChip(
        label = "PgUp",
        contentDescription = "Page Up",
        testTag = "bt_key_pgup",
        onClick = { onKeyPress(HidKeyMap.KEY_PAGE_UP) },
      )
      SpecialKeyTapChip(
        label = "PgDn",
        contentDescription = "Page Down",
        testTag = "bt_key_pgdn",
        onClick = { onKeyPress(HidKeyMap.KEY_PAGE_DOWN) },
      )
    }
  }
}

@Composable
private fun SpecialKeyTapChip(
  label: String,
  contentDescription: String,
  testTag: String,
  onClick: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.90f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "spec_key_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface,
      label = "spec_key_bg",
    )

  Surface(
    onClick = onClick,
    interactionSource = interactionSource,
    shape = RoundedCornerShape(10.dp),
    color = bgColor,
    border = BorderStroke(1.dp, HairlineBorder),
    modifier =
      Modifier
        .height(34.dp)
        .widthIn(min = 44.dp)
        .scale(scale)
        .focusProperties { canFocus = false }
        .testTag(testTag),
  ) {
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier.padding(horizontal = 10.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color =
          if (pressed) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun SpecialKeyToggleChip(
  label: String,
  contentDescription: String,
  testTag: String,
  armed: Boolean,
  onClick: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.90f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "spec_toggle_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        when {
          armed -> MaterialTheme.colorScheme.primaryContainer
          pressed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
          else -> MaterialTheme.colorScheme.surface
        },
      label = "spec_toggle_bg",
    )
  val borderColor =
    if (armed) MaterialTheme.colorScheme.primary else HairlineBorder

  Surface(
    onClick = onClick,
    interactionSource = interactionSource,
    shape = RoundedCornerShape(10.dp),
    color = bgColor,
    border = BorderStroke(1.dp, borderColor),
    modifier =
      Modifier
        .height(34.dp)
        .widthIn(min = 44.dp)
        .scale(scale)
        .focusProperties { canFocus = false }
        .testTag(testTag),
  ) {
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier.padding(horizontal = 10.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color =
          if (armed || pressed) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun SpecialKeyRepeatIconChip(
  icon: ImageVector,
  contentDescription: String,
  testTag: String,
  isForeground: Boolean,
  onStep: () -> Unit,
  onRepeatStep: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val latestOnStep by rememberUpdatedState(onStep)
  val latestOnRepeatStep by rememberUpdatedState(onRepeatStep)
  val latestForeground by rememberUpdatedState(isForeground)
  var longRepeatTriggered by remember { mutableStateOf(false) }
  val repeatScope = rememberCoroutineScope()
  val repeatJobRef = remember { mutableStateOf<Job?>(null) }

  LaunchedEffect(isForeground) {
    if (!isForeground) {
      repeatJobRef.value?.cancel()
      repeatJobRef.value = null
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      repeatJobRef.value?.cancel()
      repeatJobRef.value = null
    }
  }

  LaunchedEffect(interactionSource) {
    interactionSource.interactions.collect { interaction ->
      when (interaction) {
        is PressInteraction.Press -> {
          longRepeatTriggered = false
          repeatJobRef.value?.cancel()
          repeatJobRef.value =
            repeatScope.launch {
              delay(400L)
              if (isActive && latestForeground) {
                longRepeatTriggered = true
                while (isActive && latestForeground) {
                  latestOnRepeatStep()
                  delay(200L)
                }
              }
            }
        }
        is PressInteraction.Release -> {
          repeatJobRef.value?.cancel()
          repeatJobRef.value = null
        }
        is PressInteraction.Cancel -> {
          repeatJobRef.value?.cancel()
          repeatJobRef.value = null
          longRepeatTriggered = false
        }
      }
    }
  }

  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.90f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "spec_arrow_scale",
    )
  val bgColor by
    animateColorAsState(
      targetValue =
        if (pressed) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface,
      label = "spec_arrow_bg",
    )

  Surface(
    onClick = {
      if (longRepeatTriggered) {
        longRepeatTriggered = false
        return@Surface
      }
      latestOnStep()
    },
    interactionSource = interactionSource,
    shape = RoundedCornerShape(10.dp),
    color = bgColor,
    border = BorderStroke(1.dp, HairlineBorder),
    modifier =
      Modifier
        .height(34.dp)
        .width(42.dp)
        .scale(scale)
        .focusProperties { canFocus = false }
        .testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint =
          if (pressed) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

private fun performLightClickHaptic(view: View) {
  val constant =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      HapticFeedbackConstants.CONFIRM
    } else {
      HapticFeedbackConstants.KEYBOARD_TAP
    }
  view.performHapticFeedback(constant)
}

private fun performStrongHaptic(view: View) {
  view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
