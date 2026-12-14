package com.example.nexremote.bluetoothhid

import kotlin.math.abs
import kotlin.math.max

/**
 * Standard USB/Bluetooth HID composite keyboard + mouse report descriptor
 * (Report ID 1 = 8-byte keyboard boot-compatible report, Report ID 2 = 4-byte mouse report).
 */
object HidDescriptors {
  const val REPORT_ID_KEYBOARD: Int = 1
  const val REPORT_ID_MOUSE: Int = 2

  const val MOUSE_BUTTON_NONE: Int = 0x00
  const val MOUSE_BUTTON_LEFT: Int = 0x01
  const val MOUSE_BUTTON_RIGHT: Int = 0x02
  const val MOUSE_BUTTON_MIDDLE: Int = 0x04

  val COMBO_REPORT_DESCRIPTOR: ByteArray =
    byteArrayOf(
      // Keyboard (Report ID 1, 8 bytes: [modifiers, reserved, key1..key6])
      0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x06.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x01.toByte(), 0x05.toByte(), 0x07.toByte(), 0x19.toByte(), 0xE0.toByte(),
      0x29.toByte(), 0xE7.toByte(), 0x15.toByte(), 0x00.toByte(), 0x25.toByte(), 0x01.toByte(),
      0x75.toByte(), 0x01.toByte(), 0x95.toByte(), 0x08.toByte(), 0x81.toByte(), 0x02.toByte(),
      0x95.toByte(), 0x01.toByte(), 0x75.toByte(), 0x08.toByte(), 0x81.toByte(), 0x01.toByte(),
      0x95.toByte(), 0x06.toByte(), 0x75.toByte(), 0x08.toByte(), 0x15.toByte(), 0x00.toByte(),
      0x25.toByte(), 0x65.toByte(), 0x05.toByte(), 0x07.toByte(), 0x19.toByte(), 0x00.toByte(),
      0x29.toByte(), 0x65.toByte(), 0x81.toByte(), 0x00.toByte(), 0xC0.toByte(),
      // Mouse (Report ID 2, 4 bytes: [buttons, dx, dy, wheel])
      0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x02.toByte(), 0xA1.toByte(), 0x01.toByte(),
      0x85.toByte(), 0x02.toByte(), 0x09.toByte(), 0x01.toByte(), 0xA1.toByte(), 0x00.toByte(),
      0x05.toByte(), 0x09.toByte(), 0x19.toByte(), 0x01.toByte(), 0x29.toByte(), 0x03.toByte(),
      0x15.toByte(), 0x00.toByte(), 0x25.toByte(), 0x01.toByte(), 0x95.toByte(), 0x03.toByte(),
      0x75.toByte(), 0x01.toByte(), 0x81.toByte(), 0x02.toByte(), 0x95.toByte(), 0x01.toByte(),
      0x75.toByte(), 0x05.toByte(), 0x81.toByte(), 0x03.toByte(), 0x05.toByte(), 0x01.toByte(),
      0x09.toByte(), 0x30.toByte(), 0x09.toByte(), 0x31.toByte(), 0x09.toByte(), 0x38.toByte(),
      0x15.toByte(), 0x81.toByte(), 0x25.toByte(), 0x7F.toByte(), 0x75.toByte(), 0x08.toByte(),
      0x95.toByte(), 0x03.toByte(), 0x81.toByte(), 0x06.toByte(), 0xC0.toByte(), 0xC0.toByte(),
    )

  fun keyboardReport(modifiers: Byte, keyCode: Byte): ByteArray =
    byteArrayOf(modifiers, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)

  fun emptyKeyboardReport(): ByteArray = ByteArray(8)

  fun mouseReport(buttons: Int, dx: Int, dy: Int, wheel: Int = 0): ByteArray =
    byteArrayOf(
      (buttons and 0x07).toByte(),
      dx.coerceIn(-127, 127).toByte(),
      dy.coerceIn(-127, 127).toByte(),
      wheel.coerceIn(-127, 127).toByte(),
    )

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
