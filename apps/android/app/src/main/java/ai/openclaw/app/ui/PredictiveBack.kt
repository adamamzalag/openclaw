package ai.openclaw.app.ui

import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawTheme
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val PREDICTIVE_BACK_SHRINK = 0.08f

@Stable
internal class PredictiveBackPreview {
  var progress by mutableFloatStateOf(0f)
    private set
  var fromLeftEdge by mutableStateOf(true)
    private set

  val scale: Float
    get() = 1f - PREDICTIVE_BACK_SHRINK * progress

  fun update(event: BackEventCompat) {
    progress = event.progress.coerceIn(0f, 1f)
    fromLeftEdge = event.swipeEdge != BackEventCompat.EDGE_RIGHT
  }

  suspend fun settle(animationsEnabled: Boolean) {
    if (progress == 0f) return
    animate(progress, 0f, animationSpec = ClawMotion.spec(ClawMotion.ExpandDurationMs, animationsEnabled)) { value, _ -> progress = value }
  }
}

@Composable
internal fun rememberPredictiveBackPreview(
  enabled: Boolean,
  onBack: () -> Unit,
): PredictiveBackPreview {
  val preview = remember { PredictiveBackPreview() }
  val scope = rememberCoroutineScope()
  val animationsEnabled by rememberUpdatedState(rememberSystemAnimationsEnabled())
  val currentOnBack by rememberUpdatedState(onBack)
  PredictiveBackHandler(enabled = enabled) { events ->
    try {
      events.collect { event -> if (animationsEnabled) preview.update(event) }
      currentOnBack()
    } finally {
      scope.launch { preview.settle(animationsEnabled) }
    }
  }
  return preview
}

@Composable
internal fun Modifier.predictiveBackPreview(preview: PredictiveBackPreview): Modifier {
  val shape = RoundedCornerShape(ClawTheme.radii.sheetV3)
  return graphicsLayer {
    val moving = preview.progress > 0f
    scaleX = preview.scale
    scaleY = preview.scale
    translationX = (if (preview.fromLeftEdge) 8.dp else (-8).dp).toPx() * preview.progress
    transformOrigin = TransformOrigin.Center
    this.shape = shape
    clip = moving
  }
}
