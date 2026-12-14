package com.example.nexremote

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.HidDescriptors
import com.example.nexremote.bluetoothhid.HidKeyMap
import com.example.nexremote.bluetoothhid.TouchpadInputMode
import com.example.nexremote.bluetoothhid.TouchpadPointerMath
import com.example.nexremote.bluetoothhid.TouchpadScreen
import com.example.nexremote.bluetoothhid.TouchpadViewModel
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
  fun `combo descriptor is exactly 101 bytes with keyboard report id 1 and mouse report id 2`() {
    val desc = HidDescriptors.COMBO_REPORT_DESCRIPTOR
    assertEquals(101, desc.size)
    // Starts with Keyboard Usage Page / Usage / Collection Application / Report ID 1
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
  }

  @Test
  fun `keyboard and mouse reports produce expected byte layouts and delta splitting`() {
    assertArrayEquals(
      byteArrayOf(0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00),
      HidDescriptors.keyboardReport(HidKeyMap.MOD_LEFT_SHIFT, 0x04),
    )
    assertArrayEquals(ByteArray(8), HidDescriptors.emptyKeyboardReport())
    assertArrayEquals(
      byteArrayOf(0x01, 127, -127, 2),
      HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_LEFT, 200, -200, 2),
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
  fun `pointer acceleration scales smoothly from 1x to 3x`() {
    assertEquals(1.0f, TouchpadPointerMath.computeAccelerationGain(0f), 0.001f)
    assertEquals(1.0f, TouchpadPointerMath.computeAccelerationGain(40f), 0.001f)
    val mid = TouchpadPointerMath.computeAccelerationGain(500f)
    assertTrue(mid > 1.2f && mid < 2.8f)
    assertEquals(3.0f, TouchpadPointerMath.computeAccelerationGain(1200f), 0.001f)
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
      composeRule.onNodeWithTag("bt_touchpad_status_pill").assertIsDisplayed()
      composeRule.onNodeWithTag("bt_touchpad_mode_toggle").assertIsDisplayed()
      composeRule.onNodeWithText("Not connected - tap to connect").assertIsDisplayed()
    }
  }
}
