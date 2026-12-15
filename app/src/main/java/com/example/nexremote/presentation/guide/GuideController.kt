package com.example.nexremote.presentation.guide

import android.content.Context
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Singleton
class GuideController @Inject constructor(
  @ApplicationContext context: Context,
) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _uiState = MutableStateFlow(GuideUiState())
  val uiState: StateFlow<GuideUiState> = _uiState.asStateFlow()

  private val _targetBounds = MutableStateFlow<Map<String, Rect>>(emptyMap())
  val targetBounds: StateFlow<Map<String, Rect>> = _targetBounds.asStateFlow()

  @Volatile private var autoStartedThisSession = false

  fun isGuideCompleted(): Boolean = prefs.getBoolean(KEY_GUIDE_COMPLETED, false)

  fun startIfFirstRun() {
    if (autoStartedThisSession || isGuideCompleted() || _uiState.value.isVisible) {
      return
    }
    autoStartedThisSession = true
    _uiState.update {
      it.copy(
        isVisible = true,
        currentStepIndex = 0,
        lastMoveForward = true,
      )
    }
  }

  fun replayTour() {
    prefs.edit().putBoolean(KEY_GUIDE_COMPLETED, false).apply()
    autoStartedThisSession = true
    _uiState.update {
      it.copy(
        isVisible = true,
        currentStepIndex = 0,
        lastMoveForward = true,
      )
    }
  }

  fun nextStep() {
    val state = _uiState.value
    if (!state.isVisible) return
    if (state.isLastStep) {
      finishTour()
    } else {
      _uiState.update {
        it.copy(
          currentStepIndex = (state.currentStepIndex + 1).coerceAtMost(state.totalSteps - 1),
          lastMoveForward = true,
        )
      }
    }
  }

  fun previousStep() {
    val state = _uiState.value
    if (!state.isVisible || state.isFirstStep) return
    _uiState.update {
      it.copy(
        currentStepIndex = (state.currentStepIndex - 1).coerceAtLeast(0),
        lastMoveForward = false,
      )
    }
  }

  fun skipTour() {
    prefs.edit().putBoolean(KEY_GUIDE_COMPLETED, true).apply()
    autoStartedThisSession = true
    _uiState.update {
      it.copy(
        isVisible = false,
        currentStepIndex = 0,
        returnHomeToken = it.returnHomeToken + 1L,
      )
    }
  }

  fun finishTour() {
    prefs.edit().putBoolean(KEY_GUIDE_COMPLETED, true).apply()
    autoStartedThisSession = true
    _uiState.update {
      it.copy(
        isVisible = false,
        currentStepIndex = 0,
        returnHomeToken = it.returnHomeToken + 1L,
      )
    }
  }

  fun skipUnreachableStep(moveForward: Boolean) {
    val state = _uiState.value
    if (!state.isVisible) return
    if (moveForward) {
      if (state.isLastStep) {
        finishTour()
      } else {
        _uiState.update {
          it.copy(
            currentStepIndex = (state.currentStepIndex + 1).coerceAtMost(state.totalSteps - 1),
            lastMoveForward = true,
          )
        }
      }
    } else {
      if (state.isFirstStep) {
        // Stay on step 0 safely if already at the start
        return
      } else {
        _uiState.update {
          it.copy(
            currentStepIndex = (state.currentStepIndex - 1).coerceAtLeast(0),
            lastMoveForward = false,
          )
        }
      }
    }
  }

  fun updateTargetBounds(key: String, rect: Rect) {
    if (rect.width <= 0f || rect.height <= 0f) {
      unregisterTarget(key)
      return
    }
    val existing = _targetBounds.value[key]
    if (existing == rect) return
    _targetBounds.update { current -> current + (key to rect) }
  }

  fun unregisterTarget(key: String) {
    if (!_targetBounds.value.containsKey(key)) return
    _targetBounds.update { current -> current - key }
  }

  companion object {
    const val PREFS_NAME = "nexremote_guide"
    const val KEY_GUIDE_COMPLETED = "guide_completed"
  }
}

val LocalGuideController = staticCompositionLocalOf<GuideController?> { null }

fun Modifier.guideTarget(key: String): Modifier = composed {
  val controller = LocalGuideController.current ?: return@composed this
  DisposableEffect(controller, key) {
    onDispose {
      controller.unregisterTarget(key)
    }
  }
  this.onGloballyPositioned { coordinates ->
    if (coordinates.isAttached) {
      val bounds = coordinates.boundsInRoot()
      if (bounds.width > 0f && bounds.height > 0f) {
        controller.updateTargetBounds(key, bounds)
      } else {
        controller.unregisterTarget(key)
      }
    } else {
      controller.unregisterTarget(key)
    }
  }
}
