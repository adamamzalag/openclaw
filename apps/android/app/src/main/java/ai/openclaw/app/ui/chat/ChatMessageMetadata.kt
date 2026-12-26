package ai.openclaw.app.ui.chat

import ai.openclaw.app.R
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.isTranscriptOnlyOpenClawAssistant
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.relativeSessionTime
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

/** A bubble describes its own recorded call, never the latest session/run snapshot. */
internal fun chatMessageMetadata(message: ChatMessage): List<Pair<String, String>> {
  if (message.role != "assistant" || message.isSyntheticDisplay || message.isTranscriptOnlyOpenClawAssistant() || message.isForwardedBoundary()) return emptyList()
  return buildList {
    fun tokens(
      label: String,
      value: Long?,
    ) {
      if (value != null && value > 0) add(label to formatCompactTokenCount(value))
    }
    tokens(nativeString("Input tokens"), message.usage?.input)
    tokens(nativeString("Output tokens"), message.usage?.output)
    tokens(nativeString("Cache read"), message.usage?.cacheRead)
    tokens(nativeString("Cache write"), message.usage?.cacheWrite)
    message.cost?.total?.takeIf { it.isFinite() && it > 0 }?.let {
      add(nativeString("Est. cost") to formatContextEstimatedCost(it))
    }
    message.model?.takeIf { it.isNotBlank() && it != "gateway-injected" && it != "delivery-mirror" }?.let {
      add(nativeString("Model") to it.substringAfterLast('/'))
    }
    // chat.history has no message-bound context limit. The current session limit
    // may belong to a different model/run and cannot describe an earlier call.
  }
}

internal fun hasChatMessageInfo(
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
): Boolean = timestampMs != null || metadata.isNotEmpty()

@Composable
internal fun ChatMessageTimestamp(
  timestampMs: Long,
  metadata: List<Pair<String, String>>,
  modifier: Modifier = Modifier,
  relative: Boolean = false,
  alwaysInteractive: Boolean = false,
) {
  val launchSheet = rememberChatSheetLauncher()
  val locale = LocalConfiguration.current.locales[0]
  var expanded by remember(timestampMs, metadata) { mutableStateOf(false) }
  val date = Date(timestampMs)
  val label = if (relative) relativeSessionTime(timestampMs) else DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(date)
  val absolute = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.LONG, locale).format(date)
  val interactive = alwaysInteractive || metadata.isNotEmpty()
  Box(modifier) {
    Box(
      contentAlignment = Alignment.CenterStart,
      modifier =
        if (!interactive) {
          Modifier.semantics { contentDescription = absolute }
        } else {
          Modifier
            .sizeIn(minWidth = ClawTheme.spacing.touchTarget, minHeight = ClawTheme.spacing.touchTarget)
            .clickable(role = Role.Button, onClickLabel = nativeString("Message information")) { launchSheet { expanded = !expanded } }
            .semantics {
              contentDescription = nativeString("Message information for \$timestamp", absolute)
              stateDescription = if (expanded) nativeString("Expanded") else nativeString("Collapsed")
            }
        },
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val style =
          ClawTheme.type.caption
            .copy(lineHeight = 14.sp, fontWeight = FontWeight.Normal)
            .tabularNumerals()
        val tint = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas)
        Text(text = label, modifier = Modifier.weight(1f, fill = false), style = style, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (interactive) Text(stringResource(R.string.chat_message_info_cue), style = style, color = tint)
      }
    }
    if (expanded && interactive) ChatMessageInfoSheet(timestampMs, metadata) { expanded = false }
  }
}

@Composable
internal fun ChatMessageInfoSheet(
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
  onDismiss: () -> Unit,
) {
  val locale = LocalConfiguration.current.locales[0]
  val absolute = timestampMs?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.LONG, locale).format(Date(it)) }
  key(LocalDensity.current) {
    ClawSheetContainer(
      controller = rememberOpenChatSheet(onDismiss),
      title = nativeString("Message information"),
      subtitle = absolute,
      doneLabel = nativeString("Done"),
    ) {
      Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metadata.forEach { (name, value) ->
          Text(nativeString("\$label: \$value", name, value), style = ClawTheme.type.body, color = ClawTheme.colors.text)
        }
      }
    }
  }
}
