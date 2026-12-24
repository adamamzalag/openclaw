package ai.openclaw.app.ui.sidebar

import ai.openclaw.app.SidebarLayoutMode
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.normalizeSidebarSectionOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarProjectionTest {
  @Test
  fun recentCrossesFoldersAndListsEachFamilyOnceByItsNewestActivity() {
    val oldParent = session("agent:main:dashboard:parent", 10, category = "Work")
    val freshChild = session("agent:main:subagent:child", 90).copy(parentSessionKey = oldParent.key)
    val loose = session("agent:main:dashboard:loose", 50)
    val channel = session("agent:main:discord:room", 40).copy(kind = "group")
    val pinned = session("agent:main:dashboard:pinned", 100, category = "Work").copy(pinned = true)
    val archived = session("agent:main:dashboard:archived", 95).copy(archived = true)
    val snoozed = session("agent:main:dashboard:snoozed", 94).copy(snoozedUntil = 1_000L)
    val cron = session("agent:main:cron:daily", 93)

    val presentation =
      sidebarSessionPresentation(
        listOf(channel, loose, freshChild, oldParent, pinned, archived, snoozed, cron),
        knownGroups = listOf("Work"),
        nowMs = 500L,
      )

    assertEquals(listOf(oldParent.key, loose.key, channel.key), presentation.recentAcrossFolders.keys())
    assertEquals(listOf(freshChild.key), presentation.childrenByParent[oldParent.key]?.keys())
    assertEquals(listOf(pinned.key), presentation.pinned.keys())
    // The folder order is unchanged beside it.
    assertEquals(
      listOf(oldParent.key),
      presentation.groups
        .single()
        .entries
        .keys(),
    )
    assertEquals(listOf(loose.key), presentation.recent.keys())
    assertEquals(listOf(channel.key), presentation.chatGroups.keys())
  }

  @Test
  fun recentBreaksTiesByKeyRegardlessOfRosterOrder() {
    val rows = listOf("c", "a", "b").map { session("agent:main:dashboard:$it", 5) }
    val expected = rows.keys().sorted()
    assertEquals(expected, sidebarSessionPresentation(rows, emptyList()).recentAcrossFolders.keys())
    assertEquals(expected, sidebarSessionPresentation(rows.reversed(), emptyList()).recentAcrossFolders.keys())
  }

  @Test
  fun recentLeavesHomeAndCatalogRowsToTheirOwnPlaces() {
    val home = session("agent:main:main", 90)
    val customHome = session("agent:main:custom", 80).copy(isMain = true)
    val homeChild = session("agent:main:dashboard:from-home", 70).copy(parentSessionKey = home.key)
    val catalog = session("agent:main:codex-thread", 60)

    val presentation =
      sidebarSessionPresentation(listOf(home, customHome, homeChild, catalog), emptyList(), excludedSessionKeys = setOf(catalog.key))

    assertEquals(listOf(homeChild.key), presentation.recentAcrossFolders.keys())
  }

  @Test
  fun recentFirstKeepsTheSavedOrderWithinEachKindWithoutChangingIt() {
    val saved = listOf("catalog:codex", "category:Zeta", "ungrouped", "groups", "category:Alpha", "work", "catalog:claude")
    val order = normalizeSidebarSectionOrder(saved, listOf("Alpha", "Zeta"), listOf("claude", "codex"))

    assertEquals(
      listOf("category:Zeta", "category:Alpha", "groups", "catalog:codex", "catalog:claude"),
      sidebarRecentFirstSections(order),
    )
    assertEquals(saved, order)
  }

  @Test
  fun theOpenChatStaysListedPastTheRecentLimit() {
    val rows = (1L..20L).map { session("agent:main:dashboard:$it", 100 - it) }
    val window = sidebarSectionWindow(rows, SIDEBAR_RECENT_FIRST_LIMIT, activeSessionKey = rows.last().key)
    assertEquals(rows.take(SIDEBAR_RECENT_FIRST_LIMIT) + rows.last(), window.rows)
    assertTrue(window.canShowMore)
  }

  @Test
  fun phoneDrawersStartRecentFirstAndPermanentSidebarsByFolder() {
    assertEquals(SidebarLayoutMode.RecentFirst, defaultSidebarLayoutMode(modalDrawer = true))
    assertEquals(SidebarLayoutMode.ByFolder, defaultSidebarLayoutMode(modalDrawer = false))
  }

  private fun List<ChatSessionEntry>.keys(): List<String> = map { it.key }

  private fun session(
    key: String,
    activity: Long,
    category: String? = null,
  ): ChatSessionEntry = ChatSessionEntry(key = key, updatedAtMs = activity, lastActivityAt = activity, category = category)
}
