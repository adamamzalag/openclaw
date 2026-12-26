package ai.openclaw.app.ui.search

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.resolveNativeTextResource
import ai.openclaw.app.ui.CommandAction
import ai.openclaw.app.ui.commandActionAccessibilityDescription
import ai.openclaw.app.ui.commandItems
import ai.openclaw.app.ui.commandSessionMatches
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineStrongOn
import ai.openclaw.app.ui.design.selectionMarkerOn
import ai.openclaw.app.ui.design.surfaceElevation
import ai.openclaw.app.ui.isActiveMemorySessionKey
import ai.openclaw.app.ui.predictiveBackPreview
import ai.openclaw.app.ui.rememberInputRelease
import ai.openclaw.app.ui.rememberPredictiveBackPreview
import ai.openclaw.app.ui.sessionListSubtitle
import ai.openclaw.app.ui.sessionPresentationTitle
import ai.openclaw.app.ui.sessionSourceLabel
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private enum class Scope {
  All,
  Threads,
  Messages,
  Pages,
  ;

  fun label() =
    when (this) {
      All -> nativeString("All")
      Threads -> nativeString("Threads")
      Messages -> nativeString("Messages")
      Pages -> nativeString("Pages")
    }
}

@Composable
internal fun GlobalSearch(
  sessions: List<ChatSessionEntry>,
  gatewayId: String?,
  revision: Long,
  connected: Boolean,
  desktopObserveAvailable: Boolean,
  providerSubtitle: String,
  search: suspend (String, Long, String) -> SessionSearchResult,
  onDismiss: () -> Unit,
  onOpen: (CommandAction) -> Unit,
  onOpenSession: (String, String?) -> Unit,
) {
  val releaseInput = rememberInputRelease()

  // Every way out puts the keyboard away before the screen underneath takes over.
  fun leave(then: () -> Unit) {
    releaseInput()
    then()
  }
  val commandBack = rememberPredictiveBackPreview(enabled = true, onBack = { leave(onDismiss) })
  var query by rememberSaveable { mutableStateOf("") }
  var scope by rememberSaveable { mutableStateOf(Scope.All) }
  val term = query.trim()
  val includeMessages = scope == Scope.All || scope == Scope.Messages
  val remote = connected && gatewayId != null && includeMessages && term.length in 2..4096
  // Each generation owns a distinct state cell, including A -> B -> A and reconnects.
  val hits = remember(gatewayId, revision, term, remote) { mutableStateOf<SessionSearchResult?>(null) }
  val latestSearch by rememberUpdatedState(search)
  LaunchedEffect(hits) {
    if (!remote) return@LaunchedEffect
    delay(300)
    val response =
      try {
        latestSearch(gatewayId, revision, term)
      } catch (_: Exception) {
        SessionSearchResult(unavailable = true)
      }
    currentCoroutineContext().ensureActive()
    hits.value = response
  }
  val results = hits.value?.hits.orEmpty()

  fun local(row: ChatSessionEntry) = sessions.singleOrNull { it.key == row.key && (row.ownerAgentId == null || row.ownerAgentId == it.ownerAgentId) }

  fun title(row: ChatSessionEntry) = sessionPresentationTitle(row) { nativeString("Main thread") }
  val threads =
    when {
      scope != Scope.All && scope != Scope.Threads -> {
        emptyList()
      }

      term.isBlank() -> {
        sessions
          .filterNot { it.archived == true || isActiveMemorySessionKey(it.key) }
          .sortedByDescending { it.lastActivityAt ?: it.updatedAtMs }
          .take(5)
      }

      else -> {
        (sessions + results.map { it.session })
          .filter { commandSessionMatches(title(it), term) }
          .distinctBy { it.key to it.ownerAgentId }
      }
    }
  val messages = results.filter { it.snippet != null }
  val pages = if (scope == Scope.Pages || scope == Scope.All) commandItems(term, desktopObserveAvailable, providerSubtitle) else emptyList()
  Surface(Modifier.fillMaxSize().predictiveBackPreview(commandBack), color = ClawTheme.colors.canvas, contentColor = ClawTheme.colors.text) {
    Column(Modifier.statusBarsPadding()) {
      key(scope, term) {
        LazyColumn(
          Modifier
            .weight(1f)
            .fillMaxWidth()
            .displayCutoutPadding()
            // The dock below already clears a bottom bar; a landscape side bar would cover the rows.
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp)
            .testTag("search-results"),
        ) {
          if (threads.isNotEmpty()) {
            item { Heading(if (term.isBlank()) nativeString("Recent chats") else nativeString("Threads")) }
            items(threads) { row ->
              ResultRow(
                title = title(row),
                detail = threadDetail(row),
                term = term,
                icon = ClawIcons.Chat,
                archived = row.archived == true,
              ) { leave { onOpenSession(row.key, row.ownerAgentId) } }
            }
          }
          if (messages.isNotEmpty()) {
            item { Heading(nativeString("Messages")) }
            items(messages) { hit ->
              val row = hit.session
              val known = local(row)
              ResultRow(
                title = row.displayName ?: known?.let(::title) ?: row.key,
                detail = hit.snippet.orEmpty(),
                term = term,
                icon = ClawIcons.Chat,
                archived = (row.archived ?: known?.archived) == true,
              ) { leave { onOpenSession(row.key, row.ownerAgentId ?: known?.ownerAgentId) } }
            }
          }
          if (pages.isNotEmpty()) {
            item { Heading(nativeString("Pages")) }
            items(pages) { row ->
              val label = row.title.resolveNativeTextResource()
              ResultRow(label, row.subtitle.resolveNativeTextResource(), term, row.icon, clickLabel = commandActionAccessibilityDescription(row.action, label), page = true) { leave { onOpen(row.action) } }
            }
          }
          if (remote && hits.value == null) {
            item { Heading(nativeString("Searching messages")) }
          } else if (remote && hits.value?.unavailable == true) {
            item { Heading(nativeString("Message search unavailable")) }
          } else if (threads.isEmpty() && messages.isEmpty() && pages.isEmpty()) {
            item {
              Heading(
                when {
                  scope == Scope.Messages && term.length < 2 -> nativeString("Type at least two characters")
                  !connected && scope != Scope.Pages -> nativeString("Connect the Gateway to search threads.")
                  else -> nativeString("No results")
                },
              )
            }
          }
        }
      }
      SearchDock(query, { query = it }, scope, { scope = it }, close = { leave(onDismiss) })
    }
  }
}

/** What sets a thread apart: live status, else its folder and outside channel. Empty when there is nothing to add. */
private fun threadDetail(row: ChatSessionEntry): String {
  val place = listOfNotNull(row.category?.trim()?.ifEmpty { null }, sessionSourceLabel(row.key)).joinToString(" · ")
  return sessionListSubtitle(row, fallback = place, activeRunLabel = nativeString("Assistant working"))
}

@Composable
private fun Heading(label: String) {
  Text(label, Modifier.semantics { heading() }.padding(horizontal = 10.dp, vertical = 10.dp), style = ClawTheme.type.sectionQuiet, color = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas))
}

internal fun highlighted(
  value: String,
  term: String,
  colors: ClawColors,
): AnnotatedString =
  buildAnnotatedString {
    append(value)
    if (term.isBlank()) return@buildAnnotatedString
    val match = SpanStyle(color = colors.text, background = colors.fill, fontWeight = FontWeight.SemiBold)
    val ranges = mutableListOf<IntRange>()
    for (word in term.split(Regex("\\s+")).filter(String::isNotEmpty).distinct()) {
      var index = value.indexOf(word, ignoreCase = true)
      while (index >= 0) {
        ranges += index until index + word.length
        index = value.indexOf(word, index + 1, ignoreCase = true)
      }
    }
    var merged: IntRange? = null
    for (range in ranges.sortedBy { it.first }) {
      if (merged != null && range.first <= merged.last) {
        merged = merged.first..maxOf(merged.last, range.last)
      } else {
        merged?.let { addStyle(match, it.first, it.last + 1) }
        merged = range
      }
    }
    merged?.let { addStyle(match, it.first, it.last + 1) }
  }

@Composable
private fun ResultRow(
  title: String,
  detail: String,
  term: String,
  icon: ImageVector,
  archived: Boolean = false,
  clickLabel: String? = null,
  page: Boolean = false,
  onClick: () -> Unit,
) {
  val colors = ClawTheme.colors
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
      .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
      .heightIn(min = 56.dp)
      .padding(10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    ClawIcon(icon, null, tint = colors.captionColorOn(colors.canvas))
    Column(Modifier.weight(1f)) {
      Text(highlighted(title, term, colors), style = ClawTheme.type.row, maxLines = if (page) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
      if (detail.isNotBlank()) {
        Text(highlighted(detail, term, colors), style = ClawTheme.type.rowCaption, color = colors.captionColorOn(colors.canvas), maxLines = if (page) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
      }
      if (archived) {
        Text(nativeString("Archived"), Modifier.background(colors.fill, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp), style = ClawTheme.type.sectionQuiet)
      }
    }
    ClawIcon(ClawIcons.ChevronRight, null, size = ClawTheme.spacing.iconChevron, tint = colors.captionColorOn(colors.canvas))
  }
}

/** The focus ring sits between the field and the dock, so it has to show against both. */
internal val ClawColors.searchFocusBorder: Color
  get() = selectionMarkerOn(listOf(canvas, surfaceRaised))

@Composable
private fun SearchDock(
  query: String,
  change: (String) -> Unit,
  scope: Scope,
  select: (Scope) -> Unit,
  close: () -> Unit,
) {
  val colors = ClawTheme.colors
  val focus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  val label = nativeString("Search OpenClaw")
  LaunchedEffect(focus) {
    focus.requestFocus()
    keyboard?.show()
  }
  val dock = colors.surfaceRaised
  var focused by remember { mutableStateOf(false) }
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("search-dock"),
    shape = RoundedCornerShape(topStart = ClawTheme.radii.sheetV3, topEnd = ClawTheme.radii.sheetV3),
    color = dock,
    contentColor = colors.text,
    border = BorderStroke(1.dp, colors.hairlineStrongOn(dock)),
    shadowElevation = colors.surfaceElevation,
  ) {
    // The surface itself reaches the screen edge; only its controls ride above the keyboard.
    BoxWithConstraints(
      Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        .navigationBarsPadding()
        .imePadding()
        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
      val compact = maxHeight < 180.dp && maxWidth >= 480.dp
      val controls: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Scope.entries.forEach { choice ->
            Box(Modifier.selectable(choice == scope, role = Role.RadioButton, onClick = { select(choice) }).widthIn(min = 48.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
              Text(
                choice.label(),
                Modifier
                  .background(if (choice == scope) colors.fill else Color.Transparent, CircleShape)
                  .border(1.dp, colors.hairlineStrongOn(dock), CircleShape)
                  .padding(horizontal = 12.dp, vertical = 6.dp),
                style = ClawTheme.type.label,
                maxLines = 1,
              )
            }
          }
        }
      }
      Column {
        if (!compact) controls(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
          if (compact) controls(Modifier.width(this@BoxWithConstraints.maxWidth * 0.43f))
          BasicTextField(
            value = query,
            onValueChange = change,
            singleLine = true,
            textStyle = ClawTheme.type.row.copy(color = colors.text),
            cursorBrush = SolidColor(colors.text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier =
              Modifier
                .weight(1f)
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            decorationBox = { field ->
              Row(
                Modifier
                  .fillMaxWidth()
                  .background(colors.canvas, CircleShape)
                  .border(1.dp, if (focused) colors.searchFocusBorder else colors.hairlineStrongOn(colors.canvas), CircleShape)
                  .heightIn(min = 48.dp)
                  .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                ClawIcon(ClawIcons.Search, null, tint = colors.text)
                Box(Modifier.weight(1f)) {
                  if (query.isEmpty()) Text(label, style = ClawTheme.type.row, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.captionColorOn(colors.canvas))
                  field()
                }
              }
            },
          )
          ClawPlainIconButton(ClawIcons.Close, nativeString("Close search"), onClick = close)
        }
      }
    }
  }
}
