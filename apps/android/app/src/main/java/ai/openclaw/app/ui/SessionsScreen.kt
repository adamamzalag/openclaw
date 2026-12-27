package ai.openclaw.app.ui

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionPatch
import ai.openclaw.app.chat.SESSION_LIST_FETCH_LIMIT
import ai.openclaw.app.chat.SessionBrowserPage
import ai.openclaw.app.chat.SessionSnooze
import ai.openclaw.app.chat.isSessionRunActive
import ai.openclaw.app.chat.mergeSessionRosterPages
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawEmptyState
import ai.openclaw.app.ui.design.ClawFloatingIconButton
import ai.openclaw.app.ui.design.ClawFloatingPill
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawLoadingState
import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawPillFrame
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawRowAction
import ai.openclaw.app.ui.design.ClawScaffold
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSessionRow
import ai.openclaw.app.ui.design.ClawSessionRowState
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawSheetRequests
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.ClawTopBar
import ai.openclaw.app.ui.design.ClawTopBarTitleAlignment
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.isDark
import ai.openclaw.app.ui.design.rememberClawHaptics
import ai.openclaw.app.ui.design.rememberClawSheetRequests
import ai.openclaw.app.ui.design.rowBackground
import ai.openclaw.app.ui.design.sessionColor
import ai.openclaw.app.ui.design.sessionColorNames
import ai.openclaw.app.ui.design.sessionRowNeedsDivider
import ai.openclaw.app.ui.sessions.SessionFilterButton
import ai.openclaw.app.ui.sessions.SessionFolderActions
import ai.openclaw.app.ui.sessions.SessionFolderMenu
import ai.openclaw.app.ui.sessions.SessionTreeEntry
import ai.openclaw.app.ui.sessions.SessionTreeSection
import ai.openclaw.app.ui.sessions.SessionViewOptions
import ai.openclaw.app.ui.sessions.ThreadTriage
import ai.openclaw.app.ui.sessions.buildSessionTreeSections
import ai.openclaw.app.ui.sessions.runFailed
import ai.openclaw.app.ui.sessions.sessionFolderActions
import ai.openclaw.app.ui.sessions.sessionStatusLabel
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

private const val PULL_REFRESH_MINIMUM_MS = 400L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionsScreen(
  viewModel: MainViewModel,
  showSidebarButton: Boolean,
  onOpenSidebar: () -> Unit,
  onOpenCommand: (() -> Unit)? = null,
  onOpenChat: () -> Unit,
) {
  val sessions by viewModel.chatSessions.collectAsState()
  val chatSessionKey by viewModel.chatSessionKey.collectAsState()
  val activeGatewayStableId by viewModel.activeGatewayStableId.collectAsState()
  val gatewayCatalogRevision by viewModel.gatewayCatalogRevision.collectAsState()
  val isConnected by viewModel.isConnected.collectAsState()
  val coroutineScope = rememberCoroutineScope()
  val context = LocalContext.current
  val haptics = rememberClawHaptics()
  val animationsEnabled = rememberSystemAnimationsEnabled()
  val rowFade = remember(animationsEnabled) { ClawMotion.itemSpec<Float>(animationsEnabled) }
  val rowPlacement: FiniteAnimationSpec<IntOffset>? = remember(animationsEnabled) { ClawMotion.itemSpec(animationsEnabled) }
  val pullToRefreshState = rememberPullToRefreshState()
  // A refresh belongs to the Gateway it was pulled for; switching cancels it and its spinner.
  var refreshing by remember(activeGatewayStableId) { mutableStateOf(false) }
  val refreshScope = key(activeGatewayStableId) { rememberCoroutineScope() }
  val options by viewModel.sessionViewOptions.collectAsState()
  val filter = options.status
  val folders = sessionFolderActions(viewModel, onOpenChat)
  val threadSheets = rememberClawSheetRequests<ThreadSheet>()
  val sessionCreating by viewModel.chatSessionCreating.collectAsState()
  var searchText by rememberSaveable { mutableStateOf("") }
  var searchVisible by rememberSaveable { mutableStateOf(false) }

  fun closeSearch() {
    searchText = ""
    searchVisible = false
  }

  fun resetFilters() {
    closeSearch()
    viewModel.setSessionViewOptions(SessionViewOptions())
  }
  BackHandler(enabled = searchVisible, onBack = ::closeSearch)
  var sessionStatusNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
  var collapsedSessionKeys by
    rememberSaveable(activeGatewayStableId, stateSaver = CollapsedSessionKeysSaver) {
      mutableStateOf<Set<String>>(emptySet())
    }
  var renameSessionTarget by
    rememberSaveable(stateSaver = SessionActionTargetSaver) { mutableStateOf<SessionActionTarget?>(null) }
  var deleteSessionTarget by
    rememberSaveable(stateSaver = SessionActionTargetSaver) { mutableStateOf<SessionActionTarget?>(null) }
  val searchState =
    rememberSessionBrowserView(viewModel, sessions, searchText, options)
  val emptyMode =
    sessionEmptyMode(
      query = searchState.query,
      loading = searchState.loading,
      unavailable = searchState.unavailable,
      incomplete = searchState.partial,
    )
  val pinAccess by viewModel.personalSessionPinAccess.collectAsState()
  val personalPins = pinAccess != PersonalSessionPinAccess.Unsupported
  val visibleSessions =
    resolveSessionBrowserEntries(
      entries = searchState.entries,
      currentSessionKey = chatSessionKey,
      filter = filter,
      recentFirst = options.newest,
      nowMs = sessionStatusNowMs,
      personalPins = personalPins && options.folders,
      searchQuery = searchState.query,
      options = options,
    )
  val windowWake by viewModel.sessionWindowWake.collectAsState()
  val nextWake = SessionSnooze.nextWake(searchState.entries, sessionStatusNowMs, windowWake)
  val nextAttentionExpiry = listOfNotNull(nextSessionStatusExpiry(searchState.entries, sessionStatusNowMs), nextWake?.localMs).minOrNull()
  val questions by viewModel.chatQuestions.collectAsState()
  val approvalInbox by viewModel.execApprovalInbox.collectAsState()
  val defaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
  val chatOwnerAgentId by viewModel.chatSessionOwnerAgentId.collectAsState()
  val attentionBySession =
    remember(questions, approvalInbox, defaultAgentId, activeGatewayStableId) {
      sidebarAttentionRequests(questions, approvalInbox.approvals, defaultAgentId)
        .groupBy { it.sessionKey }
        .mapValues { (_, requests) -> summarizeSidebarAttention(requests, activeGatewayStableId) }
    }

  fun attentionStatus(
    session: ChatSessionEntry,
    attention: Map<String, SidebarAttention?>,
  ): String? = attention[sidebarAttentionSessionKey(session.key, session.ownerAgentId ?: chatOwnerAgentId ?: defaultAgentId)]?.status

  val listState = rememberLazyListState()
  var touchingList by remember { mutableStateOf(false) }
  val holdArrangement = touchingList || listState.isScrollInProgress
  // A plain holder: remembering what was shown must not itself recompose the list. Another owner, another view or folding a family starts over.
  val lastShown =
    remember(activeGatewayStableId, gatewayCatalogRevision, chatOwnerAgentId ?: defaultAgentId, options, searchState.query, collapsedSessionKeys) { arrayOfNulls<ShownThreads>(1) }
  val showEmptyFolders = filter == SessionFilter.Recent && searchState.query.isEmpty()
  val shown =
    lastShown[0]?.takeIf { holdArrangement && it.sections.isNotEmpty() }
      ?: ShownThreads(
        sections =
          buildSessionTreeSections(
            entries = visibleSessions,
            knownGroups = if (showEmptyFolders) folders.names else folders.names.filter { name -> visibleSessions.any { it.category?.trim() == name } },
            groupByFolders = options.folders,
            grouping = options.grouping,
            hideEmpty = options.hideEmpty,
            catalogOrder = true,
            collapsedSessionKeys = collapsedSessionKeys,
            currentSessionKey = chatSessionKey,
            nowMs = sessionStatusNowMs,
            needsInput = { attentionStatus(it, attentionBySession) != null },
            triage = if (filter == SessionFilter.Recent) ThreadTriage(recentFirst = options.newest) else null,
          ),
        attention = attentionBySession,
        currentSessionKey = chatSessionKey,
        nowMs = sessionStatusNowMs,
        localFolders = folders.local,
      )
  val sections = shown.sections
  SideEffect { lastShown[0] = shown }
  LaunchedEffect(activeGatewayStableId) {
    renameSessionTarget = renameSessionTarget?.takeIf { it.matchesGateway(activeGatewayStableId) }
    deleteSessionTarget = deleteSessionTarget?.takeIf { it.matchesGateway(activeGatewayStableId) }
  }

  LaunchedEffect(isConnected, activeGatewayStableId) {
    if (isConnected) {
      viewModel.refreshSessionGroups()
      // Keep the paged roster active for the Drawer. Archived is a separate scoped list below.
      viewModel.refreshChatSessions(limit = 200)
    }
  }

  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(nextAttentionExpiry, nextWake, personalPins, activeGatewayStableId, filter, lifecycle) {
    val expiry = nextAttentionExpiry ?: return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      sessionStatusNowMs = awaitSessionStatusExpiry(expiry)
      if (personalPins && nextWake != null && nextWake.localMs <= sessionStatusNowMs) viewModel.refreshChatSessionsAfterWake(nextWake)
    }
  }

  val refreshThreads: () -> Unit = {
    if (!refreshing) {
      refreshing = true
      refreshScope.launch {
        try {
          val minimum = launch { delay(PULL_REFRESH_MINIMUM_MS) }
          val refreshed = viewModel.reloadChatSessionWindow()
          minimum.join()
          if (!refreshed && !viewModel.isConnected.value) {
            Toast.makeText(context, nativeString("Check the Gateway connection and try again."), Toast.LENGTH_SHORT).show()
          }
        } finally {
          refreshing = false
        }
      }
    }
  }

  var dockHeight by remember { mutableIntStateOf(0) }
  ClawScaffold(contentPadding = PaddingValues(top = topLevelBarInset), contentWindowInsets = topLevelScreenInsets()) {
    Column(Modifier.fillMaxSize()) {
      ClawTopBar(
        title = nativeString("Threads"),
        modifier =
          Modifier.semantics {
            customActions =
              listOf(
                CustomAccessibilityAction(nativeString("Refresh")) {
                  refreshThreads()
                  true
                },
              )
          },
        titleStyle = ClawTheme.type.display,
        titleAlignment = ClawTopBarTitleAlignment.Start,
        navigation = {
          if (showSidebarButton) {
            ClawFloatingIconButton(
              icon = ClawIcons.MenuTwoLine,
              contentDescription = nativeString("Show Sidebar"),
              onClick = onOpenSidebar,
              modifier = Modifier.testTag("sidebar-open-sessions"),
            )
          } else {
            // Without a menu the title starts where the rows' text does.
            Spacer(Modifier.width(ClawTheme.spacing.xxs))
          }
        },
      ) {
        ClawFloatingPill(Modifier.padding(end = ClawTheme.spacing.xxxs)) {
          ClawCircleIconButton(
            icon = if (searchVisible) ClawIcons.Close else ClawIcons.Search,
            contentDescription = if (searchVisible) nativeString("Close search") else nativeString("Search threads"),
            onClick =
              when {
                searchVisible -> ::closeSearch

                // Global search cannot page through a filtered list, so a filtered view searches in place.
                onOpenCommand != null && filter == SessionFilter.Recent -> onOpenCommand

                else -> ({ searchVisible = true })
              },
            modifier = Modifier.testTag("threads-search-toggle"),
          )
          ClawCircleIconButton(icon = ClawIcons.FolderPlus, contentDescription = nativeString("New folder"), onClick = folders.create)
          SessionFilterButton(options, viewModel::setSessionViewOptions, dotRing = ClawTheme.colors.surface)
        }
      }
      if (searchVisible) {
        ThreadSearchField(
          value = searchText,
          onValueChange = { searchText = it },
          modifier = Modifier.padding(start = ClawTheme.spacing.sm, end = ClawTheme.spacing.sm, bottom = ClawTheme.spacing.xxs),
        )
      }
      BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val dockSpace = with(LocalDensity.current) { dockHeight.toDp() }
        // A floor, not a height: in a short window an empty state keeps its own height and the list scrolls to its action.
        val emptyMinHeight = (maxHeight - dockSpace).coerceAtLeast(0.dp) * 0.56f
        PullToRefreshBox(
          isRefreshing = refreshing,
          onRefresh = refreshThreads,
          modifier = Modifier.fillMaxSize().testTag("threads-pull-to-refresh"),
          state = pullToRefreshState,
          indicator = {
            PullToRefreshDefaults.Indicator(
              state = pullToRefreshState,
              isRefreshing = refreshing,
              modifier = Modifier.align(Alignment.TopCenter),
              containerColor = ClawTheme.colors.surfaceRaised,
              color = ClawTheme.colors.text,
            )
          },
        ) {
          LazyColumn(
            state = listState,
            modifier =
              Modifier.fillMaxSize().pointerInput(Unit) {
                // Observes before the rows and consumes nothing, so taps, long presses and scrolling are unchanged.
                awaitPointerEventScope {
                  while (true) touchingList = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                }
              },
            // The dock floats over the list and already covers the navigation inset, so the last row can always scroll clear of both.
            contentPadding = PaddingValues(bottom = dockSpace + ClawTheme.spacing.sm),
          ) {
            // Keeps a list at rest pinned to its top; otherwise the first row holds its place and "Needs you" arrives above the screen.
            item(key = "top") { Spacer(Modifier.height(ClawTheme.spacing.xxxs)) }
            if (filter != SessionFilter.Recent) {
              item(key = "status-filter") {
                AppliedStatusChip(
                  label = sessionStatusLabel(filter),
                  onClear = { viewModel.setSessionViewOptions(options.copy(status = SessionFilter.Recent)) },
                  modifier = Modifier.padding(horizontal = ClawTheme.spacing.sm),
                )
              }
            }
            if (filter == SessionFilter.All && searchState.unavailable) {
              item(key = "archive-unavailable") { ThreadListNote(nativeString("Some sessions could not be loaded.")) }
            }
            if (searchState.partial) {
              item(key = "session-partial-sort") { ThreadListNote(nativeString("Sorting loaded threads only")) }
            }

            // Sections, not the roster: a touched list outlives its last thread until release.
            if (sections.isEmpty() && emptyMode != SessionEmptyMode.Incomplete) {
              item {
                Box(
                  modifier = Modifier.fillMaxWidth().heightIn(min = emptyMinHeight).padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
                  contentAlignment = Alignment.Center,
                ) {
                  when (emptyMode) {
                    SessionEmptyMode.Incomplete -> {}

                    SessionEmptyMode.Loading -> {
                      ClawLoadingState(title = nativeString("Loading threads…"))
                    }

                    SessionEmptyMode.SearchLoading -> {
                      ClawLoadingState(title = nativeString("Searching threads"))
                    }

                    SessionEmptyMode.Unavailable -> {
                      ClawEmptyState(
                        title = nativeString("Threads unavailable"),
                        body = nativeString("Check the Gateway connection and try again."),
                        // A window refresh advances the browser revision, which reruns this query.
                        action = { ClawPrimaryButton(text = nativeString("Retry"), onClick = viewModel::refreshCurrentChatSessionWindow) },
                      )
                    }

                    SessionEmptyMode.SearchNoMatches -> {
                      ClawEmptyState(
                        title = nativeString("No matching threads"),
                        body = nativeString("Try a different search or clear the current query."),
                        action = { ClawPrimaryButton(text = if (options.modified) nativeString("Reset filters") else nativeString("Clear Search"), onClick = ::resetFilters) },
                      )
                    }

                    SessionEmptyMode.Filter -> {
                      ClawEmptyState(
                        title = emptySessionTitle(filter),
                        body = emptySessionBody(filter),
                        action = {
                          if (options.modified) {
                            ClawPrimaryButton(text = nativeString("Reset filters"), onClick = ::resetFilters)
                          } else {
                            ClawPrimaryButton(text = nativeString("Start Chat"), onClick = onOpenChat)
                          }
                        },
                      )
                    }
                  }
                }
              }
            } else {
              val firstFolder = sections.firstOrNull { it.isCategory }
              sections.forEach { section ->
                section.title?.let { title ->
                  item(key = "section:${section.isCategory}:$title") {
                    val headerMotion = Modifier.animateItem(fadeInSpec = rowFade, placementSpec = rowPlacement, fadeOutSpec = rowFade)
                    if (section.isCategory) {
                      // Above the next row, so the part of the menu button that reaches into it still opens the menu.
                      Column(headerMotion.zIndex(1f).padding(start = threadTextInset, end = ClawTheme.spacing.xxxs)) {
                        if (shown.localFolders && section === firstFolder) {
                          ThreadListNote(nativeString("Folders on this device"), Modifier.padding(top = ClawTheme.spacing.xs), inset = 0.dp)
                        }
                        ThreadFolderHeading(title, folders)
                      }
                    } else {
                      Text(
                        text = title,
                        style = ClawTheme.type.sectionQuiet,
                        color = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas),
                        modifier = headerMotion.padding(start = threadTextInset, end = threadTextInset, top = ClawTheme.spacing.sm, bottom = ClawTheme.spacing.xxxs).semantics { heading() },
                      )
                    }
                  }
                }
                itemsIndexed(section.entries, key = { _, entry -> "session:${entry.session.key}" }) { index, treeEntry ->
                  val session = treeEntry.session
                  SessionRow(
                    entry = treeEntry,
                    showDivider =
                      sessionRowNeedsDivider(
                        selected = session.key == shown.currentSessionKey,
                        nextSelected = section.entries.getOrNull(index + 1)?.let { it.session.key == shown.currentSessionKey },
                      ),
                    modifier = Modifier.animateItem(fadeInSpec = rowFade, placementSpec = rowPlacement, fadeOutSpec = rowFade),
                    onCommitHaptic = haptics::commit,
                    currentSessionKey = shown.currentSessionKey,
                    filter = filter,
                    showPreview = options.preview,
                    nowMs = shown.nowMs,
                    attentionStatus = attentionStatus(session, shown.attention),
                    pinAccess = if (isConnected) pinAccess else PersonalSessionPinAccess.ReadOnly,
                    expanded = session.key !in collapsedSessionKeys,
                    onToggleExpanded = {
                      collapsedSessionKeys =
                        if (session.key in collapsedSessionKeys) {
                          collapsedSessionKeys - session.key
                        } else {
                          collapsedSessionKeys + session.key
                        }
                    },
                    sheets = threadSheets,
                    viewModel = viewModel,
                    coroutineScope = coroutineScope,
                    onOpenChat = onOpenChat,
                    onRename = { renameSessionTarget = session.toActionTarget(activeGatewayStableId) },
                    onMove = { folders.pick(session) },
                    onDelete = { deleteSessionTarget = session.toActionTarget(activeGatewayStableId) },
                  )
                }
              }
            }

            searchState.continuations.forEach { continuation ->
              item(key = "session-continuation-${continuation.archived}") { SessionContinuationFooter(continuation, filter == SessionFilter.All) }
            }
          }
        }
        NewChatDock(
          creating = sessionCreating,
          onNewChat = {
            viewModel.startNewChat(worktree = false)
            onOpenChat()
          },
          modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { dockHeight = it.height },
        )
      }
    }
  }

  renameSessionTarget?.let { session ->
    SessionTextDialog(
      title = nativeString("Rename thread"),
      stateKey = session.stateKey,
      initialValue = session.label ?: session.displayName.orEmpty(),
      confirmLabel = nativeString("Rename"),
      allowEmpty = true,
      onDismiss = { renameSessionTarget = null },
      onConfirm = { value ->
        renameSessionTarget = null
        if (!session.matchesGateway(activeGatewayStableId)) return@SessionTextDialog
        val label = value.trim()
        coroutineScope.launch {
          viewModel.patchChatSession(
            ChatSessionPatch(
              key = session.key,
              ownerAgentId = session.ownerAgentId,
              expectedSessionId = session.sessionId,
              label = label.takeIf(String::isNotEmpty),
              clearLabel = label.isEmpty(),
            ),
          )
        }
      },
    )
  }

  deleteSessionTarget?.let { session ->
    SessionDeleteDialog(
      title = nativeString("Delete chat?"),
      text = nativeString("A copy of this chat is kept."),
      onDismiss = { deleteSessionTarget = null },
      onConfirm = {
        deleteSessionTarget = null
        if (session.matchesGateway(activeGatewayStableId)) {
          coroutineScope.launch { viewModel.deleteChatSession(session.key, session.ownerAgentId, expectedSessionId = session.sessionId) }
        }
      },
    )
  }
}

@Composable
internal fun SessionDeleteDialog(
  title: String,
  text: String,
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  AppAlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ClawTheme.colors.surfaceRaised,
    title = { Text(title, style = ClawTheme.type.section, color = ClawTheme.colors.text) },
    text = { Text(text, style = ClawTheme.type.body, color = ClawTheme.colors.textMuted) },
    confirmButton = {
      TextButton(onClick = onConfirm) {
        Text(nativeString("Delete"), color = ClawTheme.colors.danger)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(nativeString("Cancel")) }
    },
  )
}

@Composable
private fun SessionRow(
  modifier: Modifier,
  onCommitHaptic: () -> Unit,
  entry: SessionTreeEntry,
  showDivider: Boolean,
  currentSessionKey: String,
  filter: SessionFilter,
  showPreview: Boolean,
  nowMs: Long,
  /** A question or approval waiting in this thread; it explains the row's place under "Needs you". */
  attentionStatus: String?,
  pinAccess: PersonalSessionPinAccess,
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  sheets: ClawSheetRequests<ThreadSheet>,
  viewModel: MainViewModel,
  coroutineScope: CoroutineScope,
  onOpenChat: () -> Unit,
  onRename: () -> Unit,
  onMove: () -> Unit,
  onDelete: () -> Unit,
) {
  val session = entry.session
  val colors = ClawTheme.colors
  val state =
    sessionRowState(
      entry = entry,
      currentSessionKey = currentSessionKey,
      nowMs = nowMs,
      attentionStatus = attentionStatus,
      expanded = expanded,
      showWakeTime = filter == SessionFilter.Snoozed || filter == SessionFilter.All,
      showPreview = showPreview,
    )
  val indent = threadIndent * entry.depth.coerceAtMost(3)
  val canChangeArchived = !session.sessionId.isNullOrBlank()

  fun open(page: ThreadSheetPage) = sheets.show(ThreadSheet(session.key, session.sessionId, page))

  fun patch(patch: ChatSessionPatch) {
    coroutineScope.launch {
      val accepted = viewModel.patchChatSession(patch)
      if (accepted && (patch.pinned != null || patch.archived != null)) onCommitHaptic()
    }
  }

  fun fork() {
    coroutineScope.launch {
      val newKey = viewModel.forkChatSession(session.key, session.ownerAgentId, fromLastCompleted = session.hasActiveRun == true)
      if (newKey != null) {
        viewModel.switchChatSession(newKey, session.ownerAgentId)
        onOpenChat()
      }
    }
  }
  val color = ClawSheetAction(nativeString("Color"), ClawIcons.Appearance) { open(ThreadSheetPage.Color) }
  val actions =
    if (session.archived == true) {
      listOf(
        listOf(color),
        buildList {
          if (canChangeArchived) add(ClawSheetAction(nativeString("Unarchive"), ClawIcons.ArchiveRestore) { patch(session.archivePatch(false)) })
          add(ClawSheetAction(nativeString("Delete…"), ClawIcons.Trash, destructive = true, onAction = onDelete))
        },
      )
    } else {
      val nextPinned = pinAccess.nextSessionPin(session, nowMs)
      listOf(
        buildList {
          add(
            ClawSheetAction(pinAccess.sessionPinLabel(session, nextPinned), if (nextPinned == false) ClawIcons.PinOff else ClawIcons.Pin, enabled = nextPinned != null) {
              if (nextPinned != null) patch(ChatSessionPatch(key = session.key, ownerAgentId = session.ownerAgentId, pinned = nextPinned))
            },
          )
          if (canSnoozeSession(session)) {
            add(
              if (session.isSnoozed(nowMs)) {
                ClawSheetAction(sessionWakeActionLabel(session, nowMs), ClawIcons.Clock) { patch(session.snoozePatch(null)) }
              } else {
                ClawSheetAction(nativeString("Snooze"), ClawIcons.Clock) { open(ThreadSheetPage.Snooze) }
              },
            )
          }
          add(
            ClawSheetAction(if (session.unread == true) nativeString("Mark as read") else nativeString("Mark as unread"), ClawIcons.Mail) {
              patch(ChatSessionPatch(key = session.key, ownerAgentId = session.ownerAgentId, unread = session.unread != true))
            },
          )
        },
        buildList {
          add(ClawSheetAction(nativeString("Rename…"), ClawIcons.Pencil, onAction = onRename))
          add(ClawSheetAction(nativeString("Move to folder"), ClawIcons.Folder, onAction = onMove))
          add(color)
          if (session.modelSelectionLocked != true) {
            add(ClawSheetAction(nativeString(if (session.hasActiveRun == true) "Fork from last completed message" else "Fork"), ClawIcons.Fork, onAction = ::fork))
          }
        },
        // Delete is archive-gated: the bounded operator session lacks operator.admin, and the
        // Gateway only grants write-scope deletes for archived sessions, which do offer it.
        if (canChangeArchived) listOf(ClawSheetAction(nativeString("Archive"), ClawIcons.Archive) { patch(session.archivePatch(true)) }) else emptyList(),
      )
    }

  Box(modifier) {
    ClawSessionRow(
      state = state,
      surface = colors.canvas,
      onClick = {
        viewModel.switchChatSession(session.key, session.ownerAgentId)
        onOpenChat()
      },
      onLongClick = { open(ThreadSheetPage.Actions) },
      longClickLabel = nativeString("Chat actions"),
      accessibilityActions = actions.flatten().filter { it.enabled }.map { ClawRowAction(it.label, it.onAction) },
      startInset = if (entry.hasChildren) indent + threadIndent else indent,
      stripeColor = colors.sessionColor(session.color),
      showDivider = showDivider,
    )
    if (entry.hasChildren) {
      Box(
        modifier =
          Modifier
            .align(Alignment.CenterStart)
            .padding(start = ClawTheme.spacing.xxxs + indent)
            .size(ClawTheme.spacing.touchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onToggleExpanded),
        contentAlignment = Alignment.Center,
      ) {
        ClawIcon(
          icon = if (expanded) ClawIcons.ChevronDown else ClawIcons.ChevronRight,
          contentDescription = if (expanded) nativeString("Collapse child sessions") else nativeString("Expand child sessions"),
          size = ClawTheme.spacing.iconChevron,
          tint = colors.captionColorOn(colors.rowBackground(colors.canvas, state.selected)),
        )
      }
    }
    when (sheets.shown?.takeIf { it.key == session.key && it.sessionId == session.sessionId }?.page) {
      ThreadSheetPage.Actions -> {
        ClawActionSheet(
          controller = sheets.controller,
          title = state.title,
          subtitle = session.category?.trim()?.takeIf(String::isNotEmpty),
          groups = actions,
        )
      }

      ThreadSheetPage.Color -> {
        val selectedColor = session.color.takeIf { it in sessionColorNames }
        ClawActionSheet(
          controller = sheets.controller,
          title = nativeString("Color"),
          groups =
            listOf(
              (listOf(null) + sessionColorNames).map { name ->
                ClawSheetAction(
                  label = sessionColorLabel(name),
                  selected = selectedColor == name,
                  leading = { Box(Modifier.size(ClawTheme.spacing.iconV3).background(ClawTheme.colors.sessionColor(name) ?: Color.Transparent, CircleShape)) },
                ) { patch(ChatSessionPatch(key = session.key, ownerAgentId = session.ownerAgentId, color = name, clearColor = name == null)) }
              },
            ),
        )
      }

      ThreadSheetPage.Snooze -> {
        val presets = remember { SessionSnooze.presets(System.currentTimeMillis()) }
        SessionSnoozeSheet(sheets.controller, presets) { patch(session.snoozePatch(it)) }
      }

      null -> {}
    }
  }
}

private enum class ThreadSheetPage { Actions, Color, Snooze }

/** The thread a sheet was opened for. A reused key with another session does not inherit it. */
private data class ThreadSheet(
  val key: String,
  val sessionId: String?,
  val page: ThreadSheetPage,
)

/**
 * Everything that decides what the list shows and how tall each row is. A touched list keeps the last one whole:
 * a row that gains or loses its second line would move every row below it under the finger.
 */
private class ShownThreads(
  val sections: List<SessionTreeSection>,
  val attention: Map<String, SidebarAttention?>,
  val currentSessionKey: String,
  val nowMs: Long,
  val localFolders: Boolean,
)

/** Where [ClawSessionRow] starts its text, so headings and notes line up with it. */
private val threadTextInset = 20.dp

/** One nesting level, and the room a chevron takes before its title. */
private val threadIndent = 24.dp

/**
 * What a thread row says. A second line is reserved for live work, something that needs the person,
 * a failure or an outside channel; a collapsed parent also speaks for the children it hides.
 */
internal fun sessionRowState(
  entry: SessionTreeEntry,
  currentSessionKey: String,
  nowMs: Long,
  attentionStatus: String? = null,
  expanded: Boolean = true,
  showWakeTime: Boolean = false,
  showPreview: Boolean = false,
): ClawSessionRowState {
  val session = entry.session
  // Children that are not loaded have no rows of their own, so the parent speaks for them too.
  val hidden = entry.descendantState.takeIf { !expanded || !entry.hasChildren } ?: SessionDescendantState()
  val running = isSessionRunActive(session.hasActiveRun, session.status)
  val agentStatus = session.liveAgentStatus(nowMs)
  val runError = session.unreadRunError()
  val failedHeadline = session.observerHeadline(running)?.takeIf { !running && session.observerDigest?.health == "failed" }
  val wake =
    session.localSnoozeWakeMs
      ?.takeIf { showWakeTime && session.isSnoozed(nowMs) }
      ?.let { nativeString("Wakes \$wakeLabel", SessionSnooze.wakeLabel(it, nowMs)) }

  // The Snoozed list always answers when a thread returns, whatever else it reports.
  fun line(text: String): String = listOfNotNull(text, wake).joinToString(" · ")
  val attention =
    attentionStatus
      ?: agentStatus?.takeIf { it.attention != null }?.note
      ?: nativeString("Needs attention").takeIf { hidden.hasAttention }
  val failure =
    when {
      runError != null || failedHeadline != null -> listOfNotNull(nativeString("Failed"), runError ?: failedHeadline).joinToString(" · ")
      session.unread == true && session.runFailed() -> nativeString("Failed")
      hidden.hasFailure -> nativeString("Thread failed")
      else -> null
    }
  val working =
    when {
      running -> sessionListSubtitle(session.copy(agentStatus = agentStatus?.takeIf { it.attention == null }, lastRunError = null), fallback = null, nowMs = nowMs, activeRunLabel = nativeString("Working"))
      hidden.hasRunning -> nativeString("Working")
      else -> null
    }
  val containsCurrent = nativeString("Current thread").takeIf { hidden.containsCurrent }
  val quiet = agentStatus?.note ?: containsCurrent ?: session.lastMessagePreview?.takeIf { showPreview } ?: sessionSourceLabel(session.key)
  return ClawSessionRowState(
    title = sessionPresentationTitle(session) { nativeString("Main thread") },
    time = if (wake != null) null else (session.lastActivityAt ?: session.updatedAtMs)?.let { relativeSessionTime(it, nowMs) } ?: nativeString("now"),
    selected = session.key == currentSessionKey,
    working = working?.let(::line),
    plainWorking = working == nativeString("Working") && wake == null,
    attention = attention?.let(::line),
    failure = failure?.let(::line),
    channel = wake ?: quiet,
    unread = nativeString("Unread").takeIf { session.unread == true || hidden.hasUnread },
    containsCurrent = containsCurrent,
  )
}

/** A folder's name in the plain heading's rhythm. The menu keeps its full target by reaching past the heading, not by growing it. */
@Composable
private fun ThreadFolderHeading(
  name: String,
  folders: SessionFolderActions,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(
      text = name,
      style = ClawTheme.type.sectionQuiet,
      color = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas),
      modifier =
        Modifier
          .weight(1f)
          .combinedClickable(
            onClick = { folders.openMenu(name, false) },
            onLongClick = { folders.openMenu(name, true) },
          ).semantics { heading() }
          .padding(top = ClawTheme.spacing.sm, bottom = ClawTheme.spacing.xxxs),
    )
    Box(
      Modifier.layout { measurable, constraints ->
        val button = measurable.measure(constraints.copy(minHeight = 0))
        // Centred on the name, which sits below the heading's middle by half its uneven padding.
        val shift = ((ClawTheme.spacing.sm - ClawTheme.spacing.xxxs) / 2).roundToPx()
        layout(button.width, 0) { button.place(0, shift - button.height / 2) }
      },
    ) { SessionFolderMenu(name, folders) }
  }
}

@Composable
private fun ThreadListNote(
  text: String,
  modifier: Modifier = Modifier,
  inset: Dp = threadTextInset,
) {
  Text(
    text = text,
    style = ClawTheme.type.caption,
    color = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas),
    modifier = modifier.padding(horizontal = inset),
  )
}

@Composable
private fun ThreadSearchField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = ClawTheme.colors
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }
  BasicTextField(
    value = value,
    onValueChange = onValueChange,
    modifier = modifier.fillMaxWidth().focusRequester(focus).testTag("threads-search"),
    singleLine = true,
    textStyle = ClawTheme.type.row.copy(color = colors.text),
    cursorBrush = SolidColor(colors.text),
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    decorationBox = { field ->
      Row(
        modifier =
          Modifier
            .heightIn(min = ClawTheme.spacing.touchTarget)
            .background(colors.fill, RoundedCornerShape(ClawTheme.radii.rowHighlight))
            .padding(horizontal = ClawTheme.spacing.xs, vertical = ClawTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
      ) {
        ClawIcon(ClawIcons.Search, contentDescription = null, tint = colors.textMuted)
        Box(Modifier.weight(1f)) {
          if (value.isEmpty()) {
            Text(nativeString("Search threads"), style = ClawTheme.type.row, color = colors.captionColorOn(colors.rowBackground(colors.canvas, selected = true)), maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          field()
        }
      }
    },
  )
}

/** Names the status being listed and returns to Active; the default list has no chip. */
@Composable
private fun AppliedStatusChip(
  label: String,
  onClear: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  ClawPillFrame(
    interactionSource = interactionSource,
    modifier =
      modifier
        .testTag("threads-status-filter")
        .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClear),
    color = ClawTheme.colors.fill,
  ) {
    Text(label, style = ClawTheme.type.label)
    ClawIcon(ClawIcons.Close, contentDescription = nativeString("Clear filter"), size = ClawTheme.spacing.iconChevron)
  }
}

/** New chat, floating over a short fade so the rows beneath it dissolve instead of colliding. */
@Composable
private fun NewChatDock(
  creating: Boolean,
  onNewChat: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = ClawTheme.colors
  val fade = with(LocalDensity.current) { 56.dp.toPx() }
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .background(Brush.verticalGradient(0f to colors.canvas.copy(alpha = 0f), 1f to colors.canvas, endY = fade))
        // The keyboard too: a search in this list keeps New chat above it.
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        .padding(start = ClawTheme.spacing.sm, top = ClawTheme.spacing.lg, end = ClawTheme.spacing.sm, bottom = ClawTheme.spacing.xs),
    contentAlignment = Alignment.CenterEnd,
  ) {
    NewChatButton(
      label = nativeString("New chat"),
      creating = creating,
      onClick = onNewChat,
      modifier = Modifier.testTag("threads-new-chat").semantics { if (creating) stateDescription = nativeString("Loading") },
      elevation = if (colors.isDark) 2.dp else 4.dp,
    )
  }
}

internal fun sessionColorLabel(name: String?): String =
  when (name) {
    "red" -> nativeString("Red")
    "blue" -> nativeString("Blue")
    "green" -> nativeString("Green")
    "yellow" -> nativeString("Yellow")
    "purple" -> nativeString("Purple")
    "orange" -> nativeString("Orange")
    "pink" -> nativeString("Pink")
    "cyan" -> nativeString("Cyan")
    else -> nativeString("Default")
  }

@Composable
internal fun SessionTextDialog(
  title: String,
  stateKey: String,
  initialValue: String,
  confirmLabel: String,
  allowEmpty: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var value by rememberSaveable(stateKey) { mutableStateOf(initialValue) }
  val canConfirm = allowEmpty || value.isNotBlank()
  AppAlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ClawTheme.colors.surfaceRaised,
    title = { Text(title, style = ClawTheme.type.section, color = ClawTheme.colors.text) },
    text = {
      OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        singleLine = true,
        label = { Text(if (allowEmpty) nativeString("Name") else nativeString("Folder name")) },
      )
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(value) }, enabled = canConfirm) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(nativeString("Cancel"))
      }
    },
  )
}

internal enum class SessionFilter {
  Recent,
  Current,
  Snoozed,
  Archived,
  All,
  Automations,
}

@Composable
private fun SessionContinuationFooter(
  continuation: SessionBrowserContinuation,
  combined: Boolean,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xxs),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    continuation.errorText()?.let { Text(text = it, style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted) }
    ClawSecondaryButton(
      text = continuation.actionLabel(combined),
      onClick = continuation.onLoad,
      enabled = continuation.status != SessionContinuationStatus.Loading,
    )
  }
}

internal enum class SessionContinuationStatus {
  Ready,
  Loading,
  LoadFailed,
  RefreshFailed,
}

internal data class SessionBrowserContinuation(
  val status: SessionContinuationStatus,
  val partial: Boolean,
  val archived: Boolean,
  val onLoad: () -> Unit,
) {
  fun errorText(): String? =
    when (status) {
      SessionContinuationStatus.Ready, SessionContinuationStatus.Loading -> null
      SessionContinuationStatus.LoadFailed -> nativeString("Could not load more sessions. Try again.")
      SessionContinuationStatus.RefreshFailed -> nativeString("Check the Gateway connection and try again.")
    }

  fun actionLabel(combined: Boolean): String =
    when {
      status == SessionContinuationStatus.Loading -> nativeString("Loading")
      status == SessionContinuationStatus.Ready && !combined -> nativeString("Load more sessions")
      status == SessionContinuationStatus.Ready && archived -> nativeString("Load more archived sessions")
      status == SessionContinuationStatus.Ready -> nativeString("Load more active sessions")
      !combined -> nativeString("Retry")
      archived -> nativeString("Retry archived sessions")
      else -> nativeString("Retry active sessions")
    }
}

private data class SessionBrowserRequest(
  val id: Long,
  val offset: Int?,
  val userStarted: Boolean,
)

internal data class SessionBrowserSearchState(
  val query: String,
  val entries: List<ChatSessionEntry>,
  val loading: Boolean,
  /** No Gateway read has succeeded for this query, so an empty list is not an answer. */
  val unavailable: Boolean = false,
  val continuations: List<SessionBrowserContinuation> = emptyList(),
) {
  val partial get() = continuations.any { it.partial }
}

@Composable
internal fun rememberSessionBrowserView(
  viewModel: MainViewModel,
  sessions: List<ChatSessionEntry>,
  query: String,
  options: SessionViewOptions,
): SessionBrowserSearchState =
  key(options.preview) {
    val first = rememberSessionBrowserSearchState(viewModel, sessions, query, archived = options.status == SessionFilter.Archived)
    if (options.status != SessionFilter.All) {
      first
    } else {
      val archive = rememberSessionBrowserSearchState(viewModel, sessions, query, archived = true)
      first.copy(
        entries = (first.entries + archive.entries.filter { it.archived == true }).distinctBy { it.key },
        loading = first.loading || archive.loading,
        unavailable = first.unavailable || archive.unavailable,
        continuations = first.continuations + archive.continuations,
      )
    }
  }

@Composable
internal fun rememberSessionBrowserSearchState(
  viewModel: MainViewModel,
  sessions: List<ChatSessionEntry>,
  query: String,
  archived: Boolean,
): SessionBrowserSearchState {
  val normalizedQuery = query.trim()
  if (normalizedQuery.isEmpty() && !archived) {
    val hasMore by viewModel.sessionRosterHasMore.collectAsState()
    if (!hasMore) return SessionBrowserSearchState(normalizedQuery, sessions, false)
    val loading by viewModel.sessionRosterLoadingMore.collectAsState()
    val failed by viewModel.sessionRosterLoadFailed.collectAsState()
    val scope = rememberCoroutineScope()
    val continuation =
      SessionBrowserContinuation(
        status =
          when {
            loading -> SessionContinuationStatus.Loading
            failed -> SessionContinuationStatus.LoadFailed
            else -> SessionContinuationStatus.Ready
          },
        partial = true,
        archived = false,
        onLoad = { if (!loading) scope.launch { viewModel.loadMoreChatSessions() } },
      )
    return SessionBrowserSearchState(normalizedQuery, sessions, false, continuations = listOf(continuation))
  }
  val gatewayId by viewModel.activeGatewayStableId.collectAsState()
  val ownerAgentId by viewModel.chatSessionOwnerAgentId.collectAsState()
  val connected by viewModel.isConnected.collectAsState()
  val revision by viewModel.sessionBrowserRevision.collectAsState()
  val defaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
  // Each authenticated operator hello has its own epoch, even at the same Gateway URL.
  val requesterConnection by viewModel.gatewayCatalogRevision.collectAsState()
  return key(gatewayId, requesterConnection, ownerAgentId ?: defaultAgentId, connected, normalizedQuery, archived) {
    var accepted by remember { mutableStateOf<SessionBrowserPage?>(null) }
    var loadedLimit by remember { mutableIntStateOf(SESSION_LIST_FETCH_LIMIT) }
    val nextRequestId = remember { AtomicLong() }
    var activeRequestId by remember { mutableLongStateOf(0L) }
    var request by
      remember(revision) {
        mutableStateOf(SessionBrowserRequest(nextRequestId.incrementAndGet(), offset = null, userStarted = false))
      }
    var loading by remember(revision) { mutableStateOf(true) }
    var failed by remember(revision) { mutableStateOf(false) }

    fun load(offset: Int?) {
      if (loading) return
      loading = true
      failed = false
      request = SessionBrowserRequest(nextRequestId.incrementAndGet(), offset, userStarted = true)
    }
    LaunchedEffect(request.id) {
      val requestId = request.id
      val offset = request.offset
      activeRequestId = requestId
      val limit = if (offset == null) loadedLimit else SESSION_LIST_FETCH_LIMIT
      try {
        if (normalizedQuery.isNotEmpty() && accepted == null) delay(250)
        val page = viewModel.fetchChatSessionPage(search = normalizedQuery, archived = archived, limit = limit, offset = offset)
        if (!isActive || activeRequestId != requestId) return@LaunchedEffect
        if (page == null) {
          failed = true
        } else {
          accepted =
            if (offset == null) {
              page
            } else {
              page.copy(entries = mergeSessionRosterPages(accepted?.entries.orEmpty(), page.entries, navigationOnlyKey = null))
            }
          loadedLimit = maxOf(loadedLimit, (offset ?: 0) + limit)
        }
      } finally {
        if (isActive && activeRequestId == requestId) loading = false
      }
    }

    val window = accepted
    val continuation =
      if (window != null && (window.isTruncated || failed || (loading && request.userStarted))) {
        SessionBrowserContinuation(
          status =
            when {
              loading -> SessionContinuationStatus.Loading
              failed && request.offset == null -> SessionContinuationStatus.RefreshFailed
              failed || window.nextOffset == null -> SessionContinuationStatus.LoadFailed
              else -> SessionContinuationStatus.Ready
            },
          partial = window.isTruncated,
          archived = archived,
          onLoad = { load(if (failed) request.offset else window.nextOffset) },
        )
      } else {
        null
      }
    SessionBrowserSearchState(normalizedQuery, window?.entries.orEmpty(), loading, unavailable = !loading && window == null, continuations = listOfNotNull(continuation))
  }
}

/** A capable Gateway has already ranked the visible pins in the requester's saved order. */
internal fun List<ChatSessionEntry>.sortedForSessionSections(
  personalPins: Boolean,
  comparator: Comparator<ChatSessionEntry>,
): List<ChatSessionEntry> {
  if (!personalPins) return sortedWith(comparator)
  val (pins, others) = partition { it.pinned == true }
  return pins + others.sortedWith(comparator)
}

internal fun resolveSessionBrowserEntries(
  entries: List<ChatSessionEntry>,
  currentSessionKey: String,
  filter: SessionFilter,
  recentFirst: Boolean,
  nowMs: Long = System.currentTimeMillis(),
  personalPins: Boolean = false,
  searchQuery: String = "",
  options: SessionViewOptions? = null,
): List<ChatSessionEntry> {
  val searching = searchQuery.isNotBlank()
  val visible =
    if (options == null || filter == SessionFilter.Automations || filter == SessionFilter.Current) {
      entries
    } else {
      entries.filter {
        when {
          filter == SessionFilter.Recent && it.key == currentSessionKey -> true
          cronSessionDisplayKey.containsMatchIn(it.key.trim().lowercase()) -> options.automations
          isAutomationSession(it) -> options.system || (searching && isActiveMemorySessionKey(it.key))
          else -> true
        }
      }
    }
  val filtered =
    when (filter) {
      SessionFilter.All -> {
        visible
      }

      SessionFilter.Recent -> {
        visible.filter { session ->
          if (options != null) {
            !session.isSnoozed(nowMs) && (session.archived != true || session.key == currentSessionKey)
          } else {
            isSessionVisibleInNavigation(session, currentSessionKey, nowMs) ||
              (searching && session.archived != true && !session.isSnoozed(nowMs) && isActiveMemorySessionKey(session.key))
          }
        }
      }

      SessionFilter.Current -> {
        entries.filter { it.key == currentSessionKey && !it.isSnoozed(nowMs) }
      }

      SessionFilter.Snoozed -> {
        visible.filter { it.archived != true && it.isSnoozed(nowMs) }
      }

      SessionFilter.Automations -> {
        entries.filter { it.archived != true && isAutomationSession(it) }
      }

      // Gate on the entry's own archived flag so a pre-toggle active list can
      // never render with archived-only actions while a refetch is in flight.
      SessionFilter.Archived -> {
        visible.filter { it.archived == true }
      }
    }
  val byActivity = compareBy<ChatSessionEntry> { it.lastActivityAt ?: it.updatedAtMs ?: 0L }
  return filtered.sortedForSessionSections(personalPins, if (recentFirst) byActivity.reversed() else byActivity)
}

private val cronSessionDisplayKey = Regex("^(?:cron:|agent::*[^:]+:+cron:+[^:])")
private val activeMemorySessionDisplayKey = Regex("^agent:[^:]+:(?:.+:)?active-memory:[a-f0-9]{12}$")

internal fun isActiveMemorySessionKey(key: String): Boolean {
  val normalized = key.trim()
  return normalized.getOrNull(normalized.length - 13) == ':' &&
    activeMemorySessionDisplayKey.matches(normalized.lowercase())
}

// Keep the native adapter aligned with src/shared/session-list-visibility.ts and
// the selected-session exception in ui/src/lib/sessions/navigation.ts.
internal fun isSessionVisibleInNavigation(
  session: ChatSessionEntry,
  currentSessionKey: String,
  nowMs: Long = System.currentTimeMillis(),
): Boolean = !session.isSnoozed(nowMs) && (session.key == currentSessionKey || (session.archived != true && !isAutomationSession(session)))

/** Snooze hides a saved pin from the roster rank; it does not remove the preference. */
internal fun PersonalSessionPinAccess.nextSessionPin(
  session: ChatSessionEntry,
  nowMs: Long,
): Boolean? =
  when {
    this !is PersonalSessionPinAccess.Verified || !canEdit(session.sharingRole) -> null
    !session.isSnoozed(nowMs) -> session.pinned != true
    session.key in savedKeys -> false
    else -> null
  }

internal fun canSnoozeSession(session: ChatSessionEntry): Boolean {
  val key = session.key.trim().lowercase()
  val agentKey = key.split(':', limit = 3).takeIf { it.size == 3 && it[0] == "agent" }
  val agentRest = agentKey?.get(2)
  return !session.sessionId.isNullOrBlank() &&
    session.archived != true &&
    session.isMain != true &&
    key !in setOf("main", "global", "unknown") &&
    agentRest != "main"
}

private fun isAutomationSession(session: ChatSessionEntry): Boolean {
  val key = session.key.trim().lowercase()
  if (session.classification == "github-publication" || session.createdSurface == "github-publication") return true
  if (session.classification == "heartbeat" && !cronSessionDisplayKey.containsMatchIn(key)) {
    return session.label.isNullOrBlank() && session.displayName.isNullOrBlank() && session.subject.isNullOrBlank()
  }
  if (
    cronSessionDisplayKey.containsMatchIn(key) ||
    isActiveMemorySessionKey(key) ||
    session.createdActorType == "system"
  ) {
    return true
  }
  return (session.createdVia == "run" || session.createdVia == "internal") &&
    session.createdActorType != "human" &&
    session.label.isNullOrBlank() &&
    session.displayName.isNullOrBlank() &&
    session.subject.isNullOrBlank()
}

private fun ChatSessionEntry.liveAgentStatus(nowMs: Long) = agentStatus?.takeIf { it.expiresAt > nowMs && it.note.isNotBlank() }

/** The last run's error until the person has read it. */
private fun ChatSessionEntry.unreadRunError(): String? {
  val runStatus = status?.trim()?.lowercase()
  val failureAt = endedAt ?: updatedAtMs ?: 0L
  return lastRunError
    ?.trim()
    ?.takeIf { it.isNotEmpty() && (runStatus == "failed" || runStatus == "timeout") && (lastReadAt ?: 0L) < failureAt }
}

/** The observer's headline while it describes the active run, or a finished run nobody has read. */
private fun ChatSessionEntry.observerHeadline(running: Boolean): String? {
  val digest = observerDigest ?: return null
  val digestMatchesActiveRun =
    digest.runId
      ?.trim()
      ?.takeIf(String::isNotEmpty)
      ?.let { runId -> activeRunIds.orEmpty().any { it.trim() == runId } } == true
  val finalDigestUnread = (digest.health == "done" || digest.health == "failed") && (lastReadAt ?: 0L) < digest.updatedAt
  return digest.headline.takeIf { (running && digestMatchesActiveRun) || (!running && finalDigestUnread) }
}

internal fun sessionListSubtitle(
  session: ChatSessionEntry,
  fallback: String? = sessionSourceLabel(session.key),
  nowMs: Long = System.currentTimeMillis(),
  activeRunLabel: String? = null,
): String {
  val agentStatus = session.liveAgentStatus(nowMs)
  val declaredAttention = agentStatus?.takeIf { it.attention != null }?.note
  val runStatus = session.status?.trim()?.lowercase()
  val failedAttention = session.unreadRunError()
  val running = isSessionRunActive(session.hasActiveRun, runStatus)
  val observer = session.observerHeadline(running)
  // Stored queued status can outlive its reservation; this copy describes current waiting.
  val queued = nativeString("Waiting for a concurrency slot").takeIf { running && runStatus == "queued" }
  return declaredAttention ?: failedAttention ?: agentStatus?.note ?: queued ?: observer ?: activeRunLabel?.takeIf { running } ?: fallback.orEmpty()
}

internal data class SessionDescendantState(
  val containsCurrent: Boolean = false,
  val hasRunning: Boolean = false,
  val hasUnread: Boolean = false,
  val hasFailure: Boolean = false,
  val hasAttention: Boolean = false,
) {
  val hasActionableState: Boolean
    get() = containsCurrent || hasRunning || hasUnread || hasFailure || hasAttention

  fun merge(other: SessionDescendantState): SessionDescendantState =
    SessionDescendantState(
      containsCurrent = containsCurrent || other.containsCurrent,
      hasRunning = hasRunning || other.hasRunning,
      hasUnread = hasUnread || other.hasUnread,
      hasFailure = hasFailure || other.hasFailure,
      hasAttention = hasAttention || other.hasAttention,
    )

  fun presentationLabel(): String? = presentationLabels().takeIf { it.isNotEmpty() }?.joinToString(" · ")

  private fun presentationLabels(): List<String> =
    buildList {
      if (hasAttention) add(nativeString("Needs attention"))
      if (hasFailure) add(nativeString("Thread failed"))
      if (containsCurrent) add(nativeString("Current thread"))
      if (hasRunning) add(nativeString("Running"))
      if (hasUnread) add(nativeString("Unread"))
    }
}

internal fun nextSessionStatusExpiry(
  entries: List<ChatSessionEntry>,
  nowMs: Long,
): Long? =
  listOfNotNull(
    entries.mapNotNull { it.agentStatus?.expiresAt }.filter { it > nowMs }.minOrNull(),
    SessionSnooze.nextWakeMs(entries, nowMs),
  ).minOrNull()

internal suspend fun awaitSessionStatusExpiry(
  expiry: Long,
  nowMs: () -> Long = System::currentTimeMillis,
  wait: suspend (Long) -> Unit = { delay(it) },
): Long {
  while (true) {
    val currentTimeMs = nowMs()
    val remainingMs = expiry - currentTimeMs
    if (remainingMs <= 0L) return currentTimeMs
    wait(remainingMs)
  }
}

private val CollapsedSessionKeysSaver =
  Saver<Set<String>, ArrayList<String>>(
    save = { keys -> ArrayList(keys.sorted()) },
    restore = { keys -> keys.toSet() },
  )

/**
 * Child-to-parent links among [entries], shared by Threads and the sidebar so both nest the same
 * sessions. A parent outside [entries] or a link cycle leaves the row at the top level.
 */
internal fun sessionParentLinks(entries: List<ChatSessionEntry>): Map<String, String> {
  val entriesByKey = entries.associateBy { it.key }
  val candidateParents =
    buildMap {
      entries.forEach { entry ->
        // Pinned and filed rows, and rows the Gateway marks as sidebar roots, keep their own place.
        if (entry.pinned == true || !entry.category.isNullOrBlank()) return@forEach
        if (entry.sidebarRoot == true && entry.classification != "subagent" && ":subagent:" !in entry.key) return@forEach
        val parentKey =
          entry.parentSessionKey?.trim()?.takeIf(String::isNotEmpty)
            ?: entry.spawnedBy?.trim()?.takeIf(String::isNotEmpty)
        // Ordinary New chats can retain a settings-inheritance parent without being child sessions.
        if (
          entry.createdVia == "operator" && entry.spawnDepth == 0 &&
          entry.spawnedBy.isNullOrBlank() && entry.worktreeId == null &&
          entry.forkedFromParent != true && entry.classification != "subagent"
        ) {
          return@forEach
        }
        if (parentKey != null && parentKey != entry.key && parentKey in entriesByKey) {
          put(entry.key, parentKey)
        }
      }
    }

  fun hasParentCycle(startKey: String): Boolean {
    val seen = mutableSetOf<String>()
    var key: String? = startKey
    while (key != null) {
      if (!seen.add(key)) return true
      key = candidateParents[key]
    }
    return false
  }

  return candidateParents.filterKeys { key -> !hasParentCycle(key) }
}

/** Immutable row identity retained while a destructive or mutating dialog is open. */
internal data class SessionActionTarget(
  val gatewayStableId: String?,
  val key: String,
  val ownerAgentId: String?,
  val label: String?,
  val displayName: String?,
  val sessionId: String?,
) {
  val stateKey: String = "${gatewayStableId.orEmpty()}:${ownerAgentId.orEmpty()}:$key"

  fun matchesGateway(activeGatewayStableId: String?): Boolean = gatewayStableId == activeGatewayStableId
}

private const val SESSION_ACTION_TARGET_STATE_FIELDS = 11

private val SessionActionTargetSaver =
  Saver<SessionActionTarget?, ArrayList<String>>(
    save = { target -> target?.toSavedState() ?: arrayListOf() },
    restore = ::sessionActionTargetFromSavedState,
  )

internal fun SessionActionTarget.toSavedState(): ArrayList<String> =
  arrayListOf(
    if (gatewayStableId == null) "0" else "1",
    gatewayStableId.orEmpty(),
    key,
    if (ownerAgentId == null) "0" else "1",
    ownerAgentId.orEmpty(),
    if (label == null) "0" else "1",
    label.orEmpty(),
    if (displayName == null) "0" else "1",
    displayName.orEmpty(),
    if (sessionId == null) "0" else "1",
    sessionId.orEmpty(),
  )

internal fun sessionActionTargetFromSavedState(values: List<String>): SessionActionTarget? {
  if (values.size != SESSION_ACTION_TARGET_STATE_FIELDS || values[2].isEmpty()) return null
  return SessionActionTarget(
    gatewayStableId = values[1].takeIf { values[0] == "1" },
    key = values[2],
    ownerAgentId = values[4].takeIf { values[3] == "1" },
    label = values[6].takeIf { values[5] == "1" },
    displayName = values[8].takeIf { values[7] == "1" },
    sessionId = values[10].takeIf { values[9] == "1" },
  )
}

internal fun ChatSessionEntry.toActionTarget(gatewayStableId: String?): SessionActionTarget =
  SessionActionTarget(
    gatewayStableId = gatewayStableId,
    key = key,
    ownerAgentId = ownerAgentId,
    label = label,
    displayName = displayName,
    sessionId = sessionId,
  )

internal enum class SessionEmptyMode {
  Filter,
  Loading,
  SearchLoading,
  Unavailable,
  Incomplete,
  SearchNoMatches,
}

internal fun sessionEmptyMode(
  query: String,
  loading: Boolean,
  unavailable: Boolean = false,
  incomplete: Boolean = false,
): SessionEmptyMode =
  when {
    loading -> if (query.isBlank()) SessionEmptyMode.Loading else SessionEmptyMode.SearchLoading
    unavailable -> SessionEmptyMode.Unavailable
    incomplete -> SessionEmptyMode.Incomplete
    query.isBlank() -> SessionEmptyMode.Filter
    else -> SessionEmptyMode.SearchNoMatches
  }

private fun emptySessionTitle(filter: SessionFilter): String =
  when (filter) {
    SessionFilter.All, SessionFilter.Recent -> nativeString("No threads yet")
    SessionFilter.Current -> nativeString("No current thread")
    SessionFilter.Snoozed -> nativeString("No snoozed threads")
    SessionFilter.Archived -> nativeString("No archived threads")
    SessionFilter.Automations -> nativeString("No automation threads")
  }

private fun emptySessionBody(filter: SessionFilter): String =
  when (filter) {
    SessionFilter.All, SessionFilter.Recent -> nativeString("Start a new conversation and it will show up here.")
    SessionFilter.Current -> nativeString("Open Chat to start or resume the current thread.")
    SessionFilter.Snoozed -> nativeString("Snoozed threads will show up here.")
    SessionFilter.Archived -> nativeString("Archived threads will show up here.")
    SessionFilter.Automations -> nativeString("Automation and system conversations will show up here.")
  }

internal fun relativeSessionTime(
  updatedAtMs: Long,
  nowMs: Long = System.currentTimeMillis(),
): String {
  val deltaMs = (nowMs - updatedAtMs).coerceAtLeast(0L)
  val minutes = deltaMs / 60_000L
  if (minutes < 1) return nativeString("now")
  if (minutes < 60) return nativeString("\${minutes}m", minutes)
  val hours = minutes / 60
  if (hours < 24) return nativeString("\${hours}h", hours)
  val days = hours / 24
  return nativeString("\${days}d", days)
}
