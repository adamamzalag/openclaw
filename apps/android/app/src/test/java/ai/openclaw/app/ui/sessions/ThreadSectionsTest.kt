package ai.openclaw.app.ui.sessions

import ai.openclaw.app.chat.ChatSessionEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadSectionsTest {
  @Test
  fun eachFamilyTakesItsHighestPrioritySectionOnce() {
    val rows =
      listOf(
        session("approval", 1, category = "Work").copy(pinned = true, hasActiveRun = true),
        session("failed", 2).copy(status = "failed", unread = true),
        session("timed-out", 3).copy(status = "timeout", unread = true),
        session("running", 4, category = "Work").copy(hasActiveRun = true),
        session("helper", 5).copy(pinned = true, hasActiveSubagentRun = true),
        session("pinned", 6, category = "Work").copy(pinned = true),
        session("filed", 7, category = "Work"),
        session("loose", 8),
      )

    val sections = triage(rows, waiting = setOf("approval"))

    assertEquals(
      listOf(
        "Needs you" to listOf("timed-out", "failed", "approval"),
        "Working" to listOf("helper", "running"),
        "Pinned" to listOf("pinned"),
        "Work" to listOf("filed"),
        "Recent" to listOf("loose"),
      ),
      sections.summary(),
    )
    assertEquals(listOf(false, false, false, true, false), sections.map { it.isCategory })
  }

  @Test
  fun triageKeepsTheGatewaysFolderOrder() {
    val rows =
      listOf(
        session("waiting", 1, category = "Zeta"),
        session("alpha", 3, category = "Alpha"),
        session("stray", 2, category = "Unsaved"),
        session("loose", 4),
      )
    val sections =
      buildSessionTreeSections(rows, knownGroups = listOf("Zeta", "Empty", "Alpha"), nowMs = 1_000L, catalogOrder = true, needsInput = { it.key == "waiting" }, triage = ThreadTriage())
    assertEquals(
      listOf(
        "Needs you" to listOf("waiting"),
        "Zeta" to emptyList(),
        "Empty" to emptyList(),
        "Alpha" to listOf("alpha"),
        "Unsaved" to listOf("stray"),
        "Recent" to listOf("loose"),
      ),
      sections.summary(),
    )
  }

  @Test
  fun readFailuresAndOrdinaryUnreadRepliesDoNotAskForTheUser() {
    val rows =
      listOf(
        session("seen-failure", 3).copy(status = "failed", unread = false),
        session("unread", 2).copy(status = "done", unread = true),
        session("retrying", 1).copy(status = "running", unread = true),
      )
    assertEquals(listOf("Working" to listOf("retrying"), "Recent" to listOf("seen-failure", "unread")), triage(rows).summary())
    assertEquals(0, threadsNeedingYou(rows) { false })
  }

  @Test
  fun aChildsStateMovesItsWholeFamily() {
    val rows =
      listOf(
        session("parent", 1, category = "Work"),
        session("child", 5).copy(parentSessionKey = "parent"),
        session("grandchild", 4).copy(spawnedBy = "child"),
        session("other", 3).copy(pinned = true),
        session("other-child", 2).copy(parentSessionKey = "other", hasActiveRun = true),
      )
    val sections = triage(rows, waiting = setOf("grandchild"), collapsed = setOf("parent"))

    assertEquals(listOf("Needs you" to listOf("parent"), "Working" to listOf("other", "other-child"), "Work" to emptyList()), sections.summary())
    val parent = sections.first().entries.single()
    assertTrue("The collapsed parent says why it moved", parent.descendantState.hasAttention)
    assertEquals(1, threadsNeedingYou(rows) { it.key == "grandchild" })
  }

  @Test
  fun familiesSortByNewestMemberInTheChosenDirectionAndPinsKeepTheirSavedOrder() {
    val rows =
      listOf(
        session("pin-b", 1).copy(pinned = true),
        session("pin-a", 9).copy(pinned = true),
        session("quiet", 6),
        session("tie-b", 5),
        session("tie-a", 5),
        session("revived", 1),
        session("revived-child", 8).copy(parentSessionKey = "revived"),
      )
    val pins = "Pinned" to listOf("pin-b", "pin-a")
    val collapsed = setOf("revived")
    assertEquals(listOf(pins, "Recent" to listOf("revived", "quiet", "tie-a", "tie-b")), triage(rows, collapsed = collapsed).summary())
    assertEquals(
      listOf(pins, "Recent" to listOf("tie-a", "tie-b", "quiet", "revived")),
      triage(rows, collapsed = collapsed, triage = ThreadTriage(recentFirst = false)).summary(),
    )
  }

  @Test
  fun aHeldListUpdatesRowsInPlaceAndMovesFamiliesOnRelease() {
    val shown = triage(listOf(session("a", 30), session("b", 20), session("gone", 15), session("c", 10, category = "Work")))
    val after =
      listOf(
        session("a", 30),
        session("b", 90).copy(hasActiveRun = true, displayName = "Renamed"),
        session("c", 95, category = "Work").copy(status = "failed", unread = true),
        session("urgent", 99).copy(status = "failed", unread = true),
        session("urgent-child", 98).copy(parentSessionKey = "urgent"),
        session("filed", 97, category = "New folder"),
      )

    val held = triage(after, triage = ThreadTriage(held = shown))
    assertEquals("No heading or row may arrive, leave or move", shown.summary(), held.summary())
    val renamed = held.last().entries[1]
    assertEquals("Renamed", renamed.session.displayName)
    assertEquals(true, renamed.session.hasActiveRun)

    assertEquals(
      listOf(
        "Needs you" to listOf("urgent", "urgent-child", "c"),
        "Working" to listOf("b"),
        "New folder" to listOf("filed"),
        "Work" to emptyList(),
        "Recent" to listOf("a"),
      ),
      triage(after).summary(),
    )
  }

  @Test
  fun expandedSiblingsKeepTheirPlacesWhileHeld() {
    val parent = session("parent", 10)
    val first = session("first", 9).copy(parentSessionKey = "parent")
    val second = session("second", 8).copy(parentSessionKey = "parent")
    val shown = triage(listOf(parent, first, second))
    val after =
      listOf(
        session("newborn", 21).copy(parentSessionKey = "parent"),
        second.copy(lastActivityAt = 20, hasActiveRun = true),
        parent,
        first,
      )

    val held = triage(after, triage = ThreadTriage(held = shown))
    assertEquals(listOf(null to listOf("parent", "first", "second")), held.summary())
    val rows = held.single().entries
    assertEquals(listOf(0, 1, 1), rows.map { it.depth })
    assertEquals(true, rows.last().session.hasActiveRun)
    assertTrue("The parent still reports its child's new work", rows.first().descendantState.hasRunning)

    assertEquals(listOf("Working" to listOf("parent", "newborn", "second", "first")), triage(after).summary())
  }

  @Test
  fun aHeldListOutlivesItsLastThread() {
    val shown = triage(listOf(session("last", 1, category = "Work")))
    assertEquals(shown, triage(emptyList(), triage = ThreadTriage(held = shown)))
    assertEquals(emptyList<SessionTreeSection>(), triage(emptyList()))
  }

  @Test
  fun anEmptyHeldListShowsWhatArrives() {
    assertEquals(listOf(null to listOf("a")), triage(listOf(session("a", 1)), triage = ThreadTriage(held = emptyList())).summary())
  }

  @Test
  fun aListWithOnlyRecentThreadsHasNoHeading() {
    assertEquals(listOf<String?>(null), triage(listOf(session("one", 1), session("two", 2))).map { it.title })
    assertEquals(listOf("Beta", "Recent"), triage(listOf(session("one", 1)), known = listOf("Beta")).map { it.title })
  }

  private fun triage(
    rows: List<ChatSessionEntry>,
    waiting: Set<String> = emptySet(),
    collapsed: Set<String> = emptySet(),
    known: List<String> = emptyList(),
    triage: ThreadTriage = ThreadTriage(),
  ): List<SessionTreeSection> =
    buildSessionTreeSections(
      rows,
      knownGroups = known,
      collapsedSessionKeys = collapsed,
      nowMs = 1_000L,
      needsInput = { it.key in waiting },
      triage = triage,
    )

  private fun List<SessionTreeSection>.summary(): List<Pair<String?, List<String>>> = map { section -> section.title to section.entries.map { it.session.key } }

  private fun session(
    key: String,
    activity: Long,
    category: String? = null,
  ): ChatSessionEntry = ChatSessionEntry(key = key, updatedAtMs = activity, lastActivityAt = activity, category = category)
}
