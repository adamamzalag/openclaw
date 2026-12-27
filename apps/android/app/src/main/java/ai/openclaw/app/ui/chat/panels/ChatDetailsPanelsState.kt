package ai.openclaw.app.ui.chat.panels

internal enum class ChatDetailsPanelsTab { Details, Panels }

/** A summary on the Details tab opened in full. */
internal enum class ChatDetailsPage { People, Progress, PullRequests, Outputs }

internal enum class ChatPanelId { SideChat, Files, Browser, Review, Subagents, Processes, Desktop, Dashboard, Portal, Terminal, DeepResearch }

/**
 * Where the sheet is. Kept apart from the UI so that every way in has a tested way back:
 * inside a panel, then the launcher (or the Details tab it was opened from), then the chat.
 */
internal data class ChatDetailsPanelsState(
  val tab: ChatDetailsPanelsTab = ChatDetailsPanelsTab.Details,
  val page: ChatDetailsPage? = null,
  val openPanels: List<ChatPanelId> = emptyList(),
  val activePanel: ChatPanelId? = null,
  private val fromDetails: Boolean = false,
  private val trails: Map<ChatPanelId, List<String>> = emptyMap(),
) {
  /** Null on the two top-level tabs, where Back leaves the sheet. */
  val drilledIn: Boolean get() = if (tab == ChatDetailsPanelsTab.Details) page != null else activePanel != null

  fun trail(panel: ChatPanelId): List<String> = trails[panel].orEmpty()

  /** Choosing a tab always lands on its top level; open panels stay open. */
  fun select(next: ChatDetailsPanelsTab): ChatDetailsPanelsState = copy(tab = next, page = null, activePanel = null, fromDetails = false)

  fun openPage(next: ChatDetailsPage): ChatDetailsPanelsState = copy(tab = ChatDetailsPanelsTab.Details, page = next, activePanel = null, fromDetails = false)

  fun openPanel(panel: ChatPanelId): ChatDetailsPanelsState =
    copy(
      tab = ChatDetailsPanelsTab.Panels,
      page = null,
      openPanels = if (panel in openPanels) openPanels else openPanels + panel,
      activePanel = panel,
      fromDetails = tab == ChatDetailsPanelsTab.Details,
    )

  /** Closing the panel in view returns to the launcher; closing another leaves the view alone. */
  fun closePanel(panel: ChatPanelId): ChatDetailsPanelsState =
    copy(
      openPanels = openPanels - panel,
      activePanel = activePanel.takeUnless { it == panel },
      fromDetails = fromDetails && activePanel != panel,
      trails = trails - panel,
    )

  /** Goes one level deeper inside [panel], such as into a folder, a file or one worker. */
  fun push(
    panel: ChatPanelId,
    step: String,
  ): ChatDetailsPanelsState = copy(trails = trails + (panel to trail(panel) + step))

  /** Opens a panel at one place in it, or at its top with a null [step], whatever was open there before. */
  fun openPanelAt(
    panel: ChatPanelId,
    step: String?,
  ): ChatDetailsPanelsState = openPanel(panel).let { it.copy(trails = it.trails + (panel to listOfNotNull(step))) }

  fun pop(panel: ChatPanelId): ChatDetailsPanelsState = copy(trails = trails + (panel to trail(panel).dropLast(1)))

  /** One step back, or null when the next step is the chat itself. */
  fun back(): ChatDetailsPanelsState? {
    if (tab == ChatDetailsPanelsTab.Details) return if (page == null) null else copy(page = null)
    val panel = activePanel ?: return null
    return when {
      trail(panel).isNotEmpty() -> pop(panel)
      fromDetails -> select(ChatDetailsPanelsTab.Details)
      else -> select(ChatDetailsPanelsTab.Panels)
    }
  }

  /** Drops panels this chat may no longer use. */
  fun retain(available: Collection<ChatPanelId>): ChatDetailsPanelsState = openPanels.filterNot { it in available }.fold(this) { state, panel -> state.closePanel(panel) }
}
