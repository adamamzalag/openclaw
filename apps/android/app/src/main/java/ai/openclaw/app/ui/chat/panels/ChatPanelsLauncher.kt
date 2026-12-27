package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Lists only panels that open: [choices] has already left out everything this Gateway or person cannot use. */
@Composable
internal fun ChatPanelsLauncher(
  choices: ChatPanelChoices,
  connected: Boolean,
  onOpen: (ChatPanelId) -> Unit,
) {
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .testTag("chat-panels-launcher")
        .verticalScroll(rememberScrollState())
        .padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
  ) {
    if (choices.all.isEmpty()) {
      ChatPanelNote(if (connected) nativeString("No panels are available for this chat.") else nativeString("Offline. Reconnect to your Gateway to open panels."))
    }
    PanelGroup(nativeString("Quick access"), choices.quick, onOpen)
    PanelGroup(nativeString("Explore panels"), choices.explore, onOpen)
  }
}

@Composable
private fun PanelGroup(
  header: String,
  panels: List<ChatPanelId>,
  onOpen: (ChatPanelId) -> Unit,
) {
  if (panels.isEmpty()) return
  ClawGroupedCard(header = header) {
    panels.forEach { panel -> ClawGroupedRow(title = chatPanelLabel(panel), icon = chatPanelIcon(panel), onClick = { onOpen(panel) }) }
  }
}
