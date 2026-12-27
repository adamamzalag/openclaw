package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatWorkspaceAccess
import ai.openclaw.app.chat.PORTAL_LIST_METHOD
import ai.openclaw.app.chat.RESEARCH_LIST_METHOD
import ai.openclaw.app.chat.SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD

/** Everything that decides which panels work right now. All of it comes from the live connection and the open chat. */
internal data class ChatPanelAccess(
  val connected: Boolean = false,
  /** Changes with every new connection, also when the drop in between was too short to be seen here. */
  val connection: Long = 0L,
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
  /** Anything but a confirmed yes for this chat keeps its files and changes closed. */
  val workspace: ChatWorkspaceAccess = ChatWorkspaceAccess.Unknown,
) {
  private fun has(vararg names: String): Boolean = names.all { it in methods }

  private val reads: Boolean get() = connected && canRead
  private val workspaceAllowed: Boolean get() = reads && workspace == ChatWorkspaceAccess.Allowed

  val details: Boolean get() = reads && has("sessions.describe")

  /** Only this chat's own listing. The agent's whole workspace is wider than what the chat may show, so it never stands in. */
  val sessionFiles: Boolean get() = workspaceAllowed && has("sessions.files.list", "sessions.files.get")
  val changes: Boolean get() = workspaceAllowed && has("sessions.diff")
  val pullRequests: Boolean get() = reads && has(SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD)
  val outputs: Boolean get() = reads && has("artifacts.list")
  val resetSideChat: Boolean get() = connected && canWrite && has("sessions.companion.reset")

  /** Side chat is the Gateway's stored one, not the one-off "Side answer" of a transcript. */
  fun allows(panel: ChatPanelId): Boolean =
    reads &&
      when (panel) {
        ChatPanelId.SideChat -> has("sessions.companion.state", "sessions.companion.ask")

        ChatPanelId.Files -> sessionFiles

        ChatPanelId.Browser -> browserTab && browserPage && webPages && canAdmin && has("browser.request")

        ChatPanelId.Review -> changes

        ChatPanelId.Subagents -> has("sessions.list")

        ChatPanelId.Processes -> has("sessions.processes.list")

        ChatPanelId.Desktop -> webPages && canAdmin && has("desktop.observe")

        ChatPanelId.Dashboard -> webPages && dashboardPage && has("board.get")

        ChatPanelId.Portal -> has(PORTAL_LIST_METHOD)

        // The Gateway's standalone terminal page starts in the agent's workspace and cannot be told which chat it is for.
        ChatPanelId.Terminal -> false

        ChatPanelId.DeepResearch -> canWrite && has(RESEARCH_LIST_METHOD)
      }

  /** Why a panel people know from the web app is not here, for the ones worth explaining. */
  fun unavailable(panel: ChatPanelId): ChatPanelUnavailable? =
    when {
      !reads || allows(panel) -> null
      panel == ChatPanelId.Terminal -> ChatPanelUnavailable.NotOnMobile
      panel == ChatPanelId.Portal || panel == ChatPanelId.DeepResearch -> ChatPanelUnavailable.NotOffered
      else -> null
    }

  /** The answer about this chat's workspace is still out, so an open panel waits for it instead of closing. */
  fun awaitsWorkspace(panel: ChatPanelId): Boolean = reads && workspace == ChatWorkspaceAccess.Unknown && panel in workspacePanels
}

internal enum class ChatPanelUnavailable { NotOnMobile, NotOffered }

private val quickPanels = listOf(ChatPanelId.SideChat, ChatPanelId.Files, ChatPanelId.Browser)
private val workspacePanels = setOf(ChatPanelId.Files, ChatPanelId.Review)

internal data class ChatPanelChoices(
  val quick: List<ChatPanelId>,
  val explore: List<ChatPanelId>,
  /** Listed with a reason, and never opened. */
  val unavailable: Map<ChatPanelId, ChatPanelUnavailable> = emptyMap(),
) {
  val all: List<ChatPanelId> get() = quick + explore
}

/** The panels to offer. One that would not work is never offered as if it did; a few are listed apart with the reason. */
internal fun resolveChatPanels(access: ChatPanelAccess): ChatPanelChoices {
  val (quick, explore) = ChatPanelId.entries.filter(access::allows).partition { it in quickPanels }
  val unavailable = ChatPanelId.entries.mapNotNull { panel -> access.unavailable(panel)?.let { panel to it } }.toMap()
  return ChatPanelChoices(quick, explore, unavailable)
}
