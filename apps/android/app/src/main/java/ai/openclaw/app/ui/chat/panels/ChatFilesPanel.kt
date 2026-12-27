package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.GatewayWorkspaceFile
import ai.openclaw.app.chat.ChatFileChange
import ai.openclaw.app.chat.ChatPanelFile
import ai.openclaw.app.chat.ChatPanelFiles
import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.WorkspaceFileContent
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.shareWorkspaceFile
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val SEARCH_DELAY_MS = 250L
private const val FOLDER_STEP = "folder:"
private const val FILE_STEP = "file:"

/**
 * Files of the open chat: a folder, a search or one file, each a step the sheet's Back can undo. Every read is bound to
 * [connection], the one that opened the workspace, also when it goes out later than it was asked for.
 */
@Composable
internal fun ChatFilesPanel(
  host: ChatDetailsPanelsHost,
  target: ChatPanelTarget,
  connection: Long,
  gateway: ChatPanelGateway,
) {
  val trail = host.state.trail(ChatPanelId.Files)
  val preview = trail.lastOrNull()?.takeIf { it.startsWith(FILE_STEP) }?.removePrefix(FILE_STEP)
  val folder = trail.lastOrNull { it.startsWith(FOLDER_STEP) }?.removePrefix(FOLDER_STEP).orEmpty()
  LaunchedEffect(target, connection, host.refreshes) {
    host.files.read { gateway.files(target, connection) }
  }
  if (preview != null) {
    key(connection) { FilePreview(preview) { gateway.file(target, connection, preview) } }
    return
  }

  val query = host.filesQuery.trim()
  val filter = host.filesFilter
  val page = remember(target, connection, folder, query) { ChatPanelLoad<ChatPanelFiles>() }
  val needsPage = folder.isNotEmpty() || query.isNotEmpty()
  LaunchedEffect(page, needsPage, host.refreshes) {
    if (!needsPage) return@LaunchedEffect
    if (query.isNotEmpty()) delay(SEARCH_DELAY_MS)
    page.read {
      if (query.isNotEmpty()) gateway.files(target, connection, search = query) else gateway.files(target, connection, folder = folder)
    }
  }
  val overview = host.files.value
  val source = if (needsPage) page else host.files
  val view =
    remember(overview, source.value, host.diff.value, filter, query, folder) {
      chatFilesView(
        overview = overview ?: ChatPanelFiles(),
        page = source.value ?: ChatPanelFiles(),
        diff = host.diff.value,
        filter = filter,
        query = query,
        inFolder = folder.isNotEmpty(),
      )
    }

  fun open(file: ChatPanelFile) = host.update { it.push(ChatPanelId.Files, (if (file.directory) FOLDER_STEP else FILE_STEP) + file.path) }
  Column(Modifier.fillMaxSize()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = ClawTheme.spacing.sm, end = ClawTheme.spacing.xs),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ClawTextField(
        value = host.filesQuery,
        onValueChange = { host.filesQuery = it },
        placeholder = nativeString("Search files"),
        modifier = Modifier.weight(1f).testTag("chat-files-search"),
        maxLines = 1,
      )
      if (host.filesQuery.isEmpty()) {
        ClawPlainIconButton(ClawIcons.Refresh, nativeString("Refresh files"), host::refresh, enabled = !source.loading)
      } else {
        ClawPlainIconButton(ClawIcons.Close, nativeString("Clear search"), { host.filesQuery = "" })
      }
    }
    FilterChips(filter) { host.filesFilter = it }
    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("chat-files-list"),
      contentPadding = PaddingValues(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
    ) {
      if (folder.isNotEmpty() && query.isEmpty() && filter == ChatFilesFilter.All) {
        item("folder") { Text(folder, style = ClawTheme.type.rowCaption, color = ClawTheme.colors.captionColor, maxLines = 2, overflow = TextOverflow.StartEllipsis) }
      }
      if (source.failed || host.files.failed) {
        item("failed") {
          ChatPanelNote(nativeString("Couldn’t load files. Check your connection, then try again."))
          ClawSecondaryButton(nativeString("Try again"), host::refresh, Modifier.fillMaxWidth(), enabled = !source.loading)
        }
      } else if (view.empty) {
        item("empty") {
          ChatPanelNote(
            when {
              source.loading || source.value == null -> nativeString("Loading files…")
              query.isNotEmpty() -> nativeString("No files match your search.")
              filter == ChatFilesFilter.All -> nativeString("This folder has no files yet.")
              else -> nativeString("No files here for this chat yet.")
            },
          )
        }
      }
      fileGroup("chat", nativeString("In this chat").takeIf { view.workspace.isNotEmpty() }, view.touched, ::open)
      fileGroup("workspace", nativeString("Workspace").takeIf { view.touched.isNotEmpty() }, view.workspace, ::open)
      if (source.value?.truncated == true && filter == ChatFilesFilter.All) {
        item("truncated") { ChatPanelNote(nativeString("Not every file is listed. Search or open a folder to see more.")) }
      }
    }
  }
}

@Composable
private fun FilterChips(
  selected: ChatFilesFilter,
  onSelect: (ChatFilesFilter) -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .testTag("chat-files-filters")
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = ClawTheme.spacing.sm),
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    ChatFilesFilter.entries.forEach { filter ->
      // The pill stays compact; the area around it takes the tap.
      Box(
        modifier =
          Modifier
            .sizeIn(minWidth = ClawTheme.spacing.touchTarget, minHeight = ClawTheme.spacing.touchTarget)
            .clip(RoundedCornerShape(ClawTheme.radii.pill))
            .selectable(selected = filter == selected, role = Role.Button) { onSelect(filter) },
        contentAlignment = Alignment.Center,
      ) {
        ClawPill(
          text =
            when (filter) {
              ChatFilesFilter.All -> nativeString("All")
              ChatFilesFilter.Changed -> nativeString("Changed")
              ChatFilesFilter.Read -> nativeString("Read")
              ChatFilesFilter.Written -> nativeString("Written")
            },
          selected = filter == selected,
        )
      }
    }
  }
}

private fun LazyListScope.fileGroup(
  id: String,
  header: String?,
  files: List<ChatPanelFile>,
  onOpen: (ChatPanelFile) -> Unit,
) {
  if (files.isEmpty()) return
  if (header != null) {
    item("header:$id") {
      Text(header, modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = ClawTheme.type.sectionQuiet, color = ClawTheme.colors.captionColor)
    }
  }
  items(files, key = { "$id:${it.displayPath}" }) { file ->
    val parent = file.displayPath.substringBeforeLast('/', "")
    ClawGroupedCard {
      ClawGroupedRow(
        title = file.name,
        titleMaxLines = 2,
        subtitle = (listOf(parent).filter(String::isNotEmpty) + fileBadges(file)).joinToString(" · ").ifEmpty { null },
        icon = if (file.directory) ClawIcons.Folder else ClawIcons.File,
        onClick = if (file.openable) ({ onOpen(file) }) else null,
      )
    }
  }
}

/** What happened to a file, in words, so it does not depend on colour. */
internal fun fileBadges(file: ChatPanelFile): List<String> =
  listOfNotNull(
    when (file.change) {
      ChatFileChange.Added -> nativeString("Added")
      ChatFileChange.Modified -> nativeString("Modified")
      ChatFileChange.Deleted -> nativeString("Deleted")
      ChatFileChange.Renamed -> nativeString("Renamed")
      null -> null
    },
    nativeString("Read").takeIf { file.read },
    nativeString("Written").takeIf { file.written },
    nativeString("Missing").takeIf { file.missing && file.change != ChatFileChange.Deleted },
  )

@Composable
private fun FilePreview(
  path: String,
  load: suspend () -> GatewayWorkspaceFile?,
) {
  val context = LocalContext.current
  val file = remember(path) { ChatPanelLoad<GatewayWorkspaceFile?>() }
  LaunchedEffect(file) { file.read(load) }
  Column(Modifier.fillMaxSize().testTag("chat-file-preview")) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = ClawTheme.spacing.xs),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = path,
        modifier = Modifier.weight(1f),
        style = ClawTheme.type.rowCaption,
        color = ClawTheme.colors.captionColor,
        maxLines = 2,
        overflow = TextOverflow.StartEllipsis,
      )
      file.value?.let { loaded -> ClawPlainIconButton(ClawIcons.Share, nativeString("Share file"), { shareWorkspaceFile(context, loaded) }) }
    }
    val loaded = file.value
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = ClawTheme.spacing.sm)) {
      when {
        loaded != null -> WorkspaceFileContent(loaded)
        file.failed || !file.loading -> ChatPanelNote(nativeString("This file cannot be previewed. It may be binary or too large."))
        else -> ChatPanelNote(nativeString("Loading file…"))
      }
    }
  }
}
