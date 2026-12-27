package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatDisplayPreferences
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionPatch
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawGroupedSwitchRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.sessionColor
import ai.openclaw.app.ui.design.sessionColorNames
import ai.openclaw.app.ui.sessionColorLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal val sessionEmojiChoices = listOf("💬", "📌", "⭐", "💡", "🚀", "🧪", "📝", "🦞")

@Composable
internal fun ChatAdvancedSheet(
  controller: ClawSheetController,
  display: ChatDisplayPreferences,
  onChange: ((ChatDisplayPreferences) -> ChatDisplayPreferences) -> Unit,
  onAppearance: (() -> Unit)?,
  forkLastCompleted: Boolean,
  onFork: (() -> Unit)?,
) {
  ClawSheetContainer(
    controller = controller,
    title = nativeString("Advanced"),
    subtitle = nativeString("Display on this device only. These switches do not change model effort."),
  ) { sheet ->
    ClawGroupedCard(Modifier.padding(horizontal = ClawTheme.spacing.sm)) {
      ClawGroupedSwitchRow(
        title = nativeString("Reasoning"),
        subtitle = nativeString("Show reasoning supplied by the Gateway"),
        icon = ClawIcons.Sparkles,
        checked = display.reasoning,
        onCheckedChange = { enabled -> sheet.update { onChange { it.copy(reasoning = enabled) } } },
      )
      ClawGroupedSwitchRow(
        title = nativeString("Tool calls"),
        icon = ClawIcons.Terminal,
        checked = display.toolCalls,
        onCheckedChange = { enabled -> sheet.update { onChange { it.copy(toolCalls = enabled) } } },
      )
      ClawGroupedSwitchRow(
        title = nativeString("Keep commentary"),
        icon = ClawIcons.SelectText,
        checked = display.keepCommentary,
        onCheckedChange = { enabled -> sheet.update { onChange { it.copy(keepCommentary = enabled) } } },
      )
      ClawGroupedSwitchRow(
        title = nativeString("Speech bubbles"),
        icon = ClawIcons.Chat,
        checked = display.speechBubbles,
        onCheckedChange = { enabled -> sheet.update { onChange { it.copy(speechBubbles = enabled) } } },
      )
    }
    if (onAppearance != null || onFork != null) {
      ClawGroupedCard(Modifier.padding(top = 12.dp).padding(horizontal = ClawTheme.spacing.sm)) {
        if (onAppearance != null) {
          ClawGroupedRow(title = nativeString("Icon & color"), icon = ClawIcons.Appearance, onClick = { sheet.update(onAppearance) })
        }
        if (onFork != null) {
          ClawGroupedRow(
            title = nativeString("Fork session"),
            subtitle = if (forkLastCompleted) nativeString("Fork from last completed message") else null,
            icon = ClawIcons.Fork,
            onClick = { sheet.finish(onFork) },
          )
        }
      }
    }
  }
}

@Composable
internal fun ChatAppearanceSheet(
  controller: ClawSheetController,
  session: ChatSessionEntry,
  onPatch: (ChatSessionPatch) -> Unit,
) {
  val patch = ChatSessionPatch(session.key, session.ownerAgentId, expectedSessionId = session.sessionId)
  ClawActionSheet(
    controller = controller,
    title = nativeString("Icon & color"),
    subtitle = nativeString("Changes the session for everyone with access."),
    groups =
      listOf(
        listOf(ClawSheetAction(nativeString("Default icon"), ClawIcons.Smile, selected = session.icon == null) { onPatch(patch.copy(clearIcon = true)) }) +
          sessionEmojiChoices.map { emoji ->
            ClawSheetAction(emoji, selected = session.icon == emoji) { onPatch(patch.copy(icon = emoji)) }
          },
        listOf(ClawSheetAction(nativeString("Default color"), ClawIcons.Appearance, selected = session.color == null) { onPatch(patch.copy(clearColor = true)) }) +
          sessionColorNames.map { color ->
            ClawSheetAction(
              label = sessionColorLabel(color),
              selected = session.color == color,
              leading = { Box(Modifier.size(20.dp).background(requireNotNull(ClawTheme.colors.sessionColor(color)), CircleShape)) },
            ) { onPatch(patch.copy(color = color)) }
          },
      ),
  )
}

@Composable
internal fun ChatReasoningBlock(text: String) {
  Column(modifier = Modifier.padding(vertical = 6.dp)) {
    Text(nativeString("Reasoning"), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
    Text(text, style = ClawTheme.type.body, color = ClawTheme.colors.textMuted)
  }
}
