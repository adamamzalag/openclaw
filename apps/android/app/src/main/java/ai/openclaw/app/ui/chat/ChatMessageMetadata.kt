package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.isTranscriptOnlyOpenClawAssistant
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.relativeSessionTime
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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

internal fun chatRunDurations(
  messages: List<ChatMessage>,
  activeRunId: String?,
): Map<String, Long> {
  val starts = mutableMapOf<String, Long>()
  val ends = mutableMapOf<String, Long>()
  for (message in messages) {
    val run = message.runId ?: continue
    val time = message.timestampMs?.takeIf { it >= 0 } ?: continue
    if (run == activeRunId || message.isForwardedBoundary() || message.isSyntheticDisplay) continue
    when (message.role) {
      "user" -> starts.putIfAbsent(run, time)
      "assistant" -> ends[run] = maxOf(ends[run] ?: 0L, time)
    }
  }
  return buildMap {
    for ((run, start) in starts) {
      val end = ends[run] ?: continue
      if (end > start) put(run, end - start)
    }
  }
}

/** A bubble describes its own recorded call, never the latest session/run snapshot. */
internal fun chatMessageMetadata(
  message: ChatMessage,
  durationMs: Long? = null,
): List<Pair<String, String>> {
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
    durationMs?.let {
      add(nativeString("Latency") to if (it < 1000) nativeString("\${milliseconds}ms", it) else formatLocalizedChatDurationCompact(it))
    }
    // chat.history has no message-bound context limit. The current session limit
    // may belong to a different model/run and cannot describe an earlier call.
  }
}

internal fun hasChatMessageInfo(
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
): Boolean = timestampMs != null || metadata.isNotEmpty()

internal val LocalChatInfoExpanded = staticCompositionLocalOf<MutableState<Boolean>?> { null }

@Composable
private fun absoluteTimestamp(timestampMs: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.LONG, LocalConfiguration.current.locales[0]).format(Date(timestampMs))

@Composable
internal fun ChatMessageTimestamp(
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
  modifier: Modifier = Modifier,
  relative: Boolean = false,
  alwaysInteractive: Boolean = false,
) {
  val shared = LocalChatInfoExpanded.current
  val expanded: MutableState<Boolean> = shared ?: remember(timestampMs, metadata) { mutableStateOf(false) }
  val locale = LocalConfiguration.current.locales[0]
  val label =
    when {
      timestampMs == null -> nativeString("Message info")
      relative -> relativeSessionTime(timestampMs)
      else -> DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(timestampMs))
    }
  val absolute = timestampMs?.let { absoluteTimestamp(it) }
  val interactive = alwaysInteractive || shared != null || metadata.isNotEmpty()
  val trigger =
    if (interactive) {
      Modifier
        .sizeIn(minWidth = ClawTheme.spacing.touchTarget, minHeight = ClawTheme.spacing.touchTarget)
        .clickable(role = Role.Button, onClickLabel = nativeString("Message information")) { expanded.value = !expanded.value }
        .semantics {
          contentDescription = if (absolute != null) nativeString("Message information for \$timestamp", absolute) else label
          stateDescription = if (expanded.value) nativeString("Expanded") else nativeString("Collapsed")
        }
    } else {
      Modifier.semantics { contentDescription = absolute ?: label }
    }
  Column(modifier) {
    Box(trigger, contentAlignment = Alignment.CenterStart) {
      Text(
        text = label,
        style =
          ClawTheme.type.caption
            .copy(lineHeight = 14.sp, fontWeight = FontWeight.Normal)
            .tabularNumerals(),
        color = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (shared == null && expanded.value && interactive) ChatMessageInfoRow(timestampMs, metadata)
  }
}

@Composable
internal fun ChatMessageInfoRow(
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
) {
  val tint = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas)
  val style = ClawTheme.type.caption.tabularNumerals()
  FlowRow(
    modifier = Modifier.padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    timestampMs?.let { Text(absoluteTimestamp(it), style = style, color = tint) }
    metadata.forEach { (name, value) ->
      Text(nativeString("\$label: \$value", name, value), style = style, color = tint)
    }
  }
}
