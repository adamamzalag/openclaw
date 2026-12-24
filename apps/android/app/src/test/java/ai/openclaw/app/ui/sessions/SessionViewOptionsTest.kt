package ai.openclaw.app.ui.sessions

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.buildSessionTreeSections
import ai.openclaw.app.ui.resolveSessionBrowserEntries
import ai.openclaw.app.ui.sidebarSessionPresentation
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionViewOptionsTest {
  @Test
  fun viewSurvivesRestartAndUnknownChoicesFallBackIndividually() {
    val options = SessionViewOptions(SessionFilter.Snoozed, newest = false, folders = false)
    assertEquals(options, SessionViewOptions.decode(options.encode()))
    assertEquals(SessionViewOptions(newest = false), SessionViewOptions.decode("future:false:invalid"))
    assertEquals(SessionViewOptions(), SessionViewOptions.decode(null))
  }

  @Test
  fun sidebarAndThreadsHonorFolderOrderOldestFirstAndFlatView() {
    val entries =
      listOf(
        ChatSessionEntry("later", updatedAtMs = 3, category = "A"),
        ChatSessionEntry("middle", updatedAtMs = 2, category = "A"),
        ChatSessionEntry("first", updatedAtMs = 1, category = "Z"),
      )
    val names = listOf("Z", "Empty", "A")
    val sorted = resolveSessionBrowserEntries(entries, "", SessionFilter.Recent, recentFirst = false)
    val grouped = buildSessionTreeSections(sorted, knownGroups = names, catalogOrder = true)
    val sidebar = sidebarSessionPresentation(entries, names, newest = false)
    assertEquals(names, grouped.map { it.title })
    assertEquals(names, sidebar.groups.map { it.name })
    assertEquals(
      listOf("middle", "later"),
      sidebar.groups
        .last()
        .entries
        .map { it.key },
    )
    val flat = buildSessionTreeSections(sorted, knownGroups = names, groupByFolders = false).single()
    assertEquals(listOf("first", "middle", "later"), flat.entries.map { it.session.key })
  }
}
