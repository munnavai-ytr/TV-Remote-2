package com.example.nexremote

import com.example.nexremote.bluetoothhid.HidChannelKind
import com.example.nexremote.bluetoothhid.HidDescriptors
import com.example.nexremote.bluetoothhid.HidKeyMap
import com.example.nexremote.bluetoothhid.HidReportPipeline
import com.example.nexremote.bluetoothhid.QueuedHidEvent
import com.example.nexremote.bluetoothhid.ScrollTuning
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4HidPipelineTest {

  private data class SentReport(
    val timeMs: Long,
    val reportId: Int,
    val data: ByteArray,
  )

  private fun newHarness(
    initialTimeMs: Long = 1_000L,
    connectedInit: Boolean = true,
  ): Harness {
    return Harness(initialTimeMs, connectedInit)
  }

  private class Harness(
    var nowMs: Long,
    var connected: Boolean,
  ) {
    val sent = mutableListOf<SentReport>()
    val retryDelays = mutableListOf<Long>()
    var sendResponder: (Int, ByteArray) -> Boolean = { _, _ -> true }

    val pipeline =
      HidReportPipeline(
        clockMs = { nowMs },
        isConnected = { connected },
        sendReport = { reportId, data ->
          sent.add(SentReport(nowMs, reportId, data.copyOf()))
          sendResponder(reportId, data)
        },
        delayFn = { ms ->
          retryDelays.add(ms)
          nowMs += ms
        },
      )
  }

  @Test
  fun `mouse movement coalesces into combined reports capped at 2000 and 4 chunks per tick`() = runTest {
    val h = newHarness()
    // Nothing accumulated -> nothing sent
    h.pipeline.processTick()
    assertTrue(h.sent.isEmpty())

    // Accumulate 3000 -> capped to 2000
    h.pipeline.accumulateMouseMove(1500, -1500)
    h.pipeline.accumulateMouseMove(1500, -1500)
    assertEquals(2000, h.pipeline.accumulatedSnapshot()[0])
    assertEquals(-2000, h.pipeline.accumulatedSnapshot()[1])

    // Tick 1: sends at most 4 chunks of 127 (4 * 127 = 508), leaving 1492 remaining
    h.pipeline.processTick()
    assertEquals(4, h.sent.size)
    assertTrue(h.sent.all { it.reportId == HidDescriptors.REPORT_ID_MOUSE })
    assertEquals(127, h.sent[0].data[1].toInt())
    assertEquals(-127, h.sent[0].data[2].toInt())
    assertEquals(2000 - 508, h.pipeline.accumulatedSnapshot()[0])
  }

  @Test
  fun `queue capacity is 32 dropping oldest press events while never dropping release events`() = runTest {
    val h = newHarness()

    // Enqueue 20 press/release pairs = 40 events into capacity 32 queue.
    // 8 oldest PRESS events should be evicted while all 20 RELEASE events remain.
    for (i in 1..20) {
      h.pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.CONSUMER,
          reportId = HidDescriptors.REPORT_ID_CONSUMER,
          data = HidDescriptors.consumerReport(i),
          isRelease = false,
          holdAfterPressMs = HidReportPipeline.HOLD_CONSUMER_MS,
          consumerUsage = i,
        )
      )
      h.pipeline.enqueue(
        QueuedHidEvent(
          kind = HidChannelKind.CONSUMER,
          reportId = HidDescriptors.REPORT_ID_CONSUMER,
          data = HidDescriptors.emptyConsumerReport(),
          isRelease = true,
        )
      )
    }

    assertEquals(32, h.pipeline.queueSize())
    // Drain all queued events by stepping time
    repeat(25) {
      h.nowMs += 40L
      h.pipeline.processTick()
    }
    val releases = h.sent.count { it.reportId == HidDescriptors.REPORT_ID_CONSUMER && it.data.contentEquals(HidDescriptors.emptyConsumerReport()) }
    val presses = h.sent.count { it.reportId == HidDescriptors.REPORT_ID_CONSUMER && !it.data.contentEquals(HidDescriptors.emptyConsumerReport()) }
    assertEquals(20, releases)
    assertEquals(12, presses)
  }

  @Test
  fun `queue events are processed before mouse movement and minimum hold durations are enforced`() = runTest {
    val h = newHarness(initialTimeMs = 1000L)

    // Consumer press + release + mouse movement in same tick
    h.pipeline.accumulateMouseMove(10, 20)
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_VOLUME_UP),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_CONSUMER_MS,
        consumerUsage = HidDescriptors.CONSUMER_USAGE_VOLUME_UP,
      )
    )
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.emptyConsumerReport(),
        isRelease = true,
      )
    )

    // Tick at t=1000: consumer press goes FIRST, release waits (>=35ms), mouse move goes after queue
    h.pipeline.processTick()
    assertEquals(2, h.sent.size)
    assertEquals(HidDescriptors.REPORT_ID_CONSUMER, h.sent[0].reportId)
    assertArrayEquals(
      HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_VOLUME_UP),
      h.sent[0].data,
    )
    assertEquals(HidDescriptors.REPORT_ID_MOUSE, h.sent[1].reportId)
    assertTrue(h.pipeline.isConsumerTapInFlight())

    // Tick at t=1016 (<35ms): release still held back
    h.nowMs = 1016L
    h.pipeline.processTick()
    assertEquals(2, h.sent.size)
    assertTrue(h.pipeline.isConsumerTapInFlight())

    // Tick at t=1035 (>=35ms): release now emitted
    h.nowMs = 1035L
    h.pipeline.processTick()
    assertEquals(3, h.sent.size)
    assertEquals(HidDescriptors.REPORT_ID_CONSUMER, h.sent[2].reportId)
    assertArrayEquals(HidDescriptors.emptyConsumerReport(), h.sent[2].data)
    assertFalse(h.pipeline.isConsumerTapInFlight())

    // Keyboard 25ms and mouse click 20ms minimums
    assertEquals(25L, HidReportPipeline.HOLD_KEYBOARD_MS)
    assertEquals(20L, HidReportPipeline.HOLD_MOUSE_CLICK_MS)
  }

  @Test
  fun `failed release retries up to 3 times at 20ms intervals`() = runTest {
    val h = newHarness()
    var releaseAttempts = 0
    h.sendResponder = { reportId, data ->
      if (reportId == HidDescriptors.REPORT_ID_CONSUMER && data.contentEquals(HidDescriptors.emptyConsumerReport())) {
        releaseAttempts++
        false
      } else {
        true
      }
    }

    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN),
        isRelease = false,
        holdAfterPressMs = HidReportPipeline.HOLD_CONSUMER_MS,
        consumerUsage = HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN,
      )
    )
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.emptyConsumerReport(),
        isRelease = true,
      )
    )

    h.pipeline.processTick()
    h.nowMs += 40L
    h.pipeline.processTick()

    // 1 initial attempt + 3 retries = 4 total attempts at 20ms intervals
    assertEquals(4, releaseAttempts)
    assertEquals(listOf(20L, 20L, 20L), h.retryDelays)
  }

  @Test
  fun `watchdog force-releases stuck non-userHolding inputs after 1500ms while preserving userHolding`() = runTest {
    val h = newHarness(initialTimeMs = 1_000L)

    // 1. Stuck consumer without userHolding
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.CONSUMER,
        reportId = HidDescriptors.REPORT_ID_CONSUMER,
        data = HidDescriptors.consumerReport(HidDescriptors.CONSUMER_USAGE_VOLUME_UP),
        isRelease = false,
        userHolding = false,
        consumerUsage = HidDescriptors.CONSUMER_USAGE_VOLUME_UP,
      )
    )
    h.pipeline.processTick() // initializes watchdog at t=1000
    assertEquals(HidDescriptors.CONSUMER_USAGE_VOLUME_UP, h.pipeline.activeConsumerUsage)

    // Advance 1600ms -> watchdog fires (>1500ms) and emits all-zero reports for IDs 1..4
    h.nowMs += 1600L
    h.sent.clear()
    h.pipeline.processTick()

    assertEquals(0, h.pipeline.activeConsumerUsage)
    assertEquals(
      listOf(
        HidDescriptors.REPORT_ID_KEYBOARD,
        HidDescriptors.REPORT_ID_MOUSE,
        HidDescriptors.REPORT_ID_CONSUMER,
        HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
      ),
      h.sent.map { it.reportId },
    )

    // 2. Dragging with userHolding = true must NOT be force-released by watchdog
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.MOUSE_BUTTON,
        reportId = HidDescriptors.REPORT_ID_MOUSE,
        data = HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_LEFT, 0, 0, 0, 0),
        isRelease = false,
        userHolding = true,
        mouseButtons = HidDescriptors.MOUSE_BUTTON_LEFT,
      )
    )
    h.pipeline.processTick()
    h.nowMs += 2000L
    h.sent.clear()
    h.pipeline.processTick()
    assertEquals(HidDescriptors.MOUSE_BUTTON_LEFT, h.pipeline.activeMouseButtons)
    assertTrue(h.sent.isEmpty())
  }

  @Test
  fun `flushAllZeroReportsNow clears queue and sends zero reports for all 4 report ids`() = runTest {
    val h = newHarness()
    h.pipeline.accumulateMouseMove(100, 100)
    h.pipeline.enqueue(
      QueuedHidEvent(
        kind = HidChannelKind.KEYBOARD,
        reportId = HidDescriptors.REPORT_ID_KEYBOARD,
        data = HidDescriptors.keyboardReport(HidKeyMap.MOD_LEFT_CTRL, HidKeyMap.KEY_ESC),
        isRelease = false,
        userHolding = true,
        keyboardModifier = HidKeyMap.MOD_LEFT_CTRL,
        keyboardKey = HidKeyMap.KEY_ESC,
      )
    )
    h.pipeline.processTick()
    h.sent.clear()

    h.pipeline.flushAllZeroReportsNow()
    assertEquals(0, h.pipeline.queueSize())
    assertEquals(0, h.pipeline.activeKeyboardKey.toInt())
    assertEquals(0, h.pipeline.activeKeyboardModifier.toInt())
    assertEquals(
      listOf(
        HidDescriptors.REPORT_ID_KEYBOARD,
        HidDescriptors.REPORT_ID_MOUSE,
        HidDescriptors.REPORT_ID_CONSUMER,
        HidDescriptors.REPORT_ID_SYSTEM_CONTROL,
      ),
      h.sent.map { it.reportId },
    )
    assertArrayEquals(HidDescriptors.emptyKeyboardReport(), h.sent[0].data)
    assertArrayEquals(HidDescriptors.mouseReport(HidDescriptors.MOUSE_BUTTON_NONE, 0, 0, 0, 0), h.sent[1].data)
    assertArrayEquals(HidDescriptors.emptyConsumerReport(), h.sent[2].data)
    assertArrayEquals(HidDescriptors.systemControlReport(HidDescriptors.SYSTEM_CONTROL_NONE), h.sent[3].data)
  }

  @Test
  fun `scroll tuning constants match phase 4 specification`() {
    assertEquals(36f, ScrollTuning.NOTCH_DISTANCE_DP, 0.001f)
    assertEquals(1.0f, ScrollTuning.MIN_GAIN, 0.001f)
    assertEquals(1.5f, ScrollTuning.MAX_GAIN, 0.001f)
    assertEquals(1200f, ScrollTuning.FULL_GAIN_SPEED_DP_PER_SEC, 0.001f)
    assertEquals(2, ScrollTuning.MAX_NOTCHES_PER_REPORT)
    assertEquals(40L, ScrollTuning.MIN_REPORT_INTERVAL_MS)
    assertEquals(8f, ScrollTuning.MOMENTUM_MIN_START_SPEED_NOTCHES_PER_SEC, 0.001f)
    assertEquals(10f, ScrollTuning.MOMENTUM_MAX_INITIAL_SPEED_NOTCHES_PER_SEC, 0.001f)
    assertEquals(0.88f, ScrollTuning.MOMENTUM_DECAY_PER_FRAME, 0.001f)
    assertEquals(16L, ScrollTuning.MOMENTUM_FRAME_INTERVAL_MS)
    assertEquals(1.5f, ScrollTuning.MOMENTUM_STOP_SPEED_NOTCHES_PER_SEC, 0.001f)
    assertEquals(5, ScrollTuning.MOMENTUM_MAX_TOTAL_NOTCHES)
    assertEquals(40f, ScrollTuning.PINCH_NOTCH_DISTANCE_DP, 0.001f)
    assertEquals(1, ScrollTuning.PINCH_MAX_NOTCHES_PER_REPORT)
    assertEquals(60L, ScrollTuning.PINCH_MIN_REPORT_INTERVAL_MS)
  }
}
