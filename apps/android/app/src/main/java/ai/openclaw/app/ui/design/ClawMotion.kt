package ai.openclaw.app.ui.design

import ai.openclaw.app.ui.rememberSystemAnimationsEnabled
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

internal object ClawMotion {
  const val DrawerDurationMs = 320
  const val SheetDurationMs = 320
  const val ExpandDurationMs = 240
  val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

  fun <T> spec(
    durationMs: Int,
    animationsEnabled: Boolean,
  ): FiniteAnimationSpec<T> = if (animationsEnabled) tween(durationMs, easing = StandardEasing) else snap()
}

@Composable
internal fun <T> rememberClawMotionSpec(durationMs: Int): FiniteAnimationSpec<T> {
  val animationsEnabled = rememberSystemAnimationsEnabled()
  return remember(durationMs, animationsEnabled) { ClawMotion.spec(durationMs, animationsEnabled) }
}
