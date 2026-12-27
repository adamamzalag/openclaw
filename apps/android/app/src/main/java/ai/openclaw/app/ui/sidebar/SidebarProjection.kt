package ai.openclaw.app.ui.sidebar

import ai.openclaw.app.SidebarLayoutMode
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.SIDEBAR_SESSION_PAGE_SIZE
import ai.openclaw.app.chat.SIDEBAR_SESSION_SEE_LESS_THRESHOLD
import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.SidebarSessionActivity
import ai.openclaw.app.ui.isHomeSession
import ai.openclaw.app.ui.isSessionVisibleInNavigation
import ai.openclaw.app.ui.navigationParentLinks
import ai.openclaw.app.ui.resolveSessionBrowserEntries
import ai.openclaw.app.ui.sidebarSessionActivity
import ai.openclaw.app.ui.sortedForSessionSections

/** Conversations the cross-folder Recent shelf lists before handing over to Threads, as in the iPhone drawer. */
internal const val SIDEBAR_RECENT_FIRST_LIMIT = 15

/** A phone drawer is opened to switch chats; a permanent sidebar has room for the folder order. */
internal fun defaultSidebarLayoutMode(modalDrawer: Boolean): SidebarLayoutMode = if (modalDrawer) SidebarLayoutMode.RecentFirst else SidebarLayoutMode.ByFolder

/**
 * Shelves below a cross-folder Recent: folders, channel groups, then catalogs. Each kind keeps the
 * Gateway's saved order, which this only reads.
 */
internal fun sidebarRecentFirstSections(sectionOrder: List<String>): List<String> =
  sectionOrder.filter { it.startsWith("category:") } +
    sectionOrder.filter { it == "groups" } +
    sectionOrder.filter { it.startsWith("catalog:") }

internal data class SidebarSessionGroupSection(
  val name: String,
  val entries: List<ChatSessionEntry>,
)

internal data class SidebarSessionPresentation(
  val pinned: List<ChatSessionEntry>,
  val groups: List<SidebarSessionGroupSection>,
  /** Uncategorized channel group chats (gateway kind "group"), not catalog folders. */
  val chatGroups: List<ChatSessionEntry>,
  val recent: List<ChatSessionEntry>,
  /** Every unpinned conversation regardless of folder, in the chosen order. Home keeps its own page row. */
  val recentAcrossFolders: List<ChatSessionEntry> = emptyList(),
  /** Child-to-parent links for rows shown under a listed parent rather than in a section. */
  val parentByKey: Map<String, String> = emptyMap(),
  /** Nested children by parent key, in the same recency order as the sections. */
  val childrenByParent: Map<String, List<ChatSessionEntry>> = emptyMap(),
)

/** The top-level row that contains [key], so a nested active session keeps its parent on screen. */
internal fun SidebarSessionPresentation.rootKeyOf(key: String): String {
  var current = key
  val seen = mutableSetOf(current)
  while (true) {
    val parent = parentByKey[current] ?: return current
    if (!seen.add(parent)) return current
    current = parent
  }
}

/** [entries] plus their nested descendants, so a collapsed section still reports hidden attention. */
internal fun SidebarSessionPresentation.withDescendants(entries: List<ChatSessionEntry>): List<ChatSessionEntry> = entries.flatMap { entry -> listOf(entry) + descendantsOf(entry.key) }

/** Rows whose questions and approvals a session row reports; a collapsed parent carries its hidden children. */
internal fun SidebarSessionPresentation.attentionRows(
  session: ChatSessionEntry,
  childrenExpanded: Boolean,
): List<ChatSessionEntry> = if (childrenExpanded) listOf(session) else withDescendants(listOf(session))

/** Every nested descendant of [key], depth first. */
internal fun SidebarSessionPresentation.descendantsOf(key: String): List<ChatSessionEntry> = childrenByParent[key].orEmpty().flatMap { child -> listOf(child) + descendantsOf(child.key) }

/**
 * A collapsed parent shows work hidden in its children. Failures stay on the child row, matching
 * the web sidebar, so a finished failure does not keep flagging the parent.
 */
internal fun SidebarSessionPresentation.collapsedChildActivity(key: String): SidebarSessionActivity? = hiddenChildActivity(descendantsOf(key))

/** Child work hidden by a collapsed section, which no longer shows those children elsewhere. */
internal fun SidebarSessionPresentation.collapsedSectionChildActivity(roots: List<ChatSessionEntry>): SidebarSessionActivity? {
  val hidden = roots.flatMap { descendantsOf(it.key) }
  return hiddenChildActivity(hidden)
}

private fun hiddenChildActivity(descendants: List<ChatSessionEntry>): SidebarSessionActivity? {
  // Classify each child as its own row would; a failed child keeps its failure on that row.
  val activities =
    descendants.mapNotNullTo(mutableSetOf()) {
      sidebarSessionActivity(status = it.status, lastRunError = it.lastRunError, hasActiveRun = it.hasActiveRun, unread = it.unread == true)
    }
  return listOf(SidebarSessionActivity.Running, SidebarSessionActivity.Queued, SidebarSessionActivity.Unread).firstOrNull { it in activities }
}

/**
 * Parents start collapsed. One that contains the open session starts expanded so the selection
 * stays visible, unless the user collapsed it.
 */
internal fun SidebarSessionPresentation.childrenExpanded(
  key: String,
  activeSessionKey: String,
  expandedKeys: Collection<String>,
  collapsedKeys: Collection<String>,
): Boolean =
  key in expandedKeys ||
    (key !in collapsedKeys && descendantsOf(key).any { it.key == activeSessionKey })

internal fun sidebarRecentSessions(
  sessions: List<ChatSessionEntry>,
  currentSessionKey: String = "",
  nowMs: Long = System.currentTimeMillis(),
  personalPins: Boolean = false,
): List<ChatSessionEntry> =
  sessions
    .filter { isSessionVisibleInNavigation(it, currentSessionKey, nowMs) }
    .sortedForSessionSections(
      personalPins,
      compareByDescending<ChatSessionEntry> { it.pinned == true }
        .thenByDescending { it.lastActivityAt ?: it.updatedAtMs ?: 0L }
        .thenBy { it.key },
    )

/**
 * Category folders follow the gateway catalog order, then unknown categories.
 * Empty catalog folders stay. Pinned rows stay in Pinned. kind=="group" rows
 * without a category form the Groups zone. Recent is everything else, so the
 * Recent cap does not hide folder members or channel groups.
 */
internal fun sidebarSessionGroupSections(
  sessions: List<ChatSessionEntry>,
  knownGroups: List<String>,
): List<SidebarSessionGroupSection> {
  val byCategory = linkedMapOf<String, MutableList<ChatSessionEntry>>()
  val known =
    knownGroups.mapNotNull { name ->
      val trimmed = name.trim()
      if (trimmed.isEmpty() || byCategory.containsKey(trimmed)) {
        null
      } else {
        byCategory[trimmed] = mutableListOf()
        trimmed
      }
    }
  for (session in sessions) {
    val category = session.category?.trim()?.takeIf { it.isNotEmpty() } ?: continue
    byCategory.getOrPut(category) { mutableListOf() }.add(session)
  }
  val extras = byCategory.keys.filter { it !in known }.sortedWith(String.CASE_INSENSITIVE_ORDER)
  return (known + extras).map { name -> SidebarSessionGroupSection(name, byCategory[name].orEmpty()) }
}

internal fun sidebarSessionPresentation(
  sessions: List<ChatSessionEntry>,
  knownGroups: List<String>,
  excludedSessionKeys: Set<String> = emptySet(),
  currentSessionKey: String = "",
  nowMs: Long = System.currentTimeMillis(),
  personalPins: Boolean = false,
  status: SessionFilter = SessionFilter.Recent,
  newest: Boolean = true,
  filtered: List<ChatSessionEntry>? = null,
  hideEmpty: Boolean = false,
): SidebarSessionPresentation {
  val activeSessions =
    filtered ?: if (status == SessionFilter.Recent && newest) {
      sidebarRecentSessions(sessions, currentSessionKey, nowMs, personalPins)
    } else {
      resolveSessionBrowserEntries(sessions, currentSessionKey, status, newest, nowMs, personalPins)
    }
  // Catalog sections own their rows, so those rows neither nest here nor hold children here.
  val listed = activeSessions.filter { it.pinned == true || it.key !in excludedSessionKeys }
  val parentByKey = navigationParentLinks(listed)
  val childrenByParent = listed.filter { it.key in parentByKey }.groupBy { parentByKey.getValue(it.key) }
  val latestActivity = mutableMapOf<String, Long>()

  fun threadActivity(session: ChatSessionEntry): Long =
    latestActivity.getOrPut(session.key) {
      childrenByParent[session.key].orEmpty().fold(session.lastActivityAt ?: session.updatedAtMs ?: 0L) { latest, child ->
        maxOf(latest, threadActivity(child))
      }
    }
  // A parent ranks by its newest child, so a child's new work keeps the thread on the first page.
  val roots =
    listed
      .filter { it.key !in parentByKey }
      .sortedForSessionSections(
        personalPins,
        compareByDescending<ChatSessionEntry> { it.pinned == true }
          .thenBy { if (newest) -threadActivity(it) else threadActivity(it) }
          .thenBy { it.key },
      )
  val pinned = roots.filter { it.pinned == true }
  val navigable = roots.filter { it.pinned != true }
  val grouped = navigable.filter { !it.category.isNullOrBlank() }
  val ungrouped = navigable.filter { it.category.isNullOrBlank() }
  // An explicit category wins, matching web/Mac. Groups is only kind=="group".
  val chatGroups = ungrouped.filter { it.kind == "group" }
  val recent = ungrouped.filter { it.kind != "group" }

  return SidebarSessionPresentation(
    pinned = pinned,
    groups = sidebarSessionGroupSections(grouped, knownGroups).filterNot { hideEmpty && it.entries.isEmpty() },
    chatGroups = chatGroups,
    recent = recent,
    recentAcrossFolders = navigable.filterNot { isHomeSession(it.key, it) },
    parentByKey = parentByKey,
    childrenByParent = childrenByParent,
  )
}

internal data class SidebarSectionWindow(
  val rows: List<ChatSessionEntry>,
  val canShowMore: Boolean,
  val canShowLess: Boolean,
)

/** The active session stays visible even outside the locally revealed page. */
internal fun sidebarSectionWindow(
  entries: List<ChatSessionEntry>,
  visibleLimit: Int,
  activeSessionKey: String,
): SidebarSectionWindow {
  val limit = visibleLimit.coerceAtLeast(0)
  val total = entries.size
  val canShowLess = limit > SIDEBAR_SESSION_PAGE_SIZE && total > SIDEBAR_SESSION_SEE_LESS_THRESHOLD
  if (limit >= total) {
    return SidebarSectionWindow(
      rows = entries,
      canShowMore = false,
      canShowLess = canShowLess,
    )
  }
  val page = entries.take(limit).toMutableList()
  val shown = page.mapTo(HashSet()) { it.key }
  val active = entries.firstOrNull { it.key == activeSessionKey && it.key !in shown }
  if (active != null) page.add(active)
  return SidebarSectionWindow(
    rows = page,
    canShowMore = true,
    canShowLess = canShowLess && page.size > SIDEBAR_SESSION_SEE_LESS_THRESHOLD,
  )
}
