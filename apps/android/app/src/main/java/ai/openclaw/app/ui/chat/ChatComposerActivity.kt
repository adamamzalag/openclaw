package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Compact panes have no pill strip, so live capture and queue state sit under the draft. */
@Composable
internal fun ChatComposerActivity(
  activity: ChatComposerActivityState,
  modifier: Modifier = Modifier,
) {
  val dictationLabel = chatDictationLabel(activity.dictation)
  if (dictationLabel == null && !activity.preparingAttachments && !activity.queuingMessage) return
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (dictationLabel != null) {
      ChatComposerActivityRow(dictationLabel, listening = activity.dictation is ChatDictationState.Listening)
      if (activity.partialTranscript.isNotEmpty()) {
        Text(
          text = activity.partialTranscript,
          style = ClawTheme.type.caption,
          color = ClawTheme.colors.textMuted,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    if (activity.preparingAttachments) ChatComposerActivityRow(nativeString("Preparing attachments…"))
    if (activity.queuingMessage) ChatComposerActivityRow(nativeString("Queuing message…"))
  }
}
