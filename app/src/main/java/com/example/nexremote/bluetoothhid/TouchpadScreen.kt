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
import android.view.KeyEvent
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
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

private enum class ScrollAxis {
  VERTICAL,
  HORIZONTAL,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TouchpadScreen(
  onBackClick: () -> Unit,
  modifier: Modifier = Modifier,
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

  // Refresh permissions & Bluetooth state when returning from system settings dialogs
  DisposableEffect(lifecycleOwner) {
    val observer =
      LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
          viewModel.onResume()
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  // Ensure any held mouse button is released if switching to KEYBOARD mode
  LaunchedEffect(state.inputMode) {
    if (state.inputMode != TouchpadInputMode.TOUCHPAD) {
      viewModel.onReleaseAllButtons()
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
        val scrollNotchPx = with(density) { 10.dp.toPx() }
        val densityVal = density.density.coerceAtLeast(1f)

        val sharedMomentumJob = remember { mutableStateOf<Job?>(null) }
        DisposableEffect(Unit) {
          onDispose {
            sharedMomentumJob.value?.cancel()
            sharedMomentumJob.value = null
          }
        }

        fun launchScrollMomentum(axis: ScrollAxis, initialVelNotchesPerSec: Float) {
          sharedMomentumJob.value?.cancel()
          if (abs(initialVelNotchesPerSec) < 5f) return
          sharedMomentumJob.value =
            scope.launch {
              var vel = initialVelNotchesPerSec
              var accum = 0f
              while (isActive && abs(vel) >= 1.0f && latestConnected) {
                delay(16L)
                accum += vel * 0.016f
                val notches = accum.toInt()
                if (notches != 0) {
                  accum -= notches
                  if (axis == ScrollAxis.VERTICAL) {
                    viewModel.onMouseScroll(wheelDelta = notches, panDelta = 0)
                  } else {
                    viewModel.onMouseScroll(wheelDelta = 0, panDelta = notches)
                  }
                }
                vel *= 0.92f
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

                    awaitPointerEventScope {
                      val startPositions = mutableMapOf<PointerId, Offset>()
                      var maxPointers = 0
                      var firstDownMs = 0L
                      var maxTravelPx = 0f
                      var isDragging = false
                      var isScrolling = false
                      var lockedAxis: ScrollAxis? = null
                      var twoFingerNetDx = 0f
                      var twoFingerNetDy = 0f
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
                        isScrolling = false
                        lockedAxis = null
                        twoFingerNetDx = 0f
                        twoFingerNetDy = 0f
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
                        if (!force && nowNs - lastEmitNs < 10_000_000L) return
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
                        if (!force && nowNs - lastScrollEmitNs < 16_000_000L) return
                        val notches = scrollNotchRemainder.toInt()
                        if (notches != 0) {
                          scrollNotchRemainder -= notches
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

                      while (true) {
                        val event = awaitPointerEvent()
                        val changes = event.changes
                        val pressedChanges = changes.filter { it.pressed }
                        val nowMs = System.currentTimeMillis()

                        if (!gestureActive && pressedChanges.isNotEmpty()) {
                          sharedMomentumJob.value?.cancel()
                          sharedMomentumJob.value = null
                          gestureActive = true
                          firstDownMs = nowMs
                          lastSampleMs = nowMs
                          lastScrollSampleMs = nowMs
                          lastEmitNs = System.nanoTime()
                          lastScrollEmitNs = 0L
                          maxPointers = pressedChanges.size
                          pressedChanges.forEach { c ->
                            startPositions[c.id] = c.position
                          }
                          if (pressedChanges.size == 1) {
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
                                  }
                                }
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
                            maxPointers = pressedChanges.size
                            longPressJob?.cancel()
                            longPressJob = null
                            // Second finger down immediately cancels cursor movement & drag
                            bufferedDx = 0f
                            bufferedDy = 0f
                            remX = 0f
                            remY = 0f
                            lastScrollSampleMs = nowMs
                            if (isDragging) {
                              isDragging = false
                              if (latestConnected) {
                                viewModel.onLeftButtonDown(false)
                              }
                            }
                          }
                        }

                        if (maxPointers == 1 && pressedChanges.size == 1) {
                          val c = pressedChanges.first()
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
                        } else if (pressedChanges.size >= 2) {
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

                          if (anyMoved) {
                            val count = pressedChanges.size.toFloat()
                            val avgDx = sumDx / count
                            val avgDy = sumDy / count
                            twoFingerNetDx += avgDx
                            twoFingerNetDy += avgDy

                            val twoFingerDist = hypot(twoFingerNetDx, twoFingerNetDy)
                            if (!isScrolling &&
                              (twoFingerDist >= twoFingerSlopPx || maxTravelPx >= twoFingerSlopPx)
                            ) {
                              isScrolling = true
                              lockedAxis =
                                if (abs(twoFingerNetDy) >= abs(twoFingerNetDx)) {
                                  ScrollAxis.VERTICAL
                                } else {
                                  ScrollAxis.HORIZONTAL
                                }
                              lastScrollSampleMs = nowMs
                            }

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

                        // All fingers lifted
                        if (gestureActive && pressedChanges.isEmpty()) {
                          longPressJob?.cancel()
                          longPressJob = null

                          val axis = lockedAxis
                          if (maxPointers == 1) {
                            flushMove(force = true)
                          } else if (isScrolling && axis != null) {
                            flushScroll(axis = axis, force = true)
                            if (nowMs - lastScrollVelMs <= 100L) {
                              launchScrollMomentum(axis, smoothedVelNotchesPerSec)
                            }
                          }

                          if (isDragging) {
                            if (latestConnected) {
                              viewModel.onLeftButtonDown(false)
                            } else {
                              viewModel.onReleaseAllButtons()
                            }
                          } else if (maxPointers == 2 &&
                            !isScrolling &&
                            nowMs - firstDownMs <= 250L &&
                            maxTravelPx < twoFingerSlopPx
                          ) {
                            if (latestConnected) {
                              viewModel.onRightClick()
                            }
                          } else if (maxPointers == 1 &&
                            nowMs - firstDownMs <= 200L &&
                            maxTravelPx < tapSlopPx
                          ) {
                            if (latestConnected) {
                              viewModel.onLeftClick()
                            }
                          }
                          resetState()
                        }
                      }
                    }
                  }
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

                    awaitPointerEventScope {
                      var stripActive = false
                      var notchRemainder = 0f
                      var lastSampleMs = 0L
                      var lastEmitNs = 0L
                      var smoothedVel = 0f
                      var lastVelMs = 0L

                      fun flushStripScroll(force: Boolean) {
                        val nowNs = System.nanoTime()
                        if (!force && nowNs - lastEmitNs < 16_000_000L) return
                        val notches = notchRemainder.toInt()
                        if (notches != 0) {
                          notchRemainder -= notches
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
                  }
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

        Surface(
          shape = RoundedCornerShape(999.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
          border = BorderStroke(1.dp, HairlineBorder),
          modifier =
            Modifier
              .align(Alignment.TopStart)
              .padding(NexSpacing.md)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(999.dp))
              .clickable { viewModel.openConnectSheet() }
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

        // Slim dark glass floating quick button dock at bottom
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
          border = BorderStroke(1.dp, HairlineBorder),
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .padding(horizontal = NexSpacing.xs, vertical = NexSpacing.sm)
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
              modifier = Modifier.weight(1f),
              onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_BACK) },
            )
            DockQuickButton(
              icon = Icons.Rounded.Home,
              contentDescription = "Home/Exit",
              testTag = "bt_dock_home",
              modifier = Modifier.weight(1f),
              onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_HOME) },
            )
            DockRepeatButton(
              icon = Icons.AutoMirrored.Rounded.VolumeDown,
              contentDescription = "Volume -",
              testTag = "bt_dock_vol_down",
              modifier = Modifier.weight(1f),
              onStep = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN) },
            )
            DockRepeatButton(
              icon = Icons.AutoMirrored.Rounded.VolumeUp,
              contentDescription = "Volume +",
              testTag = "bt_dock_vol_up",
              modifier = Modifier.weight(1f),
              onStep = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_VOLUME_UP) },
            )
            DockQuickButton(
              icon = Icons.AutoMirrored.Rounded.VolumeOff,
              contentDescription = "Mute",
              testTag = "bt_dock_mute",
              modifier = Modifier.weight(1f),
              onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_MUTE) },
            )
            DockQuickButton(
              icon = Icons.Rounded.PlayArrow,
              contentDescription = "Play/Pause",
              testTag = "bt_dock_play_pause",
              modifier = Modifier.weight(1f),
              onClick = { viewModel.onConsumerKey(HidDescriptors.CONSUMER_USAGE_PLAY_PAUSE) },
            )
            DockQuickButton(
              icon = Icons.Rounded.MoreHoriz,
              contentDescription = "More",
              testTag = "bt_dock_more",
              modifier = Modifier.weight(1f),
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
              modifier = Modifier.weight(1f),
              onClick = { viewModel.toggleInputMode() },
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
              onTap = { viewModel.onKeyPress(HidKeyMap.KEY_RIGHT_ARROW) },
              onHoldStart = { viewModel.onDpadKeyDown(HidKeyMap.KEY_RIGHT_ARROW) },
              onHoldEnd = { viewModel.onDpadKeyUp() },
            )
          }
          MoreSheetDpadArrow(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Down",
            testTag = "bt_more_dpad_down",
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
  onStep: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val latestOnStep by rememberUpdatedState(onStep)
  var longRepeatTriggered by remember { mutableStateOf(false) }

  LaunchedEffect(interactionSource) {
    var holding = false
    interactionSource.interactions.collect { interaction ->
      when (interaction) {
        is PressInteraction.Press -> {
          longRepeatTriggered = false
          holding = true
          delay(400L)
          if (holding) {
            longRepeatTriggered = true
            while (holding) {
              latestOnStep()
              delay(125L)
            }
          }
        }
        is PressInteraction.Release,
        is PressInteraction.Cancel -> {
          holding = false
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
  onTap: () -> Unit,
  onHoldStart: () -> Unit,
  onHoldEnd: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val latestTap by rememberUpdatedState(onTap)
  val latestHoldStart by rememberUpdatedState(onHoldStart)
  val latestHoldEnd by rememberUpdatedState(onHoldEnd)
  var longPressTriggered by remember { mutableStateOf(false) }

  LaunchedEffect(interactionSource) {
    var holding = false
    interactionSource.interactions.collect { interaction ->
      when (interaction) {
        is PressInteraction.Press -> {
          longPressTriggered = false
          holding = true
          delay(250L)
          if (holding) {
            longPressTriggered = true
            latestHoldStart()
          }
        }
        is PressInteraction.Release,
        is PressInteraction.Cancel -> {
          holding = false
          if (longPressTriggered) {
            latestHoldEnd()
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

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
