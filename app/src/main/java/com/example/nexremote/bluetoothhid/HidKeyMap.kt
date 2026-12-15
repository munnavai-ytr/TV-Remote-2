package com.example.nexremote.bluetoothhid

import kotlin.math.min

data class HidKeyStroke(
  val modifier: Byte,
  val keyCode: Byte,
)

data class SentinelDiffResult(
  val backspaceCount: Int,
  val insertedText: String,
)

/**
 * Maps US-English keyboard characters and soft-keyboard sentinel buffer edits
 * into USB HID Usage Page 0x07 key codes and modifier masks.
 */
object HidKeyMap {
  const val MOD_NONE: Byte = 0x00
  const val MOD_LEFT_CTRL: Byte = 0x01
  const val MOD_LEFT_SHIFT: Byte = 0x02
  const val MOD_LEFT_ALT: Byte = 0x04
  const val MOD_LEFT_GUI: Byte = 0x08

  const val KEY_ENTER: Byte = 0x28
  const val KEY_ESC: Byte = 0x29
  const val KEY_BACKSPACE: Byte = 0x2A
  const val KEY_TAB: Byte = 0x2B
  const val KEY_SPACE: Byte = 0x2C
  const val KEY_HOME: Byte = 0x4A
  const val KEY_PAGE_UP: Byte = 0x4B
  const val KEY_DELETE: Byte = 0x4C
  const val KEY_END: Byte = 0x4D
  const val KEY_PAGE_DOWN: Byte = 0x4E
  const val KEY_RIGHT_ARROW: Byte = 0x4F
  const val KEY_LEFT_ARROW: Byte = 0x50
  const val KEY_DOWN_ARROW: Byte = 0x51
  const val KEY_UP_ARROW: Byte = 0x52

  val SENTINEL_BUFFER: String = " ".repeat(20)

  fun mapChar(ch: Char): HidKeyStroke? =
    when (ch) {
      in 'a'..'z' -> HidKeyStroke(MOD_NONE, (0x04 + (ch - 'a')).toByte())
      in 'A'..'Z' -> HidKeyStroke(MOD_LEFT_SHIFT, (0x04 + (ch - 'A')).toByte())
      in '1'..'9' -> HidKeyStroke(MOD_NONE, (0x1E + (ch - '1')).toByte())
      '0' -> HidKeyStroke(MOD_NONE, 0x27)
      '\n', '\r' -> HidKeyStroke(MOD_NONE, KEY_ENTER)
      '\t' -> HidKeyStroke(MOD_NONE, KEY_TAB)
      ' ' -> HidKeyStroke(MOD_NONE, KEY_SPACE)
      '-' -> HidKeyStroke(MOD_NONE, 0x2D)
      '=' -> HidKeyStroke(MOD_NONE, 0x2E)
      '[' -> HidKeyStroke(MOD_NONE, 0x2F)
      ']' -> HidKeyStroke(MOD_NONE, 0x30)
      '\\' -> HidKeyStroke(MOD_NONE, 0x31)
      ';' -> HidKeyStroke(MOD_NONE, 0x33)
      '\'' -> HidKeyStroke(MOD_NONE, 0x34)
      '`' -> HidKeyStroke(MOD_NONE, 0x35)
      ',' -> HidKeyStroke(MOD_NONE, 0x36)
      '.' -> HidKeyStroke(MOD_NONE, 0x37)
      '/' -> HidKeyStroke(MOD_NONE, 0x38)
      '!' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x1E)
      '@' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x1F)
      '#' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x20)
      '$' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x21)
      '%' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x22)
      '^' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x23)
      '&' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x24)
      '*' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x25)
      '(' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x26)
      ')' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x27)
      '_' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x2D)
      '+' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x2E)
      '{' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x2F)
      '}' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x30)
      '|' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x31)
      ':' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x33)
      '"' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x34)
      '~' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x35)
      '<' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x36)
      '>' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x37)
      '?' -> HidKeyStroke(MOD_LEFT_SHIFT, 0x38)
      else -> null
    }

  /**
   * Computes deleted (Backspace) count and inserted text relative to [sentinel].
   */
  fun diffSentinelInput(
    newText: String,
    sentinel: String = SENTINEL_BUFFER,
  ): SentinelDiffResult {
    var prefix = 0
    val minLen = min(sentinel.length, newText.length)
    while (prefix < minLen && sentinel[prefix] == newText[prefix]) {
      prefix++
    }
    var suffix = 0
    val maxSuffix = min(sentinel.length - prefix, newText.length - prefix)
    while (
      suffix < maxSuffix &&
        sentinel[sentinel.length - 1 - suffix] == newText[newText.length - 1 - suffix]
    ) {
      suffix++
    }
    val deletedCount = (sentinel.length - prefix - suffix).coerceAtLeast(0)
    val inserted =
      if (prefix <= newText.length - suffix) {
        newText.substring(prefix, newText.length - suffix)
      } else {
        ""
      }
    return SentinelDiffResult(
      backspaceCount = deletedCount,
      insertedText = inserted,
    )
  }
}
