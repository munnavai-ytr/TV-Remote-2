package com.example.nexremote.bluetoothhid

import java.util.ArrayDeque
import kotlin.math.abs

internal enum class HidChannelKind {
  KEYBOARD,
  MOUSE_BUTTON,
  CONSUMER,
  SYSTEM_CONTROL,
}

internal data class QueuedHidEvent(
  val kind: HidChannelKind,
  val reportId: Int,
  val data: ByteArray,
  val isRelease: Boolean,
  val holdAfterPressMs: Long = 0L,
  val userHolding: Boolean = false,
  val keyboardModifier: Byte = 0,
  val keyboardKey: Byte = 0,
  val consumerUsage: Int = 0,
  val systemControlBits: Byte = 0,
  val mouseButtons: Int = HidDescriptors.MOUSE_BUTTON_NONE,
)

/**
 * Single-loop, bounded, coalescing HID report pipeline.
 *
 * - Mouse dx/dy and scroll wheel/pan are accumulated atomically (capped at +/-2000) and
 *   drained on each 16ms tick after ordered button/key/consumer/system-control events.
 * - Non-movement events live in a bounded queue (capacity 32); when full, oldest PRESS
 *   events are evicted while RELEASE events are never dropped.
 * - Press-to-release minimum hold durations (consumer 35ms, keyboard 25ms, mouse 20ms)
 *   are enforced without per-event coroutine delays.
 * - Failed RELEASE reports retry up to 3 times at 20ms intervals while connected.
 * - A 250ms watchdog force-releases any input held >1500ms without an explicit user-holding flag.
 */
internal class HidReportPipeline(
  private val clockMs: () -> Long,
  private val isConnected: () -> Boolean,
  private val sendReport: (reportId: Int, data: ByteArray) -> Boolean,
  private val delayFn: suspend (Long) -> Unit,
) {
  companion object {
    const val TICK_INTERVAL_MS: Long = 16L
    const val EVENT_QUEUE_CAPACITY: Int = 32
    const val ACCUMULATOR_LIMIT: Int = 2000
    const val MAX_DELTA_PER_REPORT: Int = 127
    const val MAX_MOUSE_CHUNKS_PER_TICK: Int = 4

    const val HOLD_CONSUMER_MS: Long = 35L
    const val HOLD_KEYBOARD_MS: Long = 25L
    const val HOLD_MOUSE_CLICK_MS: Long = 20L
    const val HOLD_SYSTEM_POWER_MS: Long = 150L

    const val RELEASE_RETRY_COUNT: Int = 3
    const val RELEASE_RETRY_INTERVAL_MS: Long = 20L

    const val WATCHDOG_INTERVAL_MS: Long = 250L
    const val STUCK_INPUT_TIMEOUT_MS: Long = 1500L
  }

  private val queueLock = Any()
  private val queue = ArrayDeque<QueuedHidEvent>(EVENT_QUEUE_CAPACITY)

  private val accLock = Any()
  private var accDx: Int = 0
  private var accDy: Int = 0
  private var accWheel: Int = 0
  private var accPan: Int = 0

  private var releaseNotBeforeMs: Long = 0L
  private var lastScrollSentMs: Long = Long.MIN_VALUE / 4
  private var lastWatchdogCheckMs: Long = Long.MIN_VALUE / 4

  @Volatile var activeMouseButtons: Int = HidDescriptors.MOUSE_BUTTON_NONE
    private set
  private var mouseButtonsHeldSinceMs: Long = 0L
  private var mouseButtonsUserHolding: Boolean = false

  @Volatile var activeKeyboardModifier: Byte = 0
    private set
  @Volatile var activeKeyboardKey: Byte = 0
    private set
  private var keyboardHeldSinceMs: Long = 0L
  private var keyboardUserHolding: Boolean = false

  @Volatile var activeConsumerUsage: Int = 0
    private set
  private var consumerHeldSinceMs: Long = 0L
  private var consumerUserHolding: Boolean = false

  @Volatile var activeSystemControl: Byte = HidDescriptors.SYSTEM_CONTROL_NONE
    private set
  private var systemHeldSinceMs: Long = 0L

  @Volatile private var pendingForceZeroReset: Boolean = false

  fun accumulateMouseMove(dx: Int, dy: Int) {
    if (dx == 0 && dy == 0) return
    synchronized(accLock) {
      accDx = (accDx + dx).coerceIn(-ACCUMULATOR_LIMIT, ACCUMULATOR_LIMIT)
      accDy = (accDy + dy).coerceIn(-ACCUMULATOR_LIMIT, ACCUMULATOR_LIMIT)
    }
  }

  fun accumulateScroll(wheel: Int, pan: Int) {
    if (wheel == 0 && pan == 0) return
    synchronized(accLock) {
      accWheel = (accWheel + wheel).coerceIn(-ACCUMULATOR_LIMIT, ACCUMULATOR_LIMIT)
      accPan = (accPan + pan).coerceIn(-ACCUMULATOR_LIMIT, ACCUMULATOR_LIMIT)
    }
  }

  fun enqueue(event: QueuedHidEvent): Boolean {
    synchronized(queueLock) {
      if (queue.size >= EVENT_QUEUE_CAPACITY) {
        val oldestPress = queue.firstOrNull { !it.isRelease }
        if (oldestPress != null) {
          queue.remove(oldestPress)
        } else if (!event.isRelease) {
          // Never drop a release event; drop incoming press instead if queue is all releases
          return false
        }
      }
      queue.addLast(event)
      return true
    }
  }

  fun isConsumerTapInFlight(): Boolean {
    if (activeConsumerUsage != 0) return true
    synchronized(queueLock) {
      return queue.any { it.kind == HidChannelKind.CONSUMER }
    }
  }

  fun isKeyboardTapInFlight(): Boolean {
    if (activeKeyboardKey != 0.toByte() || activeKeyboardModifier != 0.toByte()) return true
    synchronized(queueLock) {
      return queue.any { it.kind == HidChannelKind.KEYBOARD }
    }
  }

  fun setKeyboardUserHolding(holding: Boolean) {
    keyboardUserHolding = holding
    if (holding && (activeKeyboardModifier != 0.toByte() || activeKeyboardKey != 0.toByte())) {
      keyboardHeldSinceMs = clockMs()
    }
  }

  fun clearAllStateOnly() {
    synchronized(queueLock) {
      queue.clear()
    }
    synchronized(accLock) {
      accDx = 0
      accDy = 0
      accWheel = 0
      accPan = 0
    }
    releaseNotBeforeMs = 0L
    pendingForceZeroReset = false
    clearHeldTracking()
  }

  fun requestAllZeroReset() {
    synchronized(queueLock) {
      queue.clear()
    }
    synchronized(accLock) {
      accDx = 0
      accDy = 0
      accWheel = 0
      accPan = 0
    }
    releaseNotBeforeMs = 0L
    clearHeldTracking()
    pendingForceZeroReset = true
  }

  suspend fun flushAllZeroReportsNow() {
    requestAllZeroReset()
    pendingForceZeroReset = false
    if (!isConnected()) return
    sendReleaseReportWithRetry(HidDescriptors.REPORT_ID_KEYBOARD, HidDescriptors.emptyKeyboardReport())
    sendReleaseReportWithRetry(
      HidDescriptors.REPORT_ID_MOUSE,
      HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0),
    )
    sendReleaseReportWithRetry(HidDescriptors.REPORT_ID_CONSUMER, HidDescriptors.emptyConsumerReport())
    sendReleaseReportWithRetry(
      HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
      HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_NONE),
    )
  }

  suspend fun processTick() {
    if (!isConnected()) {
      clearAllStateOnly()
      return
    }

    if (pendingForceZeroReset) {
      flushAllZeroReportsNow()
      return
    }

    val nowMs = clockMs()

    // 1. Ordered queue is always processed before mouse movement
    while (isConnected()) {
      val nextEvent =
        synchronized(queueLock) {
          val head = queue.peekFirst() ?: return@synchronized null
          if (head.isRelease && clockMs() < releaseNotBeforeMs) {
            return@synchronized null
          }
          queue.removeFirst()
        } ?: break

      val sendNowMs = clockMs()
      applyHeldState(nextEvent, sendNowMs)

      if (!nextEvent.isRelease && nextEvent.holdAfterPressMs > 0L) {
        releaseNotBeforeMs = sendNowMs + nextEvent.holdAfterPressMs
      }

      val sent = sendReport(nextEvent.reportId, nextEvent.data)
      if (!sent && nextEvent.isRelease && isConnected()) {
        retryReleaseAfterFailure(nextEvent.reportId, nextEvent.data)
      }
    }

    if (!isConnected()) {
      clearAllStateOnly()
      return
    }

    // 2. Drain accumulated mouse movement + paced scroll (max 4 chunks of 127 per tick)
    sendAccumulatedMouseAndScroll(clockMs())

    // 3. Watchdog every 250ms: force-release anything stuck >1500ms without user-holding flag
    val postMs = clockMs()
    if (lastWatchdogCheckMs < 0L) {
      lastWatchdogCheckMs = postMs
    } else if (postMs - lastWatchdogCheckMs >= WATCHDOG_INTERVAL_MS) {
      lastWatchdogCheckMs = postMs
      if (hasAnyStuckHeldInput(postMs)) {
        flushAllZeroReportsNow()
      }
    }
  }

  fun queueSize(): Int = synchronized(queueLock) { queue.size }

  fun accumulatedSnapshot(): IntArray =
    synchronized(accLock) { intArrayOf(accDx, accDy, accWheel, accPan) }

  private suspend fun sendAccumulatedMouseAndScroll(nowMs: Long) {
    var wheelStep = 0
    var panStep = 0
    val chunks = ArrayList<Pair<Int, Int>>(MAX_MOUSE_CHUNKS_PER_TICK)

    synchronized(accLock) {
      if ((accWheel != 0 || accPan != 0) &&
        nowMs - lastScrollSentMs >= ScrollTuning.MIN_REPORT_INTERVAL_MS
      ) {
        wheelStep =
          accWheel.coerceIn(
            -ScrollTuning.MAX_NOTCHES_PER_REPORT,
            ScrollTuning.MAX_NOTCHES_PER_REPORT,
          )
        panStep =
          accPan.coerceIn(
            -ScrollTuning.MAX_NOTCHES_PER_REPORT,
            ScrollTuning.MAX_NOTCHES_PER_REPORT,
          )
        accWheel -= wheelStep
        accPan -= panStep
        if (wheelStep != 0 || panStep != 0) {
          lastScrollSentMs = nowMs
        }
      }

      var remX = accDx
      var remY = accDy
      while ((remX != 0 || remY != 0) && chunks.size < MAX_MOUSE_CHUNKS_PER_TICK) {
        val stepX = remX.coerceIn(-MAX_DELTA_PER_REPORT, MAX_DELTA_PER_REPORT)
        val stepY = remY.coerceIn(-MAX_DELTA_PER_REPORT, MAX_DELTA_PER_REPORT)
        chunks.add(stepX to stepY)
        remX -= stepX
        remY -= stepY
      }
      accDx = remX
      accDy = remY
    }

    if (chunks.isEmpty() && wheelStep == 0 && panStep == 0) {
      return
    }

    val buttons = activeMouseButtons
    if (chunks.isEmpty()) {
      sendReport(
        HidDescriptors.REPORT_ID_MOUSE,
        HidDescriptors.mouseReport(
          buttons = buttons,
          dx = 0,
          dy = 0,
          wheel = wheelStep,
          pan = panStep,
        ),
      )
      return
    }

    for (i in chunks.indices) {
      if (!isConnected()) break
      val (cx, cy) = chunks[i]
      val w = if (i == 0) wheelStep else 0
      val p = if (i == 0) panStep else 0
      sendReport(
        HidDescriptors.REPORT_ID_MOUSE,
        HidDescriptors.mouseReport(
          buttons = buttons,
          dx = cx,
          dy = cy,
          wheel = w,
          pan = p,
        ),
      )
    }
  }

  private fun applyHeldState(event: QueuedHidEvent, nowMs: Long) {
    when (event.kind) {
      HidChannelKind.MOUSE_BUTTON -> {
        if (event.isRelease) {
          activeMouseButtons = event.mouseButtons
          if (activeMouseButtons == HidDescriptors.MOUSE_BUTTON_NONE) {
            mouseButtonsHeldSinceMs = 0L
            mouseButtonsUserHolding = false
          }
        } else {
          activeMouseButtons = event.mouseButtons
          mouseButtonsHeldSinceMs = nowMs
          mouseButtonsUserHolding = event.userHolding
        }
      }
      HidChannelKind.KEYBOARD -> {
        if (event.isRelease) {
          activeKeyboardModifier = 0
          activeKeyboardKey = 0
          keyboardHeldSinceMs = 0L
          keyboardUserHolding = false
        } else {
          activeKeyboardModifier = event.keyboardModifier
          activeKeyboardKey = event.keyboardKey
          keyboardHeldSinceMs = nowMs
          keyboardUserHolding = event.userHolding
        }
      }
      HidChannelKind.CONSUMER -> {
        if (event.isRelease) {
          activeConsumerUsage = 0
          consumerHeldSinceMs = 0L
          consumerUserHolding = false
        } else {
          activeConsumerUsage = event.consumerUsage
          consumerHeldSinceMs = nowMs
          consumerUserHolding = event.userHolding
        }
      }
      HidChannelKind.SYSTEM_CONTROL -> {
        if (event.isRelease) {
          activeSystemControl = HidDescriptors.SYSTEM_CONTROL_NONE
          systemHeldSinceMs = 0L
        } else {
          activeSystemControl = event.systemControlBits
          systemHeldSinceMs = nowMs
        }
      }
    }
  }

  private fun clearHeldTracking() {
    activeMouseButtons = HidDescriptors.MOUSE_BUTTON_NONE
    mouseButtonsHeldSinceMs = 0L
    mouseButtonsUserHolding = false
    activeKeyboardModifier = 0
    activeKeyboardKey = 0
    keyboardHeldSinceMs = 0L
    keyboardUserHolding = false
    activeConsumerUsage = 0
    consumerHeldSinceMs = 0L
    consumerUserHolding = false
    activeSystemControl = HidDescriptors.SYSTEM_CONTROL_NONE
    systemHeldSinceMs = 0L
  }

  private fun hasAnyStuckHeldInput(nowMs: Long): Boolean {
    val mouseStuck =
      activeMouseButtons != HidDescriptors.MOUSE_BUTTON_NONE &&
        !mouseButtonsUserHolding &&
        mouseButtonsHeldSinceMs > 0L &&
        nowMs - mouseButtonsHeldSinceMs > STUCK_INPUT_TIMEOUT_MS
    val keyboardStuck =
      (activeKeyboardModifier != 0.toByte() || activeKeyboardKey != 0.toByte()) &&
        !keyboardUserHolding &&
        keyboardHeldSinceMs > 0L &&
        nowMs - keyboardHeldSinceMs > STUCK_INPUT_TIMEOUT_MS
    val consumerStuck =
      activeConsumerUsage != 0 &&
        !consumerUserHolding &&
        consumerHeldSinceMs > 0L &&
        nowMs - consumerHeldSinceMs > STUCK_INPUT_TIMEOUT_MS
    val systemStuck =
      activeSystemControl != HidDescriptors.SYSTEM_CONTROL_NONE &&
        systemHeldSinceMs > 0L &&
        nowMs - systemHeldSinceMs > STUCK_INPUT_TIMEOUT_MS
    return mouseStuck || keyboardStuck || consumerStuck || systemStuck
  }

  private suspend fun sendReleaseReportWithRetry(reportId: Int, data: ByteArray) {
    val sent = sendReport(reportId, data)
    if (!sent && isConnected()) {
      retryReleaseAfterFailure(reportId, data)
    }
  }

  private suspend fun retryReleaseAfterFailure(reportId: Int, data: ByteArray) {
    var retries = 0
    while (retries < RELEASE_RETRY_COUNT && isConnected()) {
      retries++
      delayFn(RELEASE_RETRY_INTERVAL_MS)
      if (!isConnected()) break
      if (sendReport(reportId, data)) break
    }
  }
}
