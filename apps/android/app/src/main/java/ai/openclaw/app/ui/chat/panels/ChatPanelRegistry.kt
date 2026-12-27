package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD

/** Everything that decides which panels work right now. All of it comes from the live connection and the open chat. */
internal data class ChatPanelAccess(
  val connected: Boolean = false,
  /** Methods this Gateway advertised for this connection. */
  val methods: Set<String> = emptySet(),
  val canRead: Boolean = false,
  val canWrite: Boolean = false,
  val canAdmin: Boolean = false,
  /** The Gateway's own pages can be shown here: there is a page, and no pinned certificate forbids it. */
  val webPages: Boolean = false,
  val browserPage: Boolean = false,
  /** The agent has a browser tab in this chat. */
  val browserTab: Boolean = false,
  val dashboardPage: Boolean = false,
  val workspaceReadBlocked: Boolean = false,
) {
  private fun has(vararg names: String): Boolean = names.all { it in methods }

  private val reads: Boolean get() = connected && canRead

  val details: Boolean get() = reads && has("sessions.describe")
  val sessionFiles: Boolean get() = reads && !workspaceReadBlocked && has("sessions.files.list", "sessions.files.get")
  val agentFiles: Boolean get() = reads && !workspaceReadBlocked && has("agents.workspace.list", "agents.workspace.get")
  val changes: Boolean get() = reads && !workspaceReadBlocked && has("sessions.diff")
  val pullRequests: Boolean get() = reads && has(SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD)
  val outputs: Boolean get() = reads && has("artifacts.list")
  val resetSideChat: Boolean get() = connected && canWrite && has("sessions.companion.reset")

  /** Side chat is the Gateway's stored one, not the one-off "Side answer" of a transcript. */
  fun allows(panel: ChatPanelId): Boolean =
    reads &&
      when (panel) {
        ChatPanelId.SideChat -> has("sessions.companion.state", "sessions.companion.ask")
        ChatPanelId.Files -> sessionFiles || agentFiles
        ChatPanelId.Browser -> browserTab && browserPage && webPages && canAdmin
        ChatPanelId.Review -> changes
        ChatPanelId.Subagents -> has("sessions.list")
        ChatPanelId.Processes -> has("sessions.processes.list")
        ChatPanelId.Desktop -> webPages && canAdmin && has("desktop.observe")
        ChatPanelId.Dashboard -> webPages && dashboardPage && has("board.get")
        ChatPanelId.Terminal -> webPages && canAdmin && has("terminal.open")
      }
}

private val quickPanels = listOf(ChatPanelId.SideChat, ChatPanelId.Files, ChatPanelId.Browser)

internal data class ChatPanelChoices(
  val quick: List<ChatPanelId>,
  val explore: List<ChatPanelId>,
) {
  val all: List<ChatPanelId> get() = quick + explore
}

/**
 * The panels to offer. One that would not work is left out, never shown disabled. Portal, Link reader and Deep research
 * have no Android view yet, so they have no entry here at all.
 */
internal fun resolveChatPanels(access: ChatPanelAccess): ChatPanelChoices {
  val (quick, explore) = ChatPanelId.entries.filter(access::allows).partition { it in quickPanels }
  return ChatPanelChoices(quick, explore)
}
