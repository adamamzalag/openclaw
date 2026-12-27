package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelPortal
import ai.openclaw.app.chat.ChatPanelResearch
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** The pages this Gateway publishes, to look at. Opening one needs its access token, which stays with the web app. */
@Composable
internal fun ChatPortalsPanel(
  portals: ChatPanelLoad<List<ChatPanelPortal>>,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
) {
  GatewayList(
    load = portals,
    target = target,
    tag = "chat-portals",
    loadingText = nativeString("Loading portals…"),
    failedText = nativeString("Couldn’t load portals. Check your connection, then try again."),
    emptyText = nativeString("Your Gateway has no open portals."),
    note = nativeString("Portals are shared by your whole Gateway. Open them from the web app."),
    itemKey = ChatPanelPortal::id,
    fetch = { gateway.portals(target) },
  ) { portal ->
    ClawGroupedRow(
      title = portal.title,
      titleMaxLines = 2,
      subtitle = listOfNotNull(portal.description, portal.address).joinToString("\n").ifEmpty { null },
      icon = chatPanelIcon(ChatPanelId.Portal),
    )
  }
}

/** This chat's research, to follow. The Deep research plugin's own page starts, stops and reads it in full. */
@Composable
internal fun ChatResearchPanel(
  research: ChatPanelLoad<List<ChatPanelResearch>>,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
) {
  GatewayList(
    load = research,
    target = target,
    tag = "chat-research",
    loadingText = nativeString("Loading research…"),
    failedText = nativeString("Couldn’t load research. Check your connection, then try again."),
    emptyText = nativeString("No research in this chat yet."),
    note = nativeString("Open this chat in the web app to read full reports."),
    itemKey = ChatPanelResearch::jobId,
    fetch = { gateway.research(target) },
  ) { job ->
    ClawGroupedRow(
      title = job.title,
      titleMaxLines = 3,
      subtitle = listOfNotNull(researchState(job.state), job.summary).joinToString(" · "),
      icon = chatPanelIcon(ChatPanelId.DeepResearch),
    )
  }
}

@Composable
private fun researchState(state: String): String =
  when (state) {
    "queued", "submitting" -> nativeString("Queued")
    "running" -> nativeString("Running")
    "paused" -> nativeString("Paused")
    "completed" -> nativeString("Completed")
    "partial" -> nativeString("Partly completed")
    "cancelled" -> nativeString("Cancelled")
    "failed" -> nativeString("Failed")
    else -> nativeString("Unknown")
  }

@Composable
private fun <T> GatewayList(
  load: ChatPanelLoad<List<T>>,
  target: ChatPanelTarget,
  tag: String,
  loadingText: String,
  failedText: String,
  emptyText: String,
  note: String,
  itemKey: (T) -> String,
  fetch: suspend () -> List<T>,
  row: @Composable (T) -> Unit,
) {
  var attempt by remember { mutableIntStateOf(0) }
  LaunchedEffect(target, attempt) { load.read(fetch) }
  val rows = load.value.orEmpty()
  LazyColumn(
    modifier = Modifier.fillMaxWidth().testTag(tag),
    contentPadding = PaddingValues(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    if (load.failed) {
      item("failed") {
        ChatPanelNote(failedText)
        ClawSecondaryButton(nativeString("Try again"), { attempt += 1 }, Modifier.fillMaxWidth(), enabled = !load.loading)
      }
    } else if (rows.isEmpty()) {
      item("empty") { ChatPanelNote(if (load.value == null) loadingText else emptyText) }
    }
    items(rows, key = { "row:${itemKey(it)}" }) { entry -> ClawGroupedCard { row(entry) } }
    if (rows.isNotEmpty()) item("note") { ChatPanelNote(note) }
  }
}
