package ai.openclaw.app.ui.talk

import ai.openclaw.app.ui.design.ClawDesignTheme
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview

/**
 * Opens full-screen Talk without a call, for screenshots of a debug build:
 *
 * `adb shell am start -n ai.openclaw.app.debug/androidx.compose.ui.tooling.PreviewActivity
 * --es composable ai.openclaw.app.ui.talk.TalkPreviewKt.TalkFullScreenPreview`
 */
@Preview(name = "Talk, dark", widthDp = 412, heightDp = 915)
@Composable
internal fun TalkFullScreenPreview() = TalkSample(dark = true)

@Preview(name = "Talk, light", widthDp = 412, heightDp = 915)
@Composable
internal fun TalkFullScreenLightPreview() = TalkSample(dark = false)

/** Mute and Speaker respond, so their selected states can be captured too; the rest do nothing. */
@Composable
private fun TalkSample(dark: Boolean) {
  val started by remember { mutableLongStateOf(SystemClock.elapsedRealtime() - 134_000L) }
  var muted by remember { mutableStateOf(false) }
  var speaker by remember { mutableStateOf(true) }
  ClawDesignTheme(dark = dark) {
    TalkFullScreen(
      title = "Android v3 Visual Redesign",
      started = started,
      state = if (muted) TalkState.Muted else TalkState.Speaking,
      lastWords = "The drawer and Threads changes are in. Next I will check search on the phone.",
      speaker = speaker,
      onShowChat = {},
      onMute = { muted = !muted },
      onSpeaker = { speaker = !speaker },
      onCamera = {},
      onEnd = {},
    )
  }
}
