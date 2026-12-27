package ai.openclaw.app.ui.sessions

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.resolveSessionBrowserEntries
import ai.openclaw.app.ui.sidebar.sidebarSessionPresentation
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

  @Test
  fun preservesEachLegacyTupleAndIgnoresDamagedNewFields() {
    for (status in SessionFilter.entries) {
      for (folders in listOf(true, false)) {
        val old = SessionViewOptions(status, newest = false, folders = folders)
        assertEquals(old, SessionViewOptions.decode("${status.name}:false:$folders"))
        assertEquals(old, SessionViewOptions.decode("${status.name}:false:$folders:future:bad"))
      }
    }
    val options = SessionViewOptions(SessionFilter.All, false, SessionGrouping.Person, automations = true, system = true, hideEmpty = true, preview = true)
    assertEquals(options, SessionViewOptions.decode(options.encode()))
  }

  @Test
  fun automationAndSystemVisibilityAreIndependentOfStatusAndEachOther() {
    val entries =
      listOf(
        ChatSessionEntry("a", 3),
        ChatSessionEntry("cron:one", 2, createdActorType = "system"),
        ChatSessionEntry("b", 1, createdActorType = "system"),
        ChatSessionEntry("cron:two", 4, archived = true),
        ChatSessionEntry("c", 5, classification = "heartbeat", snoozedUntil = 100L),
        ChatSessionEntry("d", 6, classification = "github-publication", archived = true),
      )

    fun keys(
      status: SessionFilter,
      cron: Boolean,
      system: Boolean,
    ) = resolveSessionBrowserEntries(
      entries,
      "",
      status,
      recentFirst = true,
      nowMs = 1L,
      options = SessionViewOptions(status, automations = cron, system = system),
    ).map { it.key }
    assertEquals(listOf("a"), keys(SessionFilter.Recent, false, false))
    assertEquals(listOf("a", "cron:one"), keys(SessionFilter.Recent, true, false))
    assertEquals(listOf("a", "b"), keys(SessionFilter.Recent, false, true))
    assertEquals(listOf("c"), keys(SessionFilter.Snoozed, false, true))
    assertEquals(listOf("cron:two"), keys(SessionFilter.Archived, true, false))
    assertEquals(listOf("d", "cron:two"), keys(SessionFilter.Archived, true, true))
    assertEquals(listOf("d", "c", "cron:two", "a", "cron:one", "b"), keys(SessionFilter.All, true, true))
  }

  @Test
  fun nonFolderGroupsHandleMissingMetadataAndNeverOfferFolderActions() {
    val entries =
      listOf(
        ChatSessionEntry("first", 2, projectId = "mobile", personId = "1", personLabel = "Alex"),
        ChatSessionEntry("second", 1, projectId = "mobile", personId = "2", personLabel = "Alex"),
        ChatSessionEntry("third", 0),
      )
    val byPerson = buildSessionTreeSections(entries, grouping = SessionGrouping.Person)
    assertEquals(listOf("Alex · 1", "Alex · 2", "Unassigned"), byPerson.map { it.title })
    assertEquals(false, byPerson.any { it.isCategory })
    val byProject = buildSessionTreeSections(entries, grouping = SessionGrouping.Project)
    assertEquals(listOf("mobile", "No project"), byProject.map { it.title })
    assertEquals(listOf("first", "second"), byProject.first().entries.map { it.session.key })
    assertEquals(emptyList<String>(), sidebarSessionPresentation(entries, listOf("Empty"), hideEmpty = true).groups.map { it.name })
    assertEquals(emptyList<String>(), buildSessionTreeSections(entries, listOf("Empty"), hideEmpty = true).filter { it.isCategory }.map { it.title })
  }
}
