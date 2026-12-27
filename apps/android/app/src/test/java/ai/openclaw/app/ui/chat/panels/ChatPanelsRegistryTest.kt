package ai.openclaw.app.ui.chat.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPanelsRegistryTest {
  private val everyMethod =
    setOf(
      "sessions.companion.state",
      "sessions.companion.ask",
      "sessions.companion.reset",
      "sessions.files.list",
      "sessions.files.get",
      "agents.workspace.list",
      "agents.workspace.get",
      "sessions.diff",
      "sessions.list",
      "sessions.processes.list",
      "desktop.observe",
      "board.get",
      "terminal.open",
    )
  private val full =
    ChatPanelAccess(
      connected = true,
      methods = everyMethod,
      canRead = true,
      canWrite = true,
      canAdmin = true,
      webPages = true,
      browserPage = true,
      browserTab = true,
      dashboardPage = true,
    )

  @Test
  fun aFullGatewayOffersEveryPanelOnceInItsGroup() {
    val choices = resolveChatPanels(full)
    assertEquals(listOf(ChatPanelId.SideChat, ChatPanelId.Files, ChatPanelId.Browser), choices.quick)
    assertEquals(
      listOf(ChatPanelId.Review, ChatPanelId.Subagents, ChatPanelId.Processes, ChatPanelId.Desktop, ChatPanelId.Dashboard, ChatPanelId.Terminal),
      choices.explore,
    )
  }

  @Test
  fun nothingIsOfferedOfflineOrWithoutReadAccessOrMethods() {
    assertTrue(resolveChatPanels(full.copy(connected = false)).all.isEmpty())
    assertTrue(resolveChatPanels(full.copy(canRead = false)).all.isEmpty())
    assertTrue(resolveChatPanels(full.copy(methods = emptySet())).all.none { it != ChatPanelId.Browser })
    assertTrue(resolveChatPanels(ChatPanelAccess()).all.isEmpty())
  }

  @Test
  fun eachPanelNeedsItsOwnMethods() {
    val needs =
      mapOf(
        "sessions.companion.ask" to ChatPanelId.SideChat,
        "sessions.companion.state" to ChatPanelId.SideChat,
        "sessions.diff" to ChatPanelId.Review,
        "sessions.list" to ChatPanelId.Subagents,
        "sessions.processes.list" to ChatPanelId.Processes,
        "desktop.observe" to ChatPanelId.Desktop,
        "board.get" to ChatPanelId.Dashboard,
        "terminal.open" to ChatPanelId.Terminal,
      )
    needs.forEach { (method, panel) ->
      assertEquals(method, ChatPanelId.entries - panel, resolveChatPanels(full.copy(methods = everyMethod - method)).all.sorted())
    }
  }

  @Test
  fun filesFallBackToTheAgentWorkspace() {
    val older = full.copy(methods = everyMethod - "sessions.files.list")
    assertFalse(older.sessionFiles)
    assertTrue(older.allows(ChatPanelId.Files))
    assertFalse(older.copy(methods = older.methods - "agents.workspace.get").allows(ChatPanelId.Files))
  }

  @Test
  fun aBlockedWorkspaceHidesFilesAndReview() {
    assertEquals(
      ChatPanelId.entries - setOf(ChatPanelId.Files, ChatPanelId.Review),
      resolveChatPanels(full.copy(workspaceReadBlocked = true)).all.sorted(),
    )
  }

  @Test
  fun adminPanelsNeedAdmin() {
    assertEquals(
      ChatPanelId.entries - setOf(ChatPanelId.Browser, ChatPanelId.Desktop, ChatPanelId.Terminal),
      resolveChatPanels(full.copy(canAdmin = false)).all.sorted(),
    )
  }

  @Test
  fun pagesThatCannotBeEmbeddedAreNotOffered() {
    assertEquals(
      ChatPanelId.entries - setOf(ChatPanelId.Browser, ChatPanelId.Desktop, ChatPanelId.Dashboard, ChatPanelId.Terminal),
      resolveChatPanels(full.copy(webPages = false)).all.sorted(),
    )
    assertFalse(full.copy(browserTab = false).allows(ChatPanelId.Browser))
    assertFalse(full.copy(browserPage = false).allows(ChatPanelId.Browser))
    assertFalse(full.copy(dashboardPage = false).allows(ChatPanelId.Dashboard))
  }

  @Test
  fun aReaderCanAskButNotClearTheSideChat() {
    val reader = full.copy(canWrite = false)
    assertTrue(reader.allows(ChatPanelId.SideChat))
    assertFalse(reader.resetSideChat)
    assertTrue(full.resetSideChat)
  }
}
