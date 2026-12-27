package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelProcess
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.ChatProcessState
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.ChatIcons
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.relativeSessionTime
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val PROCESS_REFRESH_MS = 5_000L

/** Background commands of this chat, to watch. The Gateway sends no event for them, so this asks while it is in view. */
@Composable
internal fun ChatProcessesPanel(
  processes: ChatPanelLoad<List<ChatPanelProcess>>,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
) {
  LaunchedEffect(target) {
    while (isActive) {
      processes.read { gateway.processes(target) }
      delay(PROCESS_REFRESH_MS)
    }
  }
  var expanded by remember { mutableStateOf<String?>(null) }
  val rows = processes.value.orEmpty()
  LazyColumn(
    modifier = Modifier.fillMaxWidth().testTag("chat-processes"),
    contentPadding = PaddingValues(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    if (processes.failed) {
      item("failed") { ChatPanelNote(nativeString("Couldn’t load processes. Trying again…")) }
    } else if (rows.isEmpty()) {
      item("empty") { ChatPanelNote(if (processes.value == null) nativeString("Loading processes…") else nativeString("No background processes in this chat.")) }
    }
    items(rows, key = { it.instanceId }) { process ->
      val open = expanded == process.instanceId
      ClawGroupedCard {
        ClawGroupedRow(
          title = process.name.ifBlank { nativeString("Process") },
          titleMaxLines = if (open) Int.MAX_VALUE else 2,
          subtitle = processStatus(process),
          icon = ChatIcons.SquareTerminal,
          onClick = if (process.tail.isBlank()) null else ({ expanded = process.instanceId.takeUnless { open } }),
        )
        if (open && process.tail.isNotBlank()) {
          Text(process.tail.trimEnd(), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), style = ClawTheme.type.mono, color = ClawTheme.colors.text)
        }
      }
    }
  }
}

@Composable
private fun processStatus(process: ChatPanelProcess): String {
  val label =
    when (process.state) {
      ChatProcessState.Running -> nativeString("Running")
      ChatProcessState.Completed -> nativeString("Completed")
      ChatProcessState.Failed -> process.exitCode?.let { nativeString("Failed with code \$code", it) } ?: nativeString("Failed")
      ChatProcessState.Stopped -> nativeString("Stopped")
    }
  return nativeString("\$title · \$time", label, relativeSessionTime(process.endedAtMs ?: process.startedAtMs))
}
