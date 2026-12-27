package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatWorkspaceAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
      "browser.request",
      "portal.list",
      "deep-research.view.v1.list",
    )

  /** Everything but Terminal, which has no page that belongs to one chat. */
  private val working = ChatPanelId.entries - ChatPanelId.Terminal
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
      workspace = ChatWorkspaceAccess.Allowed,
    )

  @Test
  fun allElevenPanelsHaveAPlace() {
    assertEquals(11, ChatPanelId.entries.size)
    val choices = resolveChatPanels(full)
    assertEquals(ChatPanelId.entries, (choices.all + choices.unavailable.keys).sorted())
    val bare = resolveChatPanels(full.copy(methods = emptySet()))
    assertTrue(bare.all.isEmpty())
    assertEquals(
      mapOf(
        ChatPanelId.Portal to ChatPanelUnavailable.NotOffered,
        ChatPanelId.Terminal to ChatPanelUnavailable.NotOnMobile,
        ChatPanelId.DeepResearch to ChatPanelUnavailable.NotOffered,
      ),
      bare.unavailable,
    )
  }

  @Test
  fun terminalIsNeverOpenedWithoutAPageForOneChat() {
    assertFalse(full.allows(ChatPanelId.Terminal))
    assertEquals(ChatPanelUnavailable.NotOnMobile, full.unavailable(ChatPanelId.Terminal))
  }

  @Test
  fun portalAndDeepResearchFollowTheirCapability() {
    assertTrue(full.allows(ChatPanelId.Portal))
    assertNull(full.unavailable(ChatPanelId.Portal))
    assertTrue(full.allows(ChatPanelId.DeepResearch))
    assertNull(full.unavailable(ChatPanelId.DeepResearch))
    val reader = full.copy(canWrite = false)
    assertFalse("The plugin asks for write access even to list", reader.allows(ChatPanelId.DeepResearch))
    assertEquals(ChatPanelUnavailable.NotOffered, reader.unavailable(ChatPanelId.DeepResearch))
  }

  @Test
  fun aFullGatewayOffersEveryWorkingPanelOnceInItsGroup() {
    val choices = resolveChatPanels(full)
    assertEquals(listOf(ChatPanelId.SideChat, ChatPanelId.Files, ChatPanelId.Browser), choices.quick)
    assertEquals(
      listOf(ChatPanelId.Review, ChatPanelId.Subagents, ChatPanelId.Processes, ChatPanelId.Desktop, ChatPanelId.Dashboard, ChatPanelId.Portal, ChatPanelId.DeepResearch),
      choices.explore,
    )
  }

  @Test
  fun nothingIsOfferedOfflineOrWithoutReadAccessOrMethods() {
    assertTrue(resolveChatPanels(full.copy(connected = false)).all.isEmpty())
    assertTrue(resolveChatPanels(full.copy(canRead = false)).all.isEmpty())
    assertTrue(resolveChatPanels(full.copy(methods = emptySet())).all.isEmpty())
    assertTrue("Offline explains itself once, not per panel", resolveChatPanels(full.copy(connected = false)).unavailable.isEmpty())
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
        "browser.request" to ChatPanelId.Browser,
        "portal.list" to ChatPanelId.Portal,
        "deep-research.view.v1.list" to ChatPanelId.DeepResearch,
      )
    needs.forEach { (method, panel) ->
      assertEquals(method, working - panel, resolveChatPanels(full.copy(methods = everyMethod - method)).all.sorted())
    }
  }

  @Test
  fun filesNeverFallBackToTheAgentWorkspace() {
    assertFalse(full.copy(methods = everyMethod - "sessions.files.list").allows(ChatPanelId.Files))
    assertFalse(full.copy(methods = everyMethod - "sessions.files.get").allows(ChatPanelId.Files))
  }

  @Test
  fun onlyAConfirmedWorkspaceOpensFilesAndReview() {
    val closed = working - setOf(ChatPanelId.Files, ChatPanelId.Review)
    assertEquals(ChatWorkspaceAccess.Unknown, ChatPanelAccess().workspace)
    for (state in listOf(ChatWorkspaceAccess.Unknown, ChatWorkspaceAccess.Denied)) {
      val access = full.copy(workspace = state)
      assertEquals(state.name, closed, resolveChatPanels(access).all.sorted())
      assertFalse(access.sessionFiles)
      assertFalse(access.changes)
    }
    assertEquals(working, resolveChatPanels(full).all.sorted())
    assertTrue(full.copy(workspace = ChatWorkspaceAccess.Unknown).awaitsWorkspace(ChatPanelId.Files))
    assertFalse(full.copy(workspace = ChatWorkspaceAccess.Denied).awaitsWorkspace(ChatPanelId.Files))
    assertFalse(full.copy(workspace = ChatWorkspaceAccess.Unknown).awaitsWorkspace(ChatPanelId.Subagents))
  }

  @Test
  fun adminPanelsNeedAdmin() {
    assertEquals(
      working - setOf(ChatPanelId.Browser, ChatPanelId.Desktop),
      resolveChatPanels(full.copy(canAdmin = false)).all.sorted(),
    )
  }

  @Test
  fun pagesThatCannotBeEmbeddedAreNotOffered() {
    assertEquals(
      working - setOf(ChatPanelId.Browser, ChatPanelId.Desktop, ChatPanelId.Dashboard),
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
