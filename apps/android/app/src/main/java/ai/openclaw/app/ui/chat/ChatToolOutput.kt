package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatToolActivity
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val TOOL_DETAIL_PREVIEW_LINES = 4
private const val TOOL_OUTPUT_PREVIEW_LINES = 12

/** Bounded preview of a non-command tool; clipped text opens in the selectable reader. */
@Composable
internal fun CompletedToolOutput(tool: ChatToolActivity) {
  val presentation = completedToolResultPresentation(tool)
  var detailClipped by remember(tool.detail) { mutableStateOf(false) }
  var outputClipped by remember(presentation.output) { mutableStateOf(false) }
  var readerOpen by remember { mutableStateOf(false) }
  Column(
    modifier = Modifier.padding(start = 2.dp, end = 8.dp, bottom = 4.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    tool.detail?.let { detail ->
      Text(
        text = detail,
        style = ClawTheme.type.caption,
        color = ClawTheme.colors.textMuted,
        maxLines = TOOL_DETAIL_PREVIEW_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { detailClipped = it.hasVisualOverflow },
      )
    }
    presentation.output?.let { output ->
      presentation.outputLabel?.let { label ->
        Text(
          text = label,
          style = ClawTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
          color = ClawTheme.colors.textMuted,
        )
      }
      Text(
        text = output,
        style = ClawTheme.type.caption,
        color = ClawTheme.colors.textSubtle,
        maxLines = TOOL_OUTPUT_PREVIEW_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { outputClipped = it.hasVisualOverflow },
      )
    }
    if (detailClipped || outputClipped) {
      // Chat history bounds stored tool text, so this label must not promise the tool's entire output.
      ChatMessageDisclosureButton(nativeString("Show more")) { readerOpen = true }
    }
  }
  if (readerOpen) {
    val context = LocalContext.current
    val text = listOfNotNull(tool.detail, tool.result).filter(String::isNotBlank).joinToString("\n\n")
    ChatTextReaderDialog(
      text = text,
      title = completedToolDisplayName(tool.name),
      dismissLabel = nativeString("Done"),
      onDismiss = { readerOpen = false },
      onCopy = { copyChatText(context, text) },
    )
  }
}
