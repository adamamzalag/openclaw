package ai.openclaw.app.ui.design

import ai.openclaw.app.ui.rememberSystemAnimationsEnabled
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds

internal object ClawMotion {
  const val DrawerDurationMs = 320
  const val SheetDurationMs = 320
  const val ExpandDurationMs = 240
  val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

  fun <T> spec(
    durationMs: Int,
    animationsEnabled: Boolean,
  ): FiniteAnimationSpec<T> = if (animationsEnabled) tween(durationMs, easing = StandardEasing) else snap()

  fun <T> itemSpec(animationsEnabled: Boolean): FiniteAnimationSpec<T>? = if (animationsEnabled) spec(ExpandDurationMs, true) else null

  fun expandEnter(animationsEnabled: Boolean): EnterTransition =
    if (animationsEnabled) {
      expandVertically(spec(ExpandDurationMs, true), expandFrom = Alignment.Top, clip = false) + fadeIn(spec(ExpandDurationMs, true))
    } else {
      EnterTransition.None
    }

  fun expandExit(animationsEnabled: Boolean): ExitTransition =
    if (animationsEnabled) {
      shrinkVertically(spec(ExpandDurationMs, true), shrinkTowards = Alignment.Top, clip = false) + fadeOut(spec(ExpandDurationMs, true))
    } else {
      ExitTransition.None
    }

  fun revealEnter(animationsEnabled: Boolean): EnterTransition = if (animationsEnabled) fadeIn(spec(ExpandDurationMs, true)) else EnterTransition.None
}

@Composable
internal fun <T> rememberClawMotionSpec(durationMs: Int): FiniteAnimationSpec<T> {
  val animationsEnabled = rememberSystemAnimationsEnabled()
  return remember(durationMs, animationsEnabled) { ClawMotion.spec(durationMs, animationsEnabled) }
}

@Composable
internal fun ClawExpandable(
  expanded: Boolean,
  animationsEnabled: Boolean,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val transition = updateTransition(expanded)
  transition.AnimatedVisibility(
    visible = { it },
    modifier = if (transition.isRunning) modifier.clipToBounds() else modifier,
    enter = ClawMotion.expandEnter(animationsEnabled),
    exit = ClawMotion.expandExit(animationsEnabled),
  ) {
    Column { content() }
  }
}

@Composable
internal fun ClawReveal(
  visible: Boolean,
  animationsEnabled: Boolean,
  content: @Composable () -> Unit,
) {
  AnimatedVisibility(
    visible = visible,
    enter = ClawMotion.revealEnter(animationsEnabled),
    exit = ExitTransition.None,
  ) {
    content()
  }
}
