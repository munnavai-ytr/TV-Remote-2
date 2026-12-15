package com.example.nexremote

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.nexremote.presentation.guide.GuideController
import com.example.nexremote.presentation.guide.GuideOverlay
import com.example.nexremote.presentation.guide.GuideTargets
import com.example.nexremote.presentation.guide.LocalGuideController
import com.example.nexremote.presentation.guide.NexRemoteGuideSteps
import com.example.nexremote.presentation.guide.guideTarget
import com.example.nexremote.presentation.screens.tutorial.TutorialScreen
import com.example.nexremote.presentation.theme.NexRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuideTourTest {

  @get:Rule val composeRule = createComposeRule()

  private val context: Context = RuntimeEnvironment.getApplication()

  private fun clearGuidePrefs() {
    context.getSharedPreferences(GuideController.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @Test
  fun `guide controller runs automatically once on first launch and persists skip or finish`() {
    clearGuidePrefs()
    val controller = GuideController(context)

    assertFalse(controller.isGuideCompleted())
    controller.startIfFirstRun()
    assertTrue(controller.uiState.value.isVisible)
    assertEquals(0, controller.uiState.value.currentStepIndex)
    assertEquals(16, controller.uiState.value.totalSteps)

    controller.nextStep()
    assertEquals(1, controller.uiState.value.currentStepIndex)
    controller.previousStep()
    assertEquals(0, controller.uiState.value.currentStepIndex)

    controller.skipTour()
    assertFalse(controller.uiState.value.isVisible)
    assertTrue(controller.isGuideCompleted())

    // Subsequent session does not auto-show once completed
    val secondSessionController = GuideController(context)
    secondSessionController.startIfFirstRun()
    assertFalse(secondSessionController.uiState.value.isVisible)

    // Replay clears flag and restarts from step 0
    secondSessionController.replayTour()
    assertFalse(secondSessionController.isGuideCompleted())
    assertTrue(secondSessionController.uiState.value.isVisible)
    assertEquals(0, secondSessionController.uiState.value.currentStepIndex)

    // Advance to final step and finish
    repeat(15) { secondSessionController.nextStep() }
    assertTrue(secondSessionController.uiState.value.isLastStep)
    secondSessionController.nextStep()
    assertFalse(secondSessionController.uiState.value.isVisible)
    assertTrue(secondSessionController.isGuideCompleted())
  }

  @Test
  fun `guide steps cover all 16 verified steps and handle missing targets or bounds cleanup`() {
    clearGuidePrefs()
    assertEquals(16, NexRemoteGuideSteps.all.size)
    assertTrue(NexRemoteGuideSteps.all.first().targetKeys.isEmpty())
    assertTrue(NexRemoteGuideSteps.all.last().targetKeys.isEmpty())
    assertEquals(
      listOf(GuideTargets.TOUCHPAD_DOCK_BACK, GuideTargets.TOUCHPAD_DOCK_HOME),
      NexRemoteGuideSteps.all[7].targetKeys,
    )
    assertEquals(
      listOf(
        GuideTargets.TOUCHPAD_DOCK_VOL_DOWN,
        GuideTargets.TOUCHPAD_DOCK_VOL_UP,
        GuideTargets.TOUCHPAD_DOCK_MUTE,
        GuideTargets.TOUCHPAD_DOCK_PLAY_PAUSE,
      ),
      NexRemoteGuideSteps.all[8].targetKeys,
    )

    val controller = GuideController(context)
    controller.startIfFirstRun()
    controller.updateTargetBounds(GuideTargets.HOME_BT_CHIP, Rect(10f, 20f, 110f, 60f))
    assertEquals(Rect(10f, 20f, 110f, 60f), controller.targetBounds.value[GuideTargets.HOME_BT_CHIP])
    controller.unregisterTarget(GuideTargets.HOME_BT_CHIP)
    assertFalse(controller.targetBounds.value.containsKey(GuideTargets.HOME_BT_CHIP))

    controller.skipUnreachableStep(moveForward = true)
    assertEquals(1, controller.uiState.value.currentStepIndex)
    controller.skipUnreachableStep(moveForward = false)
    assertEquals(0, controller.uiState.value.currentStepIndex)
  }

  @Test
  fun `guide overlay renders steps, blocks underlying touches, and handles target and skip`() {
    clearGuidePrefs()
    val controller = GuideController(context)
    controller.startIfFirstRun()
    var underlyingClicked = false

    composeRule.setContent {
      CompositionLocalProvider(LocalGuideController provides controller) {
        NexRemoteTheme {
          Box(modifier = Modifier.fillMaxSize()) {
            Button(
              onClick = { underlyingClicked = true },
              modifier =
                Modifier
                  .align(Alignment.Center)
                  .guideTarget(GuideTargets.HOME_BT_CHIP)
                  .testTag("underlying_btn"),
            ) {
              Text("Behind Scrim")
            }
            GuideOverlay(controller = controller, navController = null)
          }
        }
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("guide_tooltip_card").assertIsDisplayed()
    composeRule.onNodeWithText("1/16").assertIsDisplayed()
    composeRule.onNodeWithTag("guide_back_button").assertIsNotEnabled()

    // Scrim blocks clicks to underlying composables
    composeRule.onNodeWithTag("underlying_btn").performClick()
    composeRule.waitForIdle()
    assertFalse(underlyingClicked)

    // Advance to step 2 (target exists on screen)
    composeRule.onNodeWithTag("guide_next_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("2/16").assertIsDisplayed()

    // Skip dismisses and marks guide completed
    composeRule.onNodeWithTag("guide_skip_button").performClick()
    composeRule.waitForIdle()
    assertFalse(controller.uiState.value.isVisible)
    assertTrue(controller.isGuideCompleted())
  }

  @Test
  fun `tutorial screen displays replay guide button and invokes callback`() {
    var replayed = false
    composeRule.setContent {
      NexRemoteTheme {
        TutorialScreen(
          onBackClick = {},
          onReplayGuideClick = { replayed = true },
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tutorial_replay_guide_button").assertIsDisplayed().performClick()
    assertTrue(replayed)
  }
}
