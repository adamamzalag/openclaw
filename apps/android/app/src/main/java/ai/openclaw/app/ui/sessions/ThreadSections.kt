package ai.openclaw.app.ui.sessions

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.isSessionRunActive
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionDescendantState
import ai.openclaw.app.ui.sessionParentLinks
import ai.openclaw.app.ui.sidebar.sidebarSessionGroupSections

internal data class SessionSection(
  val title: String?,
  val entries: List<ChatSessionEntry>,
  // Only custom category sections expose group actions; the other sections are structural.
  val isCategory: Boolean = false,
  val placement: ThreadPlacement? = null,
)

internal data class SessionTreeEntry(
  val session: ChatSessionEntry,
  val depth: Int,
  val hasChildren: Boolean,
  val descendantState: SessionDescendantState = SessionDescendantState(),
)

internal data class SessionTreeSection(
  val title: String?,
  val entries: List<SessionTreeEntry>,
  val isCategory: Boolean = false,
)

/** Where a whole thread family sits in Active Threads. Its state wins over its pin or folder. */
internal sealed interface ThreadPlacement {
  data object NeedsYou : ThreadPlacement

  data object Working : ThreadPlacement

  data object Pinned : ThreadPlacement

  data class Folder(
    val name: String,
  ) : ThreadPlacement

  data object Recent : ThreadPlacement
}

/** Orders Active Threads by priority instead of only by pin and folder. */
internal data class ThreadTriage(
  val recentFirst: Boolean = true,
)

private val failedRunStatuses = setOf("failed", "timeout", "timed_out")

internal fun ChatSessionEntry.runFailed(): Boolean = status?.trim()?.lowercase() in failedRunStatuses

private fun ChatSessionEntry.isWorking(): Boolean = isSessionRunActive(hasActiveRun, status) || hasActiveSubagentRun == true

private class ThreadFamilies(
  entries: List<ChatSessionEntry>,
  nested: Boolean = true,
) {
  private val parentByKey = if (nested) sessionParentLinks(entries) else emptyMap()
  private val childrenByParent = entries.filter { it.key in parentByKey }.groupBy { parentByKey.getValue(it.key) }
  val roots = entries.filter { it.key !in parentByKey }

  fun childrenOf(key: String): List<ChatSessionEntry> = childrenByParent[key].orEmpty()

  fun membersOf(session: ChatSessionEntry): List<ChatSessionEntry> = listOf(session) + childrenOf(session.key).flatMap(::membersOf)
}

private fun ThreadFamilies.placementOf(
  root: ChatSessionEntry,
  needsInput: (ChatSessionEntry) -> Boolean,
): ThreadPlacement {
  val members = membersOf(root)
  val folder = root.category?.trim().orEmpty()
  return when {
    // Reading a failed run settles it; an old failure alone does not keep asking for attention.
    members.any { needsInput(it) || (it.unread == true && it.runFailed()) } -> ThreadPlacement.NeedsYou

    members.any { it.isWorking() } -> ThreadPlacement.Working

    root.pinned == true -> ThreadPlacement.Pinned

    folder.isNotEmpty() -> ThreadPlacement.Folder(folder)

    else -> ThreadPlacement.Recent
  }
}

/** Families the "Needs you" section would list, so a badge and that section always agree. */
internal fun threadsNeedingYou(
  entries: List<ChatSessionEntry>,
  needsInput: (ChatSessionEntry) -> Boolean,
): Int = ThreadFamilies(entries).run { roots.count { placementOf(it, needsInput) == ThreadPlacement.NeedsYou } }

internal fun buildSessionTreeSections(
  entries: List<ChatSessionEntry>,
  knownGroups: List<String> = emptyList(),
  collapsedSessionKeys: Set<String> = emptySet(),
  currentSessionKey: String = "",
  nowMs: Long = System.currentTimeMillis(),
  /** False lists every thread once in the given order, without headings or nesting. */
  groupByFolders: Boolean = true,
  /** Folders follow [knownGroups], the Gateway's saved order, instead of the alphabet. */
  catalogOrder: Boolean = false,
  needsInput: (ChatSessionEntry) -> Boolean = { false },
  triage: ThreadTriage? = null,
  grouping: SessionGrouping = if (groupByFolders) SessionGrouping.Category else SessionGrouping.None,
  hideEmpty: Boolean = false,
): List<SessionTreeSection> {
  if (grouping == SessionGrouping.Project || grouping == SessionGrouping.Person) {
    return metadataSections(entries, grouping).map { section ->
      SessionTreeSection(section.title, section.entries.map { SessionTreeEntry(it, 0, false) })
    }
  }
  if (entries.isEmpty() && (!groupByFolders || knownGroups.isEmpty())) return emptyList()
  val families = ThreadFamilies(entries, nested = groupByFolders)
  val visited = mutableSetOf<String>()
  val descendantStateByKey = mutableMapOf<String, SessionDescendantState>()

  fun ownState(session: ChatSessionEntry): SessionDescendantState {
    val attention = session.agentStatus?.let { it.expiresAt > nowMs && it.attention != null } == true
    return SessionDescendantState(
      containsCurrent = session.key == currentSessionKey,
      hasRunning = isSessionRunActive(session.hasActiveRun, session.status),
      hasUnread = session.unread == true,
      hasFailure = session.runFailed(),
      hasAttention = attention || needsInput(session),
    )
  }

  fun descendantState(session: ChatSessionEntry): SessionDescendantState =
    descendantStateByKey.getOrPut(session.key) {
      families
        .childrenOf(session.key)
        .fold(
          SessionDescendantState(hasRunning = session.hasActiveSubagentRun == true),
        ) { state, child -> state.merge(ownState(child)).merge(descendantState(child)) }
    }

  fun flatten(
    session: ChatSessionEntry,
    depth: Int,
  ): List<SessionTreeEntry> {
    if (!visited.add(session.key)) return emptyList()
    val children = families.childrenOf(session.key)
    return buildList {
      add(
        SessionTreeEntry(
          session = session,
          depth = depth,
          hasChildren = children.isNotEmpty(),
          descendantState = descendantState(session),
        ),
      )
      if (session.key !in collapsedSessionKeys) {
        children.forEach { child -> addAll(flatten(child, depth + 1)) }
      }
    }
  }

  val sections =
    when {
      !groupByFolders -> listOf(SessionSection(title = null, entries = families.roots))
      triage != null -> triageSections(families, knownGroups, catalogOrder, needsInput, triage)
      catalogOrder -> catalogOrderedSections(families.roots, knownGroups)
      else -> groupSessionEntries(families.roots, knownGroups = knownGroups)
    }
  return sections.filterNot { hideEmpty && it.entries.isEmpty() }.map { section ->
    SessionTreeSection(
      title = section.title,
      entries = section.entries.flatMap { root -> flatten(root, depth = 0) },
      isCategory = section.isCategory,
    )
  }
}

private fun triageSections(
  families: ThreadFamilies,
  knownGroups: List<String>,
  catalogOrder: Boolean,
  needsInput: (ChatSessionEntry) -> Boolean,
  triage: ThreadTriage,
): List<SessionSection> {
  val latestActivity =
    families.roots.associate { root ->
      root.key to families.membersOf(root).maxOf { it.lastActivityAt ?: it.updatedAtMs ?: 0L }
    }
  val byActivity = compareBy<ChatSessionEntry> { latestActivity.getValue(it.key) }
  val order = (if (triage.recentFirst) byActivity.reversed() else byActivity).thenBy { it.key }
  val byPlacement = families.roots.groupBy { families.placementOf(it, needsInput) }

  fun rows(placement: ThreadPlacement): List<ChatSessionEntry> {
    val roots = byPlacement[placement].orEmpty()
    // Pins arrive in the person's saved order.
    return if (placement == ThreadPlacement.Pinned) roots else roots.sortedWith(order)
  }

  // A folder keeps its heading, and its actions, while its threads are listed under their state.
  val unpinned = families.roots.filter { it.pinned != true }
  val folders =
    if (catalogOrder) {
      sidebarSessionGroupSections(unpinned, knownGroups).map { it.name }
    } else {
      sessionFolderNames(populated = unpinned.mapNotNull { it.category?.trim()?.takeIf(String::isNotEmpty) }, knownGroups = knownGroups)
    }
  val sections =
    buildList {
      listOf(
        ThreadPlacement.NeedsYou to nativeString("Needs you"),
        ThreadPlacement.Working to nativeString("Working"),
        ThreadPlacement.Pinned to nativeString("Pinned"),
      ).forEach { (placement, title) -> add(SessionSection(title, rows(placement), placement = placement)) }
      folders.forEach { name ->
        val placement = ThreadPlacement.Folder(name)
        add(SessionSection(name, rows(placement), isCategory = true, placement = placement))
      }
      add(SessionSection(nativeString("Recent"), rows(ThreadPlacement.Recent), placement = ThreadPlacement.Recent))
    }.filter { it.isCategory || it.entries.isNotEmpty() }
  // A list with nothing to separate needs no heading.
  return if (sections.singleOrNull()?.placement == ThreadPlacement.Recent) sections.map { it.copy(title = null) } else sections
}

private fun catalogOrderedSections(
  roots: List<ChatSessionEntry>,
  knownGroups: List<String>,
): List<SessionSection> {
  val (pinned, rest) = roots.partition { it.pinned == true }
  val folders = sidebarSessionGroupSections(rest, knownGroups)
  val other = rest.filter { it.category.isNullOrBlank() }
  return buildList {
    if (pinned.isNotEmpty()) add(SessionSection(nativeString("Pinned"), pinned))
    folders.forEach { add(SessionSection(it.name, it.entries, isCategory = true)) }
    if (other.isNotEmpty()) add(SessionSection(nativeString("Ungrouped").takeIf { pinned.isNotEmpty() || folders.isNotEmpty() }, other))
  }
}

/** Populated folders plus stored empty ones, which stay visible as move targets. */
private fun sessionFolderNames(
  populated: Collection<String>,
  knownGroups: List<String>,
): List<String> {
  val names = populated.distinct()
  val emptyKnown =
    knownGroups
      .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
      .distinctBy { it.lowercase() }
      .filterNot { name -> names.any { it.equals(name, ignoreCase = true) } }
  return (names + emptyKnown).sortedBy { it.lowercase() }
}

internal fun groupSessionEntries(
  entries: List<ChatSessionEntry>,
  knownGroups: List<String> = emptyList(),
): List<SessionSection> {
  if (entries.isEmpty()) return emptyList()
  val (pinned, remaining) = entries.partition { it.pinned == true }
  val (ungrouped, grouped) = remaining.partition { it.category.isNullOrBlank() }
  val populated = grouped.groupBy { it.category.orEmpty().trim() }
  val folders = sessionFolderNames(populated.keys, knownGroups)
  return buildList {
    if (pinned.isNotEmpty()) add(SessionSection(title = nativeString("Pinned"), entries = pinned))
    folders.forEach { name -> add(SessionSection(title = name, entries = populated[name].orEmpty(), isCategory = true)) }
    if (ungrouped.isNotEmpty()) {
      add(SessionSection(title = nativeString("Ungrouped").takeIf { pinned.isNotEmpty() || folders.isNotEmpty() }, entries = ungrouped))
    }
  }
}

private val worktreeCheckout = Regex("""[\\/]\.claude[\\/]worktrees[\\/][^\\/]""")

private fun ChatSessionEntry.projectGroup(): String? {
  val path = projectPath?.trim()?.trimEnd('/', '\\').orEmpty()
  val root = worktreeCheckout.find(path)?.let { path.take(it.range.first) } ?: path
  return root.ifBlank { projectId?.trim()?.takeIf(String::isNotEmpty) }
}

private fun projectHeading(path: String): String {
  val display = path.removePrefix("workspace:").removePrefix("project:").trimEnd('/', '\\')
  return display.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
}

/** Metadata headings are not editable folders. A child with another owner belongs under that owner. */
internal fun metadataSections(
  entries: List<ChatSessionEntry>,
  grouping: SessionGrouping,
): List<SessionSection> {
  val project = grouping == SessionGrouping.Project
  val fallback = if (project) nativeString("No project") else nativeString("Unassigned")
  val grouped = entries.groupBy { if (project) it.projectGroup() else it.personId?.trim()?.takeIf(String::isNotEmpty) }
  val labels =
    grouped.mapValues { (id, rows) ->
      when {
        id == null -> fallback
        project -> projectHeading(id)
        else -> rows.firstNotNullOfOrNull { it.personLabel } ?: id
      }
    }
  val duplicates = labels.values.groupingBy { it }.eachCount()
  val projectNumbers =
    if (project) {
      labels.keys
        .filterNotNull()
        .sorted()
        .groupBy { labels.getValue(it) }
    } else {
      emptyMap()
    }
  return grouped
    .map { (id, rows) ->
      val label = labels.getValue(id)
      val title =
        when {
          id == null || duplicates.getValue(label) == 1 -> label
          project -> "$label · ${projectNumbers.getValue(label).indexOf(id) + 1}"
          else -> "$label · $id"
        }
      SessionSection(title, rows)
    }.sortedBy { it.title?.lowercase() }
}
