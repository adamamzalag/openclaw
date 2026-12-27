package ai.openclaw.app.ui.chat.panels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDetailsPanelsStateTest {
  private val start = ChatDetailsPanelsState()

  @Test
  fun startsOnDetailsWhereBackLeavesTheSheet() {
    assertEquals(ChatDetailsPanelsTab.Details, start.tab)
    assertFalse(start.drilledIn)
    assertNull(start.back())
    assertNull(start.select(ChatDetailsPanelsTab.Panels).back())
  }

  @Test
  fun switchingTabsKeepsEveryOpenPanel() {
    val open =
      start
        .select(ChatDetailsPanelsTab.Panels)
        .openPanel(ChatPanelId.Files)
        .openPanel(ChatPanelId.Review)
        .openPanel(ChatPanelId.Files)
    assertEquals(listOf(ChatPanelId.Files, ChatPanelId.Review), open.openPanels)
    assertEquals(ChatPanelId.Files, open.activePanel)
    val returned = open.select(ChatDetailsPanelsTab.Details).select(ChatDetailsPanelsTab.Panels)
    assertEquals(open.openPanels, returned.openPanels)
    assertNull("A tab lands on its top level", returned.activePanel)
  }

  @Test
  fun closingOnePanelLeavesTheOthers() {
    val open = start.select(ChatDetailsPanelsTab.Panels).openPanel(ChatPanelId.Files).openPanel(ChatPanelId.Review)
    val otherClosed = open.closePanel(ChatPanelId.Files)
    assertEquals(listOf(ChatPanelId.Review), otherClosed.openPanels)
    assertEquals(ChatPanelId.Review, otherClosed.activePanel)
    val activeClosed = open.closePanel(ChatPanelId.Review)
    assertEquals(listOf(ChatPanelId.Files), activeClosed.openPanels)
    assertNull(activeClosed.activePanel)
    assertEquals(ChatDetailsPanelsTab.Panels, activeClosed.tab)
  }

  @Test
  fun backWalksOutOfAPanelToTheLauncherThenTheChat() {
    val deep =
      start
        .select(ChatDetailsPanelsTab.Panels)
        .openPanel(ChatPanelId.Files)
        .push(ChatPanelId.Files, "folder:src")
        .push(ChatPanelId.Files, "file:src/a.kt")
    val folder = checkNotNull(deep.back())
    assertEquals(listOf("folder:src"), folder.trail(ChatPanelId.Files))
    val top = checkNotNull(folder.back())
    assertTrue(top.trail(ChatPanelId.Files).isEmpty())
    assertEquals(ChatPanelId.Files, top.activePanel)
    val launcher = checkNotNull(top.back())
    assertNull(launcher.activePanel)
    assertEquals(ChatDetailsPanelsTab.Panels, launcher.tab)
    assertEquals("Back leaves the panel open", listOf(ChatPanelId.Files), launcher.openPanels)
    assertNull(launcher.back())
  }

  @Test
  fun aPanelOpenedFromDetailsReturnsToDetails() {
    val review = start.openPanel(ChatPanelId.Review)
    assertEquals(ChatDetailsPanelsTab.Panels, review.tab)
    val details = checkNotNull(review.back())
    assertEquals(ChatDetailsPanelsTab.Details, details.tab)
    assertNull(details.back())
    // Moving on to another panel makes the launcher the way back.
    assertEquals(ChatDetailsPanelsTab.Panels, review.openPanel(ChatPanelId.Files).back()?.tab)
  }

  @Test
  fun aDetailsPageReturnsToTheSummary() {
    val page = start.openPage(ChatDetailsPage.Progress)
    assertTrue(page.drilledIn)
    assertEquals(start, page.back())
  }

  @Test
  fun openingAtAPlaceReplacesWhatWasOpenThere() {
    val first = start.openPanelAt(ChatPanelId.Subagents, "worker-1")
    assertEquals(listOf("worker-1"), first.trail(ChatPanelId.Subagents))
    assertEquals(listOf("worker-2"), first.openPanelAt(ChatPanelId.Subagents, "worker-2").trail(ChatPanelId.Subagents))
    assertTrue(first.openPanelAt(ChatPanelId.Subagents, null).trail(ChatPanelId.Subagents).isEmpty())
  }

  @Test
  fun closingAPanelForgetsWhereItWas() {
    val open = start.openPanel(ChatPanelId.Files).push(ChatPanelId.Files, "folder:src")
    val reopened = open.closePanel(ChatPanelId.Files).openPanel(ChatPanelId.Files)
    assertTrue(reopened.trail(ChatPanelId.Files).isEmpty())
  }

  @Test
  fun panelsThatAreNoLongerAllowedAreDropped() {
    val open = start.select(ChatDetailsPanelsTab.Panels).openPanel(ChatPanelId.Files).openPanel(ChatPanelId.Terminal)
    val kept = open.retain(listOf(ChatPanelId.Files))
    assertEquals(listOf(ChatPanelId.Files), kept.openPanels)
    assertNull(kept.activePanel)
    assertEquals(open, open.retain(ChatPanelId.entries))
  }
}
