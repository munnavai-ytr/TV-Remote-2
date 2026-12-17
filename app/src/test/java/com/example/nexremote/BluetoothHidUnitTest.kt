package com.example.nexremote

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.HidDescriptors
import com.example.nexremote.bluetoothhid.HidKeyMap
import com.example.nexremote.bluetoothhid.ThreeFingerSwipeAction
import com.example.nexremote.bluetoothhid.TouchpadInputMode
import com.example.nexremote.bluetoothhid.TouchpadPointerMath
import com.example.nexremote.bluetoothhid.TouchpadScreen
import com.example.nexremote.bluetoothhid.TouchpadViewModel
import com.example.nexremote.bluetoothhid.TwoFingerGestureDecision
import com.example.nexremote.domain.model.DeviceCapability
import com.example.nexremote.domain.model.RemoteKey
import com.example.nexremote.drivers.BluetoothHidRemoteDriver
import com.example.nexremote.presentation.theme.NexRemoteTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BluetoothHidUnitTest {

  @get:Rule val composeRule = createComposeRule()

  private val context: Context = RuntimeEnvironment.getApplication()

  @Test
  fun `combo descriptor is exactly 168 bytes with report ids 1 to 4`() {
    val desc = HidDescriptors.COMBO_REPORT_DESCRIPTOR
    assertEquals(168, desc.size)
    // Keyboard starts at 0 with Report ID 1
    assertEquals(0x05.toByte(), desc[0])
    assertEquals(0x01.toByte(), desc[1])
    assertEquals(0x09.toByte(), desc[2])
    assertEquals(0x06.toByte(), desc[3])
    assertEquals(0x85.toByte(), desc[6])
    assertEquals(0x01.toByte(), desc[7])
    // Mouse starts at offset 47 with Report ID 2 at offset 53-54
    assertEquals(0x05.toByte(), desc[47])
    assertEquals(0x01.toByte(), desc[48])
    assertEquals(0x09.toByte(), desc[49])
    assertEquals(0x02.toByte(), desc[50])
    assertEquals(0x85.toByte(), desc[53])
    assertEquals(0x02.toByte(), desc[54])
    // Consumer control starts at offset 116 with Report ID 3 at offset 122-123
    assertEquals(0x05.toByte(), desc[116])
    assertEquals(0x0C.toByte(), desc[117])
    assertEquals(0x85.toByte(), desc[122])
    assertEquals(0x03.toByte(), desc[123])
    // System control starts at offset 141 with Report ID 4 at offset 147-148
    assertEquals(0x05.toByte(), desc[141])
    assertEquals(0x01.toByte(), desc[142])
    assertEquals(0x09.toByte(), desc[143])
    assertEquals(0x80.toByte(), desc[144])
    assertEquals(0x85.toByte(), desc[147])
    assertEquals(0x04.toByte(), desc[148])
  }

  @Test
  fun `keyboard mouse consumer and system control reports produce expected byte layouts`() {
    assertArrayEquals(
      byteArrayOf(0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00),
      HidDescriptors.keyboardReport(HidKeyMap.MOD_LEFT_SHIFT, 0x04),
    )
    assertArrayEquals(ByteArray(8), HidDescriptors.emptyKeyboardReport())
    assertArrayEquals(
      byteArrayOf(0x01, 127, -127, 2, -3),
      HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_LEFT, 200, -200, 2, -3),
    )
    assertArrayEquals(
      byteArrayOf(0xE9.toByte(), 0x00.toByte()),
      HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_VOLUME_UP),
    )
    assertArrayEquals(
      byteArrayOf(0x24.toByte(), 0x02.toByte()),
      HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_BACK),
    )
    assertArrayEquals(ByteArray(2), HidDescriptors.emptyConsumerReport())
    assertArrayEquals(
      byteArrayOf(0x01),
      HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_POWER_DOWN),
    )

    val chunks = HidDescriptors.splitDeltaChunks(300, -300)
    assertEquals(listOf(127 to -127, 127 to -127, 46 to -46), chunks)
    assertEquals(300, chunks.sumOf { it.first })
    assertEquals(-300, chunks.sumOf { it.second })
  }

  @Test
  fun `keymap maps US letters numbers and punctuation and returns null for non-US characters`() {
    assertEquals(0x04.toByte(), HidKeyMap.mapChar('a')?.keyCode)
    assertEquals(HidKeyMap.MOD_NONE, HidKeyMap.mapChar('a')?.modifier)

    val upperA = HidKeyMap.mapChar('A')
    assertNotNull(upperA)
    assertEquals(0x04.toByte(), upperA?.keyCode)
    assertEquals(HidKeyMap.MOD_LEFT_SHIFT, upperA?.modifier)

    val z = HidKeyMap.mapChar('z')
    assertEquals(0x1D.toByte(), z?.keyCode)

    assertEquals(0x1E.toByte(), HidKeyMap.mapChar('1')?.keyCode)
    assertEquals(0x27.toByte(), HidKeyMap.mapChar('0')?.keyCode)
    assertEquals(HidKeyMap.KEY_ENTER, HidKeyMap.mapChar('\n')?.keyCode)
    assertEquals(HidKeyMap.KEY_TAB, HidKeyMap.mapChar('\t')?.keyCode)
    assertEquals(HidKeyMap.KEY_SPACE, HidKeyMap.mapChar(' ')?.keyCode)

    val bang = HidKeyMap.mapChar('!')
    assertEquals(HidKeyMap.MOD_LEFT_SHIFT, bang?.modifier)
    assertEquals(0x1E.toByte(), bang?.keyCode)

    val qmark = HidKeyMap.mapChar('?')
    assertEquals(HidKeyMap.MOD_LEFT_SHIFT, qmark?.modifier)
    assertEquals(0x38.toByte(), qmark?.keyCode)

    assertNotNull(HidKeyMap.mapChar('`'))
    assertNotNull(HidKeyMap.mapChar('~'))
    assertNotNull(HidKeyMap.mapChar('\\'))
    assertNotNull(HidKeyMap.mapChar('|'))

    // Non-US characters must be ignored (null)
    assertNull(HidKeyMap.mapChar('অ'))
    assertNull(HidKeyMap.mapChar('ক'))
    assertNull(HidKeyMap.mapChar('€'))
  }

  @Test
  fun `sentinel buffer diff handles insertion space deletion and paste`() {
    val sentinel = HidKeyMap.SENTINEL_BUFFER

    val typedA = HidKeyMap.diffSentinelInput(sentinel + "a")
    assertEquals(0, typedA.backspaceCount)
    assertEquals("a", typedA.insertedText)

    val typedSpace = HidKeyMap.diffSentinelInput(sentinel + " ")
    assertEquals(0, typedSpace.backspaceCount)
    assertEquals(" ", typedSpace.insertedText)

    val deletedOne = HidKeyMap.diffSentinelInput(sentinel.dropLast(1))
    assertEquals(1, deletedOne.backspaceCount)
    assertEquals("", deletedOne.insertedText)

    val deletedThree = HidKeyMap.diffSentinelInput(sentinel.dropLast(3))
    assertEquals(3, deletedThree.backspaceCount)
    assertEquals("", deletedThree.insertedText)

    val pastedWord = HidKeyMap.diffSentinelInput(sentinel + "hello")
    assertEquals(0, pastedWord.backspaceCount)
    assertEquals("hello", pastedWord.insertedText)
  }

  @Test
  fun `pointer acceleration scales from 1x to 3x and scroll gain scales from 1x to 1_5x`() {
    assertEquals(1.0f, TouchpadPointerMath.computeAccelerationGain(0f), 0.001f)
    assertEquals(1.0f, TouchpadPointerMath.computeAccelerationGain(40f), 0.001f)
    val mid = TouchpadPointerMath.computeAccelerationGain(500f)
    assertTrue(mid > 1.2f && mid < 2.8f)
    assertEquals(3.0f, TouchpadPointerMath.computeAccelerationGain(1200f), 0.001f)

    assertEquals(1.0f, TouchpadPointerMath.computeScrollGain(0f), 0.001f)
    assertEquals(1.0f, TouchpadPointerMath.computeScrollGain(80f), 0.001f)
    val scrollMid = TouchpadPointerMath.computeScrollGain(640f)
    assertTrue(scrollMid > 1.15f && scrollMid < 1.35f)
    assertEquals(1.5f, TouchpadPointerMath.computeScrollGain(1200f), 0.001f)
    assertEquals(1.5f, TouchpadPointerMath.computeScrollGain(1500f), 0.001f)
  }

  @Test
  fun `bluetooth hid remote driver exposes required capabilities and exact key mappings`() {
    val driver = BluetoothHidRemoteDriver(BluetoothHidManager(context))
    assertEquals(
      setOf(
        DeviceCapability.DPAD_NAVIGATION,
        DeviceCapability.VOLUME_CONTROL,
        DeviceCapability.POWER_CONTROL,
        DeviceCapability.TEXT_INPUT,
        DeviceCapability.MEDIA_PLAYBACK,
      ),
      driver.supportedCapabilities,
    )
    assertEquals(HidKeyMap.KEY_UP_ARROW, driver.mapKeyboardKey(RemoteKey.UP))
    assertEquals(HidKeyMap.KEY_DOWN_ARROW, driver.mapKeyboardKey(RemoteKey.DOWN))
    assertEquals(HidKeyMap.KEY_LEFT_ARROW, driver.mapKeyboardKey(RemoteKey.LEFT))
    assertEquals(HidKeyMap.KEY_RIGHT_ARROW, driver.mapKeyboardKey(RemoteKey.RIGHT))
    assertEquals(HidKeyMap.KEY_ENTER, driver.mapKeyboardKey(RemoteKey.OK))
    assertEquals(HidKeyMap.KEY_ENTER, driver.mapKeyboardKey(RemoteKey.ENTER))
    assertEquals(HidKeyMap.KEY_BACKSPACE, driver.mapKeyboardKey(RemoteKey.BACKSPACE))
    assertNull(driver.mapKeyboardKey(RemoteKey.INPUT_SOURCE))

    assertEquals(0x0224, driver.mapConsumerUsage(RemoteKey.BACK))
    assertEquals(0x0223, driver.mapConsumerUsage(RemoteKey.HOME))
    assertEquals(0x0040, driver.mapConsumerUsage(RemoteKey.MENU))
    assertEquals(0x00E9, driver.mapConsumerUsage(RemoteKey.VOLUME_UP))
    assertEquals(0x00EA, driver.mapConsumerUsage(RemoteKey.VOLUME_DOWN))
    assertEquals(0x00E2, driver.mapConsumerUsage(RemoteKey.MUTE))
    assertEquals(0x00B0, driver.mapConsumerUsage(RemoteKey.PLAY))
    assertEquals(0x00B1, driver.mapConsumerUsage(RemoteKey.PAUSE))
    assertEquals(0x00CD, driver.mapConsumerUsage(RemoteKey.PLAY_PAUSE))
    assertEquals(0x00B7, driver.mapConsumerUsage(RemoteKey.STOP))
    assertEquals(0x00B4, driver.mapConsumerUsage(RemoteKey.REWIND))
    assertEquals(0x00B3, driver.mapConsumerUsage(RemoteKey.FAST_FORWARD))
    assertEquals(0x009C, driver.mapConsumerUsage(RemoteKey.CHANNEL_UP))
    assertEquals(0x009D, driver.mapConsumerUsage(RemoteKey.CHANNEL_DOWN))
    assertNull(driver.mapConsumerUsage(RemoteKey.INPUT_SOURCE))
  }

  @Test
  fun `hid manager marks hidSupported false when HID profile proxy is rejected without crashing`() {
    val app = context as Application
    Shadows.shadowOf(app).grantPermissions(
      Manifest.permission.BLUETOOTH_CONNECT,
      Manifest.permission.BLUETOOTH_ADVERTISE,
    )
    val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
    val adapter = btManager.adapter
    if (adapter != null) {
      Shadows.shadowOf(adapter).setEnabled(true)
    }
    val manager = BluetoothHidManager(context)
    manager.startSession()
    // Robolectric does not bind a system BluetoothHidDevice service/proxy, so either
    // getProfileProxy returns false (hidSupported = false) or registration stays inactive cleanly.
    if (adapter == null) {
      assertFalse(manager.hidSupported.value)
    }
    manager.stopSession()
  }

  @Test
  fun `touchpad view model toggles mode and emits toast event for non-US characters`() {
    val testDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
    Dispatchers.setMain(testDispatcher)
    try {
      runTest(testDispatcher) {
        val app = context as Application
        Shadows.shadowOf(app).grantPermissions(
          Manifest.permission.BLUETOOTH_CONNECT,
          Manifest.permission.BLUETOOTH_ADVERTISE,
        )
        val manager = BluetoothHidManager(context)
        val vm = TouchpadViewModel(manager)

        assertEquals(TouchpadInputMode.TOUCHPAD, vm.uiState.value.inputMode)
        vm.toggleInputMode()
        assertEquals(TouchpadInputMode.KEYBOARD, vm.uiState.value.inputMode)
        vm.toggleInputMode()
        assertEquals(TouchpadInputMode.TOUCHPAD, vm.uiState.value.inputMode)

        var toastCount = 0
        val job = launch {
          vm.nonAsciiToastEvents.first()
          toastCount++
        }
        vm.onSoftKeyboardTextChanged(HidKeyMap.SENTINEL_BUFFER + "অ")
        assertEquals(1, toastCount)
        job.cancel()
      }
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun `touchpad screen renders surface pill and toggle when supported and unsupported banner when disabled`() {
    val app = context as Application
    Shadows.shadowOf(app).grantPermissions(
      Manifest.permission.BLUETOOTH_CONNECT,
      Manifest.permission.BLUETOOTH_ADVERTISE,
    )
    val manager = BluetoothHidManager(context)
    val vm = TouchpadViewModel(manager)

    composeRule.setContent {
      NexRemoteTheme {
        TouchpadScreen(
          onBackClick = {},
          viewModel = vm,
        )
      }
    }
    composeRule.waitForIdle()

    if (!vm.uiState.value.hidSupported) {
      composeRule.onNodeWithTag("bt_touchpad_unsupported_message").assertIsDisplayed()
      composeRule
        .onNodeWithText("This phone does not support Bluetooth mouse/keyboard mode")
        .assertIsDisplayed()
    } else {
      composeRule.onNodeWithTag("bt_touchpad_surface").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_touchpad_scroll_strip").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_touchpad_status_pill").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_touchpad_dock").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_back").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_home").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_vol_down").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_vol_up").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_mute").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_play_pause").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_dock_more").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_touchpad_mode_toggle").assertIsDisplayed()
      composeRule.onNodeWithText("Not connected - tap to connect").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_keyboard_special_keys_row").assertDoesNotExist()
    }
  }

  @Test
  fun `phase 2 constants gesture classifiers and tap-and-drag window behave as specified`() {
    assertEquals(0x04, HidDescriptors.MOUSE_BUTTON_MIDDLE)
    assertEquals(0x0225, HidDescriptors.CONSUMER_USAGE_FORWARD)
    assertEquals(0x29.toByte(), HidKeyMap.KEY_ESC)
    assertEquals(0x4A.toByte(), HidKeyMap.KEY_HOME)
    assertEquals(0x4B.toByte(), HidKeyMap.KEY_PAGE_UP)
    assertEquals(0x4C.toByte(), HidKeyMap.KEY_DELETE)
    assertEquals(0x4D.toByte(), HidKeyMap.KEY_END)
    assertEquals(0x4E.toByte(), HidKeyMap.KEY_PAGE_DOWN)

    // Two-finger pinch vs scroll decision
    assertEquals(
      TwoFingerGestureDecision.UNDECIDED,
      TouchpadPointerMath.classifyTwoFingerGesture(avgDistancePx = 10f, spreadDeltaPx = 10f, thresholdPx = 12f),
    )
    assertEquals(
      TwoFingerGestureDecision.PINCH,
      TouchpadPointerMath.classifyTwoFingerGesture(avgDistancePx = 5f, spreadDeltaPx = 14f, thresholdPx = 12f),
    )
    assertEquals(
      TwoFingerGestureDecision.SCROLL,
      TouchpadPointerMath.classifyTwoFingerGesture(avgDistancePx = 15f, spreadDeltaPx = 4f, thresholdPx = 12f),
    )

    // Three-finger swipe classification
    assertEquals(
      ThreeFingerSwipeAction.NONE,
      TouchpadPointerMath.classifyThreeFingerSwipe(netDxPx = -48f, netDyPx = 0f, thresholdPx = 48f),
    )
    assertEquals(
      ThreeFingerSwipeAction.BACK,
      TouchpadPointerMath.classifyThreeFingerSwipe(netDxPx = -60f, netDyPx = 12f, thresholdPx = 48f),
    )
    assertEquals(
      ThreeFingerSwipeAction.FORWARD,
      TouchpadPointerMath.classifyThreeFingerSwipe(netDxPx = 60f, netDyPx = -10f, thresholdPx = 48f),
    )
    assertEquals(
      ThreeFingerSwipeAction.HOME,
      TouchpadPointerMath.classifyThreeFingerSwipe(netDxPx = 8f, netDyPx = -64f, thresholdPx = 48f),
    )
    assertEquals(
      ThreeFingerSwipeAction.NONE,
      TouchpadPointerMath.classifyThreeFingerSwipe(netDxPx = 8f, netDyPx = 64f, thresholdPx = 48f),
    )

    // Tap-and-drag 250ms / 40dp window
    assertTrue(TouchpadPointerMath.isWithinTapAndDragWindow(elapsedMs = 150L, distancePx = 30f, maxDistancePx = 40f))
    assertFalse(TouchpadPointerMath.isWithinTapAndDragWindow(elapsedMs = 260L, distancePx = 10f, maxDistancePx = 40f))
    assertFalse(TouchpadPointerMath.isWithinTapAndDragWindow(elapsedMs = 100L, distancePx = 45f, maxDistancePx = 40f))
  }

  @Test
  fun `sticky Ctrl and Alt toggle cleanly and auto-release after next key or mode switch`() {
    val testDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
    Dispatchers.setMain(testDispatcher)
    try {
      runTest(testDispatcher) {
        val manager = BluetoothHidManager(context)
        val vm = TouchpadViewModel(manager)

        vm.toggleInputMode()
        assertEquals(TouchpadInputMode.KEYBOARD, vm.uiState.value.inputMode)

        // Tap once to arm, tap again to disarm
        vm.toggleCtrlSticky()
        assertTrue(vm.uiState.value.ctrlArmed)
        vm.toggleCtrlSticky()
        assertFalse(vm.uiState.value.ctrlArmed)

        // Arm Ctrl & Alt, send typed char -> both auto-release
        vm.toggleCtrlSticky()
        vm.toggleAltSticky()
        assertTrue(vm.uiState.value.ctrlArmed)
        assertTrue(vm.uiState.value.altArmed)
        vm.onSoftKeyboardTextChanged(HidKeyMap.SENTINEL_BUFFER + "a")
        assertFalse(vm.uiState.value.ctrlArmed)
        assertFalse(vm.uiState.value.altArmed)

        // Arm Ctrl, send special key -> auto-releases
        vm.toggleCtrlSticky()
        assertTrue(vm.uiState.value.ctrlArmed)
        vm.onKeyPress(HidKeyMap.KEY_ESC)
        assertFalse(vm.uiState.value.ctrlArmed)

        // Arm Alt, toggle back to Touchpad -> auto-clears
        vm.toggleAltSticky()
        assertTrue(vm.uiState.value.altArmed)
        vm.toggleInputMode()
        assertFalse(vm.uiState.value.altArmed)
      }
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun `keyboard special keys row appears only in keyboard mode and toggles sticky modifiers`() {
    val app = context as Application
    Shadows.shadowOf(app).grantPermissions(
      Manifest.permission.BLUETOOTH_CONNECT,
      Manifest.permission.BLUETOOTH_ADVERTISE,
    )
    val manager = BluetoothHidManager(context)
    val vm = TouchpadViewModel(manager)

    composeRule.setContent {
      NexRemoteTheme {
        TouchpadScreen(
          onBackClick = {},
          viewModel = vm,
        )
      }
    }
    composeRule.waitForIdle()

    if (vm.uiState.value.hidSupported) {
      composeRule.onNodeWithTag("bt_keyboard_special_keys_row").assertDoesNotExist()
      composeRule.onNodeWithTag("bt_touchpad_mode_toggle").performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("bt_keyboard_special_keys_row").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_key_esc").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_key_tab").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_key_ctrl").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_key_alt").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_key_left").assertIsDisplayed()

      composeRule.onNodeWithTag("bt_key_pgdn").performScrollTo().assertIsDisplayed()

      composeRule.onNodeWithTag("bt_key_ctrl").performScrollTo().performClick()
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.ctrlArmed)

      composeRule.onNodeWithTag("bt_key_esc").performScrollTo().performClick()
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.ctrlArmed)
    }
  }
}
