package com.example.nexremote.presentation.guide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import com.example.nexremote.presentation.navigation.NexRemoteRoute
import com.example.nexremote.presentation.theme.HairlineBorder
import com.example.nexremote.presentation.theme.NexSpacing
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun GuideOverlay(
  controller: GuideController,
  navController: NavHostController?,
  modifier: Modifier = Modifier,
) {
  val state by controller.uiState.collectAsStateWithLifecycle()
  val targetBounds by controller.targetBounds.collectAsStateWithLifecycle()

  // Return cleanly to Home when Skip/Finish was tapped from another screen
  LaunchedEffect(state.returnHomeToken) {
    if (state.returnHomeToken == 0L || navController == null) return@LaunchedEffect
    runCatching {
      val current = navController.currentBackStackEntry?.destination
      if (current?.hasRoute(NexRemoteRoute.Home::class) != true) {
        navController.navigate(NexRemoteRoute.Home) {
          popUpTo(navController.graph.findStartDestination().id) { saveState = true }
          launchSingleTop = true
          restoreState = true
        }
      }
    }
  }

  if (!state.isVisible) return

  val step = state.currentStep ?: return
  var resolvedTargetRect by remember(step.number) { mutableStateOf<Rect?>(null) }
  var isStepReady by remember(step.number) { mutableStateOf(step.targetKeys.isEmpty()) }

  // Navigate to required route (if any) and wait up to 1.5s for target bounds
  LaunchedEffect(state.isVisible, step.number) {
    isStepReady = false
    resolvedTargetRect = null

    val requiredRoute = step.route
    if (requiredRoute != null && navController != null) {
      val alreadyOnRoute =
        runCatching {
          navController.currentBackStackEntry?.destination?.hasRoute(requiredRoute::class) == true
        }.getOrDefault(false)

      if (!alreadyOnRoute) {
        val navSucceeded =
          runCatching {
            when (requiredRoute) {
              NexRemoteRoute.Home,
              NexRemoteRoute.Remote,
              NexRemoteRoute.Devices,
              NexRemoteRoute.Settings -> {
                navController.navigate(requiredRoute) {
                  popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                  launchSingleTop = true
                  restoreState = true
                }
              }
              else -> {
                navController.navigate(requiredRoute) {
                  launchSingleTop = true
                }
              }
            }
            true
          }.getOrDefault(false)

        if (!navSucceeded) {
          controller.skipUnreachableStep(moveForward = state.lastMoveForward)
          return@LaunchedEffect
        }

        // Allow Compose navigation to settle onto the target route
        val reached =
          withTimeoutOrNull(1500L) {
            while (true) {
              val match =
                runCatching {
                  navController.currentBackStackEntry?.destination?.hasRoute(requiredRoute::class) == true
                }.getOrDefault(false)
              if (match) break
              delay(32L)
            }
            true
          } ?: false

        if (!reached) {
          controller.skipUnreachableStep(moveForward = state.lastMoveForward)
          return@LaunchedEffect
        }
      }
    }

    if (step.targetKeys.isEmpty()) {
      resolvedTargetRect = null
      isStepReady = true
      return@LaunchedEffect
    }

    // Wait up to 1.5s for target(s) to measure and appear on screen
    val matchedBounds =
      withTimeoutOrNull(1500L) {
        controller.targetBounds
          .first { map ->
            val rects = step.targetKeys.mapNotNull { key -> map[key] }
            rects.size == step.targetKeys.size && rects.all { it.width > 0f && it.height > 0f }
          }
      }

    resolvedTargetRect =
      if (matchedBounds != null) {
        unionRect(step.targetKeys.mapNotNull { matchedBounds[it] })
      } else {
        // Fallback: if partial group bounds exist use them, otherwise centered without cutout
        val partial = step.targetKeys.mapNotNull { controller.targetBounds.value[it] }
        unionRect(partial)
      }
    isStepReady = true
  }

  // Keep cutout synchronized if the layout shifts after appearing
  val liveRect =
    remember(targetBounds, step.targetKeys, isStepReady) {
      if (!isStepReady || step.targetKeys.isEmpty()) {
        null
      } else {
        val rects = step.targetKeys.mapNotNull { targetBounds[it] }
        if (rects.isNotEmpty()) unionRect(rects) else resolvedTargetRect
      }
    }

  BackHandler(enabled = state.isVisible) {
    controller.previousStep()
  }

  GuideOverlayContent(
    state = state,
    step = step,
    isStepReady = isStepReady,
    targetRectInRoot = liveRect ?: resolvedTargetRect,
    onSkip = { controller.skipTour() },
    onBack = { controller.previousStep() },
    onNext = { controller.nextStep() },
    modifier = modifier,
  )
}

@Composable
private fun GuideOverlayContent(
  state: GuideUiState,
  step: GuideStep,
  isStepReady: Boolean,
  targetRectInRoot: Rect?,
  onSkip: () -> Unit,
  onBack: () -> Unit,
  onNext: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val primaryColor = MaterialTheme.colorScheme.primary
  var overlayOriginInRoot by remember { mutableStateOf(Offset.Zero) }

  val cutoutPaddingPx = with(density) { 8.dp.toPx() }
  val cutoutCornerPx = with(density) { 16.dp.toPx() }
  val outlineStrokePx = with(density) { 2.5.dp.toPx() }
  val glowStrokePx = with(density) { 7.dp.toPx() }

  val infiniteTransition = rememberInfiniteTransition(label = "guide_cutout_pulse")
  val pulseProgress by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "pulse",
    )

  val localTargetRect =
    remember(targetRectInRoot, overlayOriginInRoot) {
      targetRectInRoot?.let { r ->
        Rect(
          left = r.left - overlayOriginInRoot.x - cutoutPaddingPx,
          top = r.top - overlayOriginInRoot.y - cutoutPaddingPx,
          right = r.right - overlayOriginInRoot.x + cutoutPaddingPx,
          bottom = r.bottom - overlayOriginInRoot.y + cutoutPaddingPx,
        )
      }
    }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .onGloballyPositioned { overlayOriginInRoot = it.positionInRoot() }
        .testTag("guide_overlay_root"),
  ) {
    val containerWidthPx = with(density) { maxWidth.toPx() }
    val containerHeightPx = with(density) { maxHeight.toPx() }
    val safeTopPx = WindowInsets.safeDrawing.getTop(density).toFloat() + with(density) { 12.dp.toPx() }
    val safeBottomPx =
      containerHeightPx -
        WindowInsets.safeDrawing.getBottom(density).toFloat() -
        with(density) { 12.dp.toPx() }

    val clampedTargetRect =
      localTargetRect?.let { raw ->
        Rect(
          left = raw.left.coerceIn(4f, containerWidthPx - 4f),
          top = raw.top.coerceIn(4f, containerHeightPx - 4f),
          right = raw.right.coerceIn(4f, containerWidthPx - 4f),
          bottom = raw.bottom.coerceIn(4f, containerHeightPx - 4f),
        ).takeIf { it.width > 4f && it.height > 4f }
      }

    val animatedRect by
      animateRectAsState(
        targetValue =
          clampedTargetRect
            ?: Rect(
              left = containerWidthPx / 2f,
              top = containerHeightPx / 2f,
              right = containerWidthPx / 2f,
              bottom = containerHeightPx / 2f,
            ),
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.85f),
        label = "guide_cutout_rect",
      )

    // Scrim layer: blocks ALL pointer events from reaching screens underneath
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .semantics {}
          .pointerInput(Unit) {
            awaitPointerEventScope {
              while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
              }
            }
          }
          .testTag("guide_scrim_blocker"),
    ) {
      Canvas(
        modifier =
          Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
      ) {
        drawRect(color = Color.Black.copy(alpha = 0.76f))

        if (clampedTargetRect != null && animatedRect.width > 4f && animatedRect.height > 4f) {
          val corner = CornerRadius(cutoutCornerPx, cutoutCornerPx)
          val topLeft = Offset(animatedRect.left, animatedRect.top)
          val rectSize = Size(animatedRect.width, animatedRect.height)

          drawRoundRect(
            color = Color.Transparent,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = corner,
            blendMode = BlendMode.Clear,
          )

          val glowAlpha = 0.22f + (0.28f * pulseProgress)
          val crispAlpha = 0.75f + (0.25f * pulseProgress)

          drawRoundRect(
            color = primaryColor.copy(alpha = glowAlpha),
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = corner,
            style = Stroke(width = glowStrokePx + (4f * pulseProgress)),
          )
          drawRoundRect(
            color = primaryColor.copy(alpha = crispAlpha),
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = corner,
            style = Stroke(width = outlineStrokePx),
          )
        }
      }
    }

    // Measure tooltip height to choose optimal placement above, below, or centered
    var cardHeightPx by remember { mutableIntStateOf(with(density) { 210.dp.roundToPx() }) }
    val gapPx = with(density) { 14.dp.toPx() }
    val horizontalMarginPx = with(density) { 16.dp.toPx() }

    val targetTopY =
      remember(clampedTargetRect, cardHeightPx, containerHeightPx, safeTopPx, safeBottomPx) {
        val availableHeight = (safeBottomPx - safeTopPx).coerceAtLeast(1f)
        val measuredCardH = cardHeightPx.toFloat().coerceAtMost(availableHeight)
        val centerY = safeTopPx + (availableHeight - measuredCardH) / 2f

        if (clampedTargetRect == null) {
          centerY
        } else {
          val spaceAbove = clampedTargetRect.top - safeTopPx
          val spaceBelow = safeBottomPx - clampedTargetRect.bottom
          val fitsBelow = spaceBelow >= measuredCardH + gapPx
          val fitsAbove = spaceAbove >= measuredCardH + gapPx

          val rawY =
            when {
              fitsBelow && (spaceBelow >= spaceAbove || !fitsAbove) ->
                clampedTargetRect.bottom + gapPx
              fitsAbove ->
                clampedTargetRect.top - gapPx - measuredCardH
              // Tall targets (like touchpad surface / scroll strip): place cleanly inside safe center
              else -> centerY
            }
          rawY.coerceIn(safeTopPx, max(safeTopPx, safeBottomPx - measuredCardH))
        }
      }

    var cardVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { cardVisible = true }

    AnimatedVisibility(
      visible = isStepReady && cardVisible,
      enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 12 },
      exit = fadeOut(tween(150)),
      modifier =
        Modifier
          .align(Alignment.TopCenter)
          .padding(horizontal = NexSpacing.lg)
          .offset { IntOffset(x = 0, y = targetTopY.roundToInt()) }
          .widthIn(max = 380.dp)
          .fillMaxWidth()
          .onSizeChanged { size ->
            if (size.height > 0 && size.height != cardHeightPx) {
              cardHeightPx = size.height
            }
          },
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 8.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("guide_tooltip_card"),
      ) {
        AnimatedContent(
          targetState = step,
          transitionSpec = {
            val dir = if (targetState.number >= initialState.number) 1 else -1
            (fadeIn(tween(200)) + slideInVertically(tween(200)) { dir * it / 10 })
              .togetherWith(fadeOut(tween(140)) + slideOutVertically(tween(140)) { -dir * it / 12 })
          },
          label = "guide_step_content",
        ) { activeStep ->
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
              ) {
                Box(
                  modifier =
                    Modifier
                      .size(8.dp)
                      .clip(CircleShape)
                      .background(primaryColor),
                )
                Text(
                  text = activeStep.title,
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.testTag("guide_step_title"),
                )
              }

              Surface(
                shape = RoundedCornerShape(999.dp),
                color = primaryColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
              ) {
                Text(
                  text = "${state.currentStepIndex + 1}/${state.totalSteps}",
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = primaryColor,
                  modifier =
                    Modifier
                      .padding(horizontal = 10.dp, vertical = 4.dp)
                      .testTag("guide_step_counter"),
                )
              }
            }

            Text(
              text = activeStep.message,
              style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
              color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
              modifier = Modifier.testTag("guide_step_message"),
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              TextButton(
                onClick = onSkip,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("guide_skip_button"),
              ) {
                Text(
                  text = "Skip",
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }

              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                OutlinedButton(
                  onClick = onBack,
                  enabled = !state.isFirstStep,
                  border =
                    BorderStroke(
                      1.dp,
                      if (state.isFirstStep) HairlineBorder.copy(alpha = 0.35f) else HairlineBorder,
                    ),
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("guide_back_button"),
                ) {
                  Text("Back")
                }

                Button(
                  onClick = onNext,
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = primaryColor,
                      contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                  contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("guide_next_button"),
                ) {
                  Text(if (state.isLastStep) "Finish" else "Next")
                }
              }
            }
          }
        }
      }
    }
  }
}

private fun unionRect(rects: List<Rect>): Rect? {
  if (rects.isEmpty()) return null
  var left = Float.POSITIVE_INFINITY
  var top = Float.POSITIVE_INFINITY
  var right = Float.NEGATIVE_INFINITY
  var bottom = Float.NEGATIVE_INFINITY
  rects.forEach { rect ->
    left = min(left, rect.left)
    top = min(top, rect.top)
    right = max(right, rect.right)
    bottom = max(bottom, rect.bottom)
  }
  return if (left < right && top < bottom) Rect(left, top, right, bottom) else null
}
