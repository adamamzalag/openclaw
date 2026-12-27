package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatFileChange
import ai.openclaw.app.chat.ChatPanelFile
import ai.openclaw.app.chat.ChatPanelFiles
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.chat.mergeFileActivity

/**
 * Changed is anything this chat wrote or the checkout shows as changed, which also catches files changed by a command.
 * Read and Written are only what this chat itself did.
 */
internal enum class ChatFilesFilter {
  All,
  Changed,
  Read,
  Written,
  ;

  fun matches(file: ChatPanelFile): Boolean =
    when (this) {
      All -> true
      Changed -> !file.directory && (file.change != null || file.written)
      Read -> !file.directory && file.read
      Written -> !file.directory && file.written
    }
}

internal data class ChatFilesView(
  val touched: List<ChatPanelFile>,
  val workspace: List<ChatPanelFile>,
) {
  val empty: Boolean get() = touched.isEmpty() && workspace.isEmpty()
}

/**
 * A changed file's path as the file list names it. The checkout and the listed folder can differ; null means the file is
 * outside the listed folder, so it is left to Review instead of being offered here and failing.
 */
internal fun changedFilePath(
  path: String,
  checkoutRoot: String?,
  filesRoot: String?,
): String? {
  val checkout = checkoutRoot?.trimEnd('/')
  val files = filesRoot?.trimEnd('/')
  return when {
    checkout == null || files == null || checkout == files -> path
    checkout.startsWith("$files/") -> "${checkout.removePrefix("$files/")}/$path"
    files.startsWith("$checkout/") -> files.removePrefix("$checkout/").let { inner -> path.takeIf { it.startsWith("$inner/") }?.removePrefix("$inner/") }
    else -> null
  }
}

private fun String.fileChange(): ChatFileChange? =
  when (this) {
    "added" -> ChatFileChange.Added
    "modified" -> ChatFileChange.Modified
    "deleted" -> ChatFileChange.Deleted
    "renamed" -> ChatFileChange.Renamed
    else -> null
  }

/**
 * What the Files panel lists. [overview] is the unfiltered top level, which carries everything this chat touched; [page]
 * is the folder or search result in view.
 */
internal fun chatFilesView(
  overview: ChatPanelFiles,
  page: ChatPanelFiles,
  diff: SessionDiffSnapshot?,
  filter: ChatFilesFilter,
  query: String,
  inFolder: Boolean = false,
): ChatFilesView {
  val changes =
    diff
      ?.files
      .orEmpty()
      .mapNotNull { file ->
        val change = file.status.fileChange() ?: return@mapNotNull null
        changedFilePath(file.path, diff?.root, overview.root)?.let { it to change }
      }.toMap()
  val touched = LinkedHashMap<String, ChatPanelFile>()
  overview.touched.forEach { touched[it.displayPath] = it.copy(change = changes[it.displayPath]) }
  (overview.entries + page.entries).filter { !it.directory && it.activity != null }.forEach { entry ->
    val known = touched[entry.displayPath] ?: entry.copy(change = changes[entry.displayPath])
    touched[entry.displayPath] = known.copy(activity = mergeFileActivity(known.activity, entry.activity))
  }
  changes.forEach { (path, change) ->
    if (path !in touched) touched[path] = ChatPanelFile(path = path, name = path.substringAfterLast('/'), change = change)
  }

  val search = query.trim()
  val matches = { file: ChatPanelFile -> search.isEmpty() || file.displayPath.contains(search, ignoreCase = true) || file.name.contains(search, ignoreCase = true) }
  val mine = if (inFolder && search.isEmpty() && filter == ChatFilesFilter.All) emptyList() else touched.values.filter { filter.matches(it) && matches(it) }
  // The narrower filters only describe what happened in this chat, so the plain folder listing has nothing to add.
  if (filter != ChatFilesFilter.All) return ChatFilesView(mine.sortedBy { it.displayPath.lowercase() }, emptyList())
  val listed = mine.mapTo(mutableSetOf()) { it.displayPath }
  val workspace =
    page.entries
      .filter { it.displayPath !in listed && matches(it) }
      .map { entry -> touched[entry.displayPath]?.copy(path = entry.path) ?: entry }
      .sortedWith(compareByDescending<ChatPanelFile> { it.directory }.thenBy { it.name.lowercase() })
  return ChatFilesView(mine.sortedBy { it.displayPath.lowercase() }, workspace)
}
