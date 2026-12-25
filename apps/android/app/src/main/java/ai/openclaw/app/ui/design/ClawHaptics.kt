package ai.openclaw.app.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

@Stable
internal class ClawHaptics(
  private val feedback: HapticFeedback,
) {
  fun commit() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)

  fun select() = feedback.performHapticFeedback(HapticFeedbackType.ContextClick)
}

@Composable
internal fun rememberClawHaptics(): ClawHaptics {
  val feedback = LocalHapticFeedback.current
  return remember(feedback) { ClawHaptics(feedback) }
}
