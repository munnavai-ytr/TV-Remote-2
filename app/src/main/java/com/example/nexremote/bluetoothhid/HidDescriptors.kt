package com.example.nexremote.bluetoothhid

import kotlin.math.abs
import kotlin.math.max

/**
 * USB/Bluetooth HID composite keyboard + mouse (wheel & pan) + consumer control + system control
 * report descriptor (168 bytes).
 * - Report ID 1 = 8-byte keyboard: [modifiers, 0, key1..key6]
 * - Report ID 2 = 5-byte mouse: [buttons, dx, dy, wheel, pan]
 * - Report ID 3 = 2-byte consumer control: [usageLow, usageHigh]
 * - Report ID 4 = 1-byte system control: [bit0 Power Down]
 */
object HidDescriptors {
  const val REPORT_ID_KEYBOARD: Int = 1
  const val REPORT_ID_MOUSE: Int = 2
  const val REPORT_ID_CONSUMER: Int = 3
  const val REPORT_ID_SYSTEM_CONTROL: Int = 4

  const val MOUSE_BUTTON_NONE: Int = 0x00
  const val MOUSE_BUTTON_LEFT: Int = 0x01
  const val MOUSE_BUTTON_RIGHT: Int = 0x02
  const val MOUSE_BUTTON_MIDDLE: Int = 0x04

  const val CONSUMER_USAGE_MENU: Int = 0x0040
  const val CONSUMER_USAGE_CHANNEL_UP: Int = 0x009C
  const val CONSUMER_USAGE_CHANNEL_DOWN: Int = 0x009D
  const val CONSUMER_USAGE_PLAY: Int = 0x00B0
  const val CONSUMER_USAGE_PAUSE: Int = 0x00B1
  const val CONSUMER_USAGE_FAST_FORWARD: Int = 0x00B3
  const val CONSUMER_USAGE_REWIND: Int = 0x00B4
  const val CONSUMER_USAGE_NEXT: Int = 0x00B5
  const val CONSUMER_USAGE_PREVIOUS: Int = 0x00B6
  const val CONSUMER_USAGE_STOP: Int = 0x00B7
  const val CONSUMER_USAGE_PLAY_PAUSE: Int = 0x00CD
  const val CONSUMER_USAGE_MUTE: Int = 0x00E2
  const val CONSUMER_USAGE_VOLUME_UP: Int = 0x00E9
  const val CONSUMER_USAGE_VOLUME_DOWN: Int = 0x00EA
  const val CONSUMER_USAGE_SEARCH: Int = 0x0221
  const val CONSUMER_USAGE_HOME: Int = 0x0223
  const val CONSUMER_USAGE_BACK: Int = 0x0224
  const val CONSUMER_USAGE_FORWARD: Int = 0x0225

  const val SYSTEM_CONTROL_NONE: Byte = 0x00
  const val SYSTEM_CONTROL_POWER_DOWN: Byte = 0x01

  val COMBO_REPORT_DESCRIPTOR: ByteArray =
    byteArrayOf(
      // Report ID 1: Keyboard (47 bytes)
      0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x06.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x01.toByte(), 0x05.toByte(), 0x07.toByte(), 0x19.toByte(), 0xE0.toByte(),
      0x29.toByte(), 0xE7.toByte(), 0x15.toByte(), 0x00.toByte(), 0x25.toByte(), 0x01.toByte(),
      0x75.toByte(), 0x01.toByte(), 0x95.toByte(), 0x08.toByte(), 0x81.toByte(), 0x02.toByte(),
      0x95.toByte(), 0x01.toByte(), 0x75.toByte(), 0x08.toByte(), 0x81.toByte(), 0x01.toByte(),
      0x95.toByte(), 0x06.toByte(), 0x75.toByte(), 0x08.toByte(), 0x15.toByte(), 0x00.toByte(),
      0x25.toByte(), 0x65.toByte(), 0x05.toByte(), 0x07.toByte(), 0x19.toByte(), 0x00.toByte(),
      0x29.toByte(), 0x65.toByte(), 0x81.toByte(), 0x00.toByte(), 0xC0.toByte(),
      // Report ID 2: Mouse with Wheel + Pan (69 bytes)
      0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x02.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x02.toByte(), 0x09.toByte(), 0x01.toByte(), 0xA1.toByte(), 0x00.toByte(),
      0x05.toByte(), 0x09.toByte(), 0x19.toByte(), 0x01.toByte(), 0x29.toByte(), 0x03.toByte(),
      0x15.toByte(), 0x00.toByte(), 0x25.toByte(), 0x01.toByte(), 0x95.toByte(), 0x03.toByte(),
      0x75.toByte(), 0x01.toByte(), 0x81.toByte(), 0x02.toByte(), 0x95.toByte(), 0x01.toByte(),
      0x75.toByte(), 0x05.toByte(), 0x81.toByte(), 0x03.toByte(), 0x05.toByte(), 0x01.toByte(),
      0x09.toByte(), 0x30.toByte(), 0x09.toByte(), 0x31.toByte(), 0x09.toByte(), 0x38.toByte(),
      0x15.toByte(), 0x81.toByte(), 0x25.toByte(), 0x7F.toByte(), 0x75.toByte(), 0x08.toByte(),
      0x95.toByte(), 0x03.toByte(), 0x81.toByte(), 0x06.toByte(), 0x05.toByte(), 0x0C.toByte(),
      0x0A.toByte(), 0x38.toByte(), 0x02.toByte(), 0x15.toByte(), 0x81.toByte(), 0x25.toByte(),
      0x7F.toByte(), 0x75.toByte(), 0x08.toByte(), 0x95.toByte(), 0x01.toByte(), 0x81.toByte(),
      0x06.toByte(), 0xC0.toByte(), 0xC0.toByte(),
      // Report ID 3: Consumer Control (25 bytes)
      0x05.toByte(), 0x0C.toByte(), 0x09.toByte(), 0x01.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x03.toByte(), 0x15.toByte(), 0x00.toByte(), 0x26.toByte(), 0xFF.toByte(),
      0x03.toByte(), 0x19.toByte(), 0x00.toByte(), 0x2A.toByte(), 0xFF.toByte(), 0x03.toByte(),
      0x75.toByte(), 0x10.toByte(), 0x95.toByte(), 0x01.toByte(), 0x81.toByte(), 0x00.toByte(),
      0xC0.toByte(),
      // Report ID 4: System Control (27 bytes)
      0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x80.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x04.toByte(), 0x19.toByte(), 0x81.toByte(), 0x29.toByte(), 0x83.toByte(),
      0x15.toByte(), 0x00.toByte(), 0x25.toByte(), 0x01.toByte(), 0x75.toByte(), 0x01.toByte(),
      0x95.toByte(), 0x03.toByte(), 0x81.toByte(), 0x02.toByte(), 0x95.toByte(), 0x05.toByte(),
      0x81.toByte(), 0x03.toByte(), 0xC0.toByte(),
    )

  fun keyboardReport(modifiers: Byte, keyCode: Byte): ByteArray =
    byteArrayOf(modifiers, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)

  fun emptyKeyboardReport(): ByteArray = ByteArray(8)

  fun mouseReport(
    buttons: Int,
    dx: Int,
    dy: Int,
    wheel: Int = 0,
    pan: Int = 0,
  ): ByteArray =
    byteArrayOf(
      (buttons and 0x07).toByte(),
      dx.coerceIn(-127, 127).toByte(),
      dy.coerceIn(-127, 127).toByte(),
      wheel.coerceIn(-127, 127).toByte(),
      pan.coerceIn(-127, 127).toByte(),
    )

  fun consumerReport(usageId: Int): ByteArray =
    byteArrayOf(
      (usageId and 0xFF).toByte(),
      ((usageId ushr 8) and 0xFF).toByte(),
    )

  fun emptyConsumerReport(): ByteArray = ByteArray(2)

  fun systemControlReport(bits: Byte): ByteArray = byteArrayOf(bits)

  /**
   * Splits large relative pointer deltas (> 127 or < -127) into sequential signed-byte chunks
   * so every HID mouse report remains within [-127, 127].
   */
  fun splitDeltaChunks(dx: Int, dy: Int): List<Pair<Int, Int>> {
    if (dx == 0 && dy == 0) return listOf(0 to 0)
    var remX = dx
    var remY = dy
    val chunks = ArrayList<Pair<Int, Int>>(max(1, max(abs(dx), abs(dy)) / 127 + 1))
    while (remX != 0 || remY != 0) {
      val stepX = remX.coerceIn(-127, 127)
      val stepY = remY.coerceIn(-127, 127)
      chunks.add(stepX to stepY)
      remX -= stepX
      remY -= stepY
    }
    return chunks
  }
}
