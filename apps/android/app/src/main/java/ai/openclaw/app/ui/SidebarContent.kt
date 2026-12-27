package ai.openclaw.app.ui

import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.SessionCatalog
import ai.openclaw.app.SessionCatalogEntry
import ai.openclaw.app.SessionCatalogState
import ai.openclaw.app.SidebarLayoutMode
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionPatch
import ai.openclaw.app.chat.SIDEBAR_SESSION_PAGE_SIZE
import ai.openclaw.app.chat.SessionSnooze
import ai.openclaw.app.chat.normalizeSidebarSectionOrder
import ai.openclaw.app.defaultSidebarPageOrder
import ai.openclaw.app.defaultSidebarVisiblePages
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.resolveNativeText
import ai.openclaw.app.operatorScopesAllowSessionWrite
import ai.openclaw.app.operatorScopesAllowWrite
import ai.openclaw.app.sanitizeSidebarPageOrder
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawExpandable
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawStatusDot
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.ProviderBrandIcon
import ai.openclaw.app.ui.design.accentInkOn
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineOn
import ai.openclaw.app.ui.design.hairlineStrongOn
import ai.openclaw.app.ui.design.isDark
import ai.openclaw.app.ui.design.rememberClawHaptics
import ai.openclaw.app.ui.design.rememberClawSheetController
import ai.openclaw.app.ui.design.rowBackground
import ai.openclaw.app.ui.design.selection
import ai.openclaw.app.ui.design.selectionMarkerOn
import ai.openclaw.app.ui.design.sessionColorStripe
import ai.openclaw.app.ui.design.sessionRowNeedsDivider
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.sessions.SessionFilterButton
import ai.openclaw.app.ui.sessions.SessionFolderMenu
import ai.openclaw.app.ui.sessions.SessionGrouping
import ai.openclaw.app.ui.sessions.SessionViewOptions
import ai.openclaw.app.ui.sessions.metadataSections
import ai.openclaw.app.ui.sessions.sessionFolderActions
import ai.openclaw.app.ui.sessions.threadsNeedingYou
import ai.openclaw.app.ui.sidebar.SIDEBAR_RECENT_FIRST_LIMIT
import ai.openclaw.app.ui.sidebar.attentionRows
import ai.openclaw.app.ui.sidebar.childrenExpanded
import ai.openclaw.app.ui.sidebar.collapsedChildActivity
import ai.openclaw.app.ui.sidebar.collapsedSectionChildActivity
import ai.openclaw.app.ui.sidebar.defaultSidebarLayoutMode
import ai.openclaw.app.ui.sidebar.descendantsOf
import ai.openclaw.app.ui.sidebar.rootKeyOf
import ai.openclaw.app.ui.sidebar.sidebarRecentFirstSections
import ai.openclaw.app.ui.sidebar.sidebarSectionWindow
import ai.openclaw.app.ui.sidebar.sidebarSessionPresentation
import ai.openclaw.app.ui.sidebar.withDescendants
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Collections
import kotlin.math.sign

internal enum class SidebarSessionDragSource {
  Catalog,
  Pinned,
  Recent,
}

internal fun sidebarSessionPinnedAfterDrag(
  source: SidebarSessionDragSource,
  direction: Int,
  currentlyPinned: Boolean = false,
): Boolean? =
  when {
    source == SidebarSessionDragSource.Catalog && direction < 0 && !currentlyPinned -> true
    source == SidebarSessionDragSource.Catalog && direction > 0 && currentlyPinned -> false
    source == SidebarSessionDragSource.Pinned && direction > 0 -> false
    source == SidebarSessionDragSource.Recent && direction < 0 -> true
    else -> null
  }

internal enum class SidebarDestination(
  val stableId: String,
  val settingsRoute: SettingsRoute? = null,
  val tab: Tab? = null,
  val icon: ImageVector = checkNotNull(settingsRoute).icon,
) {
  Settings(stableId = "settings", settingsRoute = SettingsRoute.Home),
  Work(stableId = "work", tab = Tab.Overview, icon = ClawIcons.Overview),
  Home(stableId = "home", tab = Tab.Chat, icon = ClawIcons.Chat),
  Skills(stableId = "skills", settingsRoute = SettingsRoute.Skills),
  Threads(stableId = "threads", tab = Tab.Sessions, icon = ClawIcons.Threads),
  Agents(stableId = "agents", settingsRoute = SettingsRoute.Agents),
  Automations(stableId = "automations", settingsRoute = SettingsRoute.CronJobs),
  Usage(stableId = "usage", settingsRoute = SettingsRoute.Usage),
  Terminal(stableId = "terminal", settingsRoute = SettingsRoute.Terminal),
  Desktop(stableId = "desktop", settingsRoute = SettingsRoute.Desktop),
}

internal fun SidebarDestination.localizedLabel(): String =
  when (this) {
    SidebarDestination.Work -> nativeString("Overview")
    SidebarDestination.Home -> nativeString("Home")
    SidebarDestination.Threads -> nativeString("Threads")
    else -> checkNotNull(settingsRoute).title.resolveNativeText()
  }

internal fun orderedSidebarDestinations(pageIds: List<String>): List<SidebarDestination> {
  val byId = SidebarDestination.entries.associateBy(SidebarDestination::stableId)
  return sanitizeSidebarPageOrder(pageIds).mapNotNull(byId::get)
}

internal fun moveSidebarDestination(
  pageIds: List<String>,
  destinationId: String,
  direction: Int,
  visiblePageIds: Set<String>? = null,
): List<String> {
  val ordered = orderedSidebarDestinations(pageIds).map(SidebarDestination::stableId).toMutableList()
  if (direction == 0) return ordered
  val visibleOrder = ordered.filter { visiblePageIds == null || it in visiblePageIds }
  val fromIndex = visibleOrder.indexOf(destinationId)
  if (fromIndex < 0) return ordered
  val targetId = visibleOrder.getOrNull(fromIndex + direction.sign) ?: return ordered
  // Swap visible slots so hidden pages keep their positions and never consume a drag step.
  Collections.swap(ordered, ordered.indexOf(destinationId), ordered.indexOf(targetId))
  return ordered
}

internal fun updateSidebarDestinationVisibility(
  visibleIds: List<String>,
  destination: SidebarDestination,
  visible: Boolean,
): List<String> {
  val current = visibleIds.toSet()
  if (!visible && destination.stableId in current && current.size == 1) return visibleIds
  val updated = if (visible) current + destination.stableId else current - destination.stableId
  return SidebarDestination.entries.map(SidebarDestination::stableId).filter(updated::contains)
}

private val agentMainSessionKey = Regex("^agent:[^:]+:main$")

internal fun isHomeSession(
  key: String,
  entry: ChatSessionEntry?,
): Boolean = entry?.isMain == true || key == "main" || agentMainSessionKey.matches(key)

/**
 * Parent links for the sidebar and Overview. Home is a page rather than a listed row, so its
 * children are top-level conversations, as on the web.
 */
internal fun navigationParentLinks(entries: List<ChatSessionEntry>): Map<String, String> {
  val entriesByKey = entries.associateBy { it.key }
  return sessionParentLinks(entries).filterValues { parent -> !isHomeSession(parent, entriesByKey[parent]) }
}

internal fun sessionPresentationTitle(
  session: ChatSessionEntry,
  unnamedTitle: () -> String,
): String =
  session.label?.trim()?.takeIf(String::isNotEmpty)
    ?: session.displayName?.trim()?.takeIf(String::isNotEmpty)
    ?: session.autoLabel?.trim()?.takeIf(String::isNotEmpty)
    ?: session.localFallbackTitle?.trim()?.takeIf(String::isNotEmpty)
    ?: nativeString("New chat").takeIf { session.isDashboardSession() }
    ?: unnamedTitle()

private fun ChatSessionEntry.isDashboardSession(): Boolean {
  if (classification == "dashboard") return true
  val parts = key.split(':', limit = 4)
  return parts.size == 4 && parts[0] == "agent" && parts[2] == "dashboard"
}

internal data class SidebarCatalogWorkspace(
  val stableId: String,
  val label: String,
  val path: String?,
  val sessions: List<SessionCatalogEntry>,
)

internal data class SidebarCatalogHost(
  val stableId: String,
  val label: String,
  val connected: Boolean,
  val errorText: String?,
  val workspaces: List<SidebarCatalogWorkspace>,
  val canLoadMore: Boolean,
)

internal data class SidebarCatalogSection(
  val catalog: SessionCatalog,
  val expanded: Boolean,
)

internal fun sidebarCatalogSections(
  catalogs: List<SessionCatalog>,
  expandedCatalogIds: Collection<String>,
): List<SidebarCatalogSection> =
  catalogs
    .filter { catalog ->
      catalog.canCreateSession ||
        catalog.errorText != null ||
        catalog.hosts.any { host ->
          host.errorText != null || host.nextCursor != null || host.sessions.any { !it.archived }
        }
    }.map { catalog ->
      SidebarCatalogSection(
        catalog = catalog,
        expanded = catalog.id in expandedCatalogIds,
      )
    }

internal fun sidebarCatalogSessionCreationEnabled(
  catalog: SessionCatalog,
  canMutateSessions: Boolean,
): Boolean = catalog.canCreateSession && canMutateSessions

internal fun toggleSidebarExpansion(
  ids: List<String>,
  id: String,
): List<String> = if (id in ids) ids - id else ids + id

internal fun sidebarCatalogRefreshNeeded(
  catalogAgentId: String?,
  selectedAgentId: String?,
  anyCatalogExpanded: Boolean,
  catalogDiscoveryNeeded: Boolean,
): Boolean {
  val normalizedSelectedAgentId = selectedAgentId?.trim()?.takeIf(String::isNotEmpty)
  return catalogAgentId != normalizedSelectedAgentId ||
    anyCatalogExpanded ||
    catalogDiscoveryNeeded
}

internal fun sidebarCatalogHosts(catalogs: List<SessionCatalog>): List<SidebarCatalogHost> =
  catalogs.flatMap { catalog ->
    catalog.hosts.mapNotNull { host ->
      val workspaces =
        host.sessions
          .asSequence()
          .filterNot(SessionCatalogEntry::archived)
          .groupBy { it.cwd?.trim()?.takeIf(String::isNotEmpty) }
          .map { (cwd, sessions) ->
            val normalizedPath = cwd?.replace('\\', '/')?.trimEnd('/')
            val label =
              normalizedPath
                ?.substringAfterLast('/')
                ?.takeIf(String::isNotEmpty)
                ?: nativeString("Other work")
            SidebarCatalogWorkspace(
              stableId = listOf(catalog.id, host.hostId, cwd.orEmpty()).joinToString("::"),
              label = label,
              path = cwd,
              sessions =
                sessions.sortedWith(
                  compareByDescending<SessionCatalogEntry> { it.recencyAt ?: Double.NEGATIVE_INFINITY }
                    .thenBy { it.name ?: it.threadId },
                ),
            )
          }.sortedWith(
            compareBy<SidebarCatalogWorkspace> { it.path == null }
              .thenBy(String.CASE_INSENSITIVE_ORDER, SidebarCatalogWorkspace::label),
          )
      // Android has no archived catalog view; hide a fully filtered host only after pagination is exhausted.
      if (
        workspaces.isEmpty() &&
        host.sessions.isNotEmpty() &&
        host.nextCursor == null &&
        host.errorText.isNullOrBlank()
      ) {
        return@mapNotNull null
      }
      SidebarCatalogHost(
        stableId = listOf(catalog.id, host.hostId).joinToString("::"),
        label = host.label,
        connected = host.connected,
        errorText = host.errorText,
        workspaces = workspaces,
        canLoadMore = host.nextCursor != null,
      )
    }
  }

internal fun sidebarVisibleCatalogSessionKeys(catalogs: List<SessionCatalog>): Set<String> =
  sidebarCatalogHosts(catalogs)
    .asSequence()
    .flatMap { it.workspaces.asSequence() }
    .flatMap { it.sessions.asSequence() }
    .mapNotNull(SessionCatalogEntry::sessionKey)
    .toSet()

internal data class SidebarPalette(
  val background: Color,
  val elevated: Color,
  val selection: Color,
  val text: Color,
  val muted: Color,
  private val selectedMuted: Color,
  /** The bar on a selected row's leading edge, and the spinner. */
  val selectionMarker: Color,
  private val selectedInk: Color,
  val hairline: Color,
) {
  fun caption(selected: Boolean): Color = if (selected) selectedMuted else muted

  fun icon(selected: Boolean): Color = if (selected) selectedInk else muted
}

internal fun sidebarPalette(colors: ClawColors): SidebarPalette {
  val surface = if (colors.isDark) colors.surface else colors.canvas
  val selected = colors.rowBackground(surface, selected = true)
  val chip = colors.fill.compositeOver(surface)
  val selectedChip = colors.fill.compositeOver(selected)
  return SidebarPalette(
    background = surface,
    elevated = colors.surfaceRaised,
    selection = colors.selection,
    text = colors.text,
    muted = colors.captionColorOn(surface),
    selectedMuted = colors.captionColorOn(selected),
    selectionMarker = colors.selectionMarkerOn(listOf(surface, selected, chip, selectedChip)),
    selectedInk = colors.accentInkOn(selected),
    hairline = colors.hairlineOn(surface),
  )
}

internal fun Modifier.sidebarSelection(
  current: Boolean,
  palette: SidebarPalette,
): Modifier =
  if (current) {
    clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
      .background(palette.selection)
      .sessionColorStripe(palette.selectionMarker)
      .semantics { selected = true }
  } else {
    this
  }

@Composable
internal fun OpenClawSidebar(
  viewModel: MainViewModel,
  agents: List<GatewayAgentSummary>,
  selectedAgentId: String?,
  sessions: List<ChatSessionEntry>,
  activeSessionKey: String,
  activeDestination: SidebarDestination?,
  connection: GatewayConnectionDisplay,
  visible: Boolean,
  /** True in the modal drawer, which closes by its scrim, a swipe or Back; false beside the chat. */
  showCloseButton: Boolean,
  onClose: () -> Unit,
  onDragActiveChange: (Boolean) -> Unit,
  onNewSession: () -> Unit,
  onSelectAgent: (String) -> Unit,
  onSelectSession: (ChatSessionEntry) -> Unit,
  onSelectCatalogSession: (SessionCatalogEntry) -> Unit,
  onCreateCatalogSession: (String) -> Unit,
  onSelectDestination: (SidebarDestination) -> Unit,
  onOpenCommand: (() -> Unit)? = null,
  /** Shows the chat that is already selected. [SidebarDestination.Home] would switch to the main chat instead. */
  onOpenChat: () -> Unit,
) {
  val palette = sidebarPalette(ClawTheme.colors)
  var sessionNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
  val scope = rememberCoroutineScope()
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  // Row times only. Snoozes wake on [sessionNowMs], which must not move past a wake before it is handled.
  val rowTimeNowMs by
    produceState(System.currentTimeMillis(), visible, lifecycle) {
      if (!visible) return@produceState
      lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
          value = System.currentTimeMillis()
          delay(60_000L)
        }
      }
    }
  val scrollState = rememberScrollState()
  val agentPicker = agentPickerState(agents, selectedAgentId)
  val options by viewModel.sessionViewOptions.collectAsState()
  val active = options.status == SessionFilter.Recent
  val folders = sessionFolderActions(viewModel, onOpenChat)
  val groupCatalog by viewModel.sessionGroupCatalog.collectAsState()
  val rosterHasMore by viewModel.sessionRosterHasMore.collectAsState()
  val rosterLoadingMore by viewModel.sessionRosterLoadingMore.collectAsState()
  val rosterLoadFailed by viewModel.sessionRosterLoadFailed.collectAsState()
  val questions by viewModel.chatQuestions.collectAsState()
  val approvalInbox by viewModel.execApprovalInbox.collectAsState()
  val defaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
  val gatewayStableId by viewModel.activeGatewayStableId.collectAsState()
  val attentionRequests = remember(questions, approvalInbox, defaultAgentId) { sidebarAttentionRequests(questions, approvalInbox.approvals, defaultAgentId) }

  fun attentionFor(keys: Collection<String>): SidebarAttention? {
    val canonical = keys.mapTo(mutableSetOf()) { sidebarAttentionSessionKey(it, selectedAgentId ?: defaultAgentId) }
    return summarizeSidebarAttention(attentionRequests.filter { it.sessionKey in canonical }, gatewayStableId)
  }
  val catalogState by viewModel.sessionCatalogState.collectAsState()
  val sessionCreating by viewModel.chatSessionCreating.collectAsState()
  val catalogAvailable by viewModel.sessionCatalogAvailable.collectAsState()
  val operatorScopes by viewModel.operatorScopes.collectAsState()
  val canMutateSessions = operatorScopesAllowWrite(operatorScopes)
  val liveSessionsByKey = remember(sessions) { sessions.associateBy(ChatSessionEntry::key) }
  val pageOrder by viewModel.sidebarPageOrder.collectAsState()
  val visiblePageIds by viewModel.sidebarVisiblePages.collectAsState()
  var query by rememberSaveable { mutableStateOf("") }
  var searchVisible by rememberSaveable { mutableStateOf(false) }
  val searchFocus = remember { FocusRequester() }
  var searchFocused by remember { mutableStateOf(false) }
  val restoreSearchFocus = searchVisible && searchFocused && !showCloseButton
  LaunchedEffect(showCloseButton) {
    // Only the previously focused field may reclaim focus after moving out of the modal host.
    if (restoreSearchFocus) searchFocus.requestFocus()
  }
  var morePagesExpanded by rememberSaveable { mutableStateOf(false) }
  // Folding or resizing moves this sidebar between drawer and pane; an unchosen default must not reorganize it.
  val layoutMode = rememberSaveable { defaultSidebarLayoutMode(modalDrawer = showCloseButton) }
  // The quick switcher only arranges everyday chats; a filtered or ungrouped view lists its own matches.
  val layoutApplies = active && options.folders
  val recentFirst = layoutApplies && layoutMode == SidebarLayoutMode.RecentFirst
  val visibleLimits = remember(gatewayStableId, selectedAgentId) { mutableStateMapOf<String, Int>() }
  // Folders the user opened or closed against the layout's default: closed below Recent, open by folder.
  var toggledFolders by rememberSaveable(gatewayStableId, selectedAgentId, recentFirst) { mutableStateOf(emptyList<String>()) }
  var expandedParentKeys by rememberSaveable(gatewayStableId, selectedAgentId) { mutableStateOf(emptyList<String>()) }
  var collapsedParentKeys by rememberSaveable(gatewayStableId, selectedAgentId) { mutableStateOf(emptyList<String>()) }
  var expandedCatalogIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
  var foldersExpanded by rememberSaveable { mutableStateOf(true) }
  var pinnedExpanded by rememberSaveable { mutableStateOf(true) }
  var draggingSession by remember(showCloseButton) { mutableStateOf(false) }
  val rememberedRecentExpanded by viewModel.sidebarRecentExpanded.collectAsState()
  // Only the everyday Recent shelf is remembered; a filtered list opens showing its matches.
  var filteredExpanded by rememberSaveable(options.status) { mutableStateOf(true) }
  val recentExpanded = if (active) rememberedRecentExpanded else filteredExpanded
  var collapsedCatalogHostIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
  var collapsedCatalogWorkspaceIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
  val catalogSections = sidebarCatalogSections(catalogState.catalogs, expandedCatalogIds)
  val anyCatalogExpanded = catalogSections.any(SidebarCatalogSection::expanded)
  val catalogDiscoveryNeeded = catalogSections.isEmpty()
  val catalogRefreshNeeded =
    sidebarCatalogRefreshNeeded(
      catalogAgentId = catalogState.agentId,
      selectedAgentId = selectedAgentId,
      anyCatalogExpanded = anyCatalogExpanded,
      catalogDiscoveryNeeded = catalogDiscoveryNeeded,
    )
  val catalogErrorText = catalogState.errorText
  val catalogSessionKeys = sidebarVisibleCatalogSessionKeys(catalogState.catalogs)
  val gatewayPinAccess by viewModel.personalSessionPinAccess.collectAsState()
  val personalPins = gatewayPinAccess != PersonalSessionPinAccess.Unsupported
  val pinAccess = if (connection.isConnected) gatewayPinAccess else PersonalSessionPinAccess.ReadOnly
  // Canonical debounced gateway search shared with the Sessions browser; the
  // controller falls back to filtering cached rows when the gateway is offline.
  val searchState =
    rememberSessionBrowserView(viewModel, sessions, query, options)
  val searchResults =
    resolveSessionBrowserEntries(
      entries = searchState.entries,
      currentSessionKey = activeSessionKey,
      filter = options.status,
      recentFirst = options.newest,
      nowMs = sessionNowMs,
      personalPins = personalPins && options.folders,
      searchQuery = searchState.query,
      options = options,
    )
  val populatedFolders = searchResults.mapNotNullTo(mutableSetOf()) { it.category?.trim() }
  val recentPresentation =
    sidebarSessionPresentation(
      sessions = searchState.entries,
      filtered = searchResults,
      hideEmpty = options.hideEmpty,
      knownGroups = if (active) folders.names else folders.names.filter(populatedFolders::contains),
      excludedSessionKeys = if (active) catalogSessionKeys else emptySet(),
      status = options.status,
      newest = options.newest,
      currentSessionKey = activeSessionKey,
      nowMs = sessionNowMs,
      personalPins = personalPins,
    )
  val pinnedSessions = recentPresentation.pinned
  val pinHint =
    when {
      !connection.isConnected -> null
      !personalPins -> nativeString("Update the Gateway to change personal session pins.")
      pinAccess == PersonalSessionPinAccess.ReadOnly -> nativeString("Personal pins are read-only here.")
      else -> null
    }
  val selectedSessionKey = activeSessionKey.takeIf { activeDestination == null }
  val activeRootKey = recentPresentation.rootKeyOf(activeSessionKey)
  val selectedCatalogEntry =
    if (selectedSessionKey in catalogSessionKeys && pinnedSessions.none { it.key == selectedSessionKey }) {
      catalogSections
        .asSequence()
        .flatMap { it.catalog.hosts.asSequence() }
        .flatMap { it.sessions.asSequence() }
        .firstOrNull { !it.archived && it.sessionKey == selectedSessionKey }
    } else {
      null
    }

  fun containsSelection(entries: List<ChatSessionEntry>): Boolean = selectedSessionKey != null && entries.any { it.key == activeRootKey }

  val recentRows = if (recentFirst) recentPresentation.recentAcrossFolders else recentPresentation.recent
  val recentFirstWindow = sidebarSectionWindow(recentRows, SIDEBAR_RECENT_FIRST_LIMIT, activeRootKey)
  val attentionAgentId = selectedAgentId ?: defaultAgentId
  val threadAttentionCount =
    remember(sessions, attentionRequests, activeSessionKey, sessionNowMs, attentionAgentId) {
      val waitingKeys = attentionRequests.mapTo(mutableSetOf()) { it.sessionKey }
      threadsNeedingYou(sessions.filter { isSessionVisibleInNavigation(it, activeSessionKey, sessionNowMs) }) {
        sidebarAttentionSessionKey(it.key, it.ownerAgentId ?: attentionAgentId) in waitingKeys
      }
    }
  val groupsByName = recentPresentation.groups.associateBy { it.name }
  val animationsEnabled = rememberSystemAnimationsEnabled()
  val haptics = rememberClawHaptics()
  val sectionOrder =
    normalizeSidebarSectionOrder(
      groupCatalog.sectionOrder,
      recentPresentation.groups.map { it.name },
      if (active && catalogAvailable) catalogSections.map { it.catalog.id } else emptyList(),
    )
  // Recent-first lists Home only as a page, so its row carries the state its chat row would have shown.
  val homeRow = sessions.firstOrNull { recentFirst && isHomeSession(it.key, it) }
  val homeAttention = homeRow?.let { attentionFor(listOf(sidebarAttentionSessionKey(it.key, it.ownerAgentId ?: attentionAgentId))) }
  val homeActivity =
    homeRow
      ?.takeIf { homeAttention == null }
      ?.let { sidebarSessionActivity(it.status, it.lastRunError, it.hasActiveRun, unread = it.unread == true) }

  fun pageBadge(destination: SidebarDestination): (@Composable () -> Unit)? =
    when {
      destination == SidebarDestination.Threads && threadAttentionCount > 0 -> ({ SidebarAttentionCount(threadAttentionCount) })
      destination == SidebarDestination.Home && homeAttention != null -> ({ SidebarAttentionIndicator(homeAttention, palette) })
      destination == SidebarDestination.Home && homeActivity != null -> ({ SidebarSessionActivityIndicator(homeActivity, palette) })
      else -> null
    }
  val desktopObserveAvailable by viewModel.desktopObserveAvailable.collectAsState()
  val orderedPages = orderedSidebarDestinations(pageOrder).filter { it.settingsRoute?.isAvailable(desktopObserveAvailable) != false }
  val visiblePageIdSet = visiblePageIds.toSet()
  val visiblePages = orderedPages.filter { it.stableId in visiblePageIdSet }

  fun movePage(
    destination: SidebarDestination,
    direction: Int,
    visibleOnly: Boolean,
  ): Boolean {
    // Drag and accessibility both recheck authoritative preferences, including back-to-back actions.
    val current = viewModel.sidebarPageOrder.value
    val next =
      moveSidebarDestination(
        pageIds = current,
        destinationId = destination.stableId,
        direction = direction,
        visiblePageIds =
          orderedPages.map(SidebarDestination::stableId).toSet().let { available ->
            if (visibleOnly) available.intersect(viewModel.sidebarVisiblePages.value.toSet()) else available
          },
      )
    if (next == current) return false
    viewModel.setSidebarPageOrder(next)
    return true
  }
  val setSessionPinned: (String, String?, Boolean) -> Unit = { key, ownerAgentId, pinned ->
    scope.launch {
      if (viewModel.patchChatSession(ChatSessionPatch(key = key, ownerAgentId = ownerAgentId, pinned = pinned))) haptics.commit()
    }
  }

  val manageableRows = remember(sessions, searchState.entries, visible) { if (visible) manageableSessionRows(sessions, searchState.entries) else emptyList() }
  val sessionManagement = rememberSessionManagement(viewModel, manageableRows, onMoveToFolder = folders.pick)
  SessionManagementDialogs(sessionManagement)
  val alertSettings = sessionManagement.notificationSettings()
  // The rows below are rebuilt for the other host, so an open menu has lost its anchor.
  LaunchedEffect(showCloseButton) { sessionManagement.closeMenu() }
  val onRowDragActiveChange: (Boolean) -> Unit = { active ->
    draggingSession = active
    if (active) sessionManagement.closeMenu()
    onDragActiveChange(active)
  }

  fun sessionActions(
    session: ChatSessionEntry,
    anchor: String,
    title: String,
  ): SidebarRowActions? {
    if (session.sessionId.isNullOrBlank()) return null
    val enabled = connection.isConnected && operatorScopesAllowSessionWrite(operatorScopes, session.sharingRole)
    return SidebarRowActions(
      onOpen = if (enabled) ({ sessionManagement.openMenu(session, anchor) }) else null,
      accessibility = if (enabled) sessionManagement.rowActions(session, pinAccess, sessionNowMs, alertSettings) else emptyList(),
      sheet = { SidebarSessionActionSheet(sessionManagement, anchor, title) },
    )
  }

  fun childrenOf(
    session: ChatSessionEntry,
    nested: Boolean,
  ): List<ChatSessionEntry> = if (nested) recentPresentation.childrenByParent[session.key].orEmpty() else emptyList()

  fun childrenShown(
    session: ChatSessionEntry,
    nested: Boolean,
  ): Boolean =
    childrenOf(session, nested).isNotEmpty() &&
      recentPresentation.childrenExpanded(session.key, activeSessionKey, expandedParentKeys, collapsedParentKeys)

  /** A folded parent stands in for the open chat it hides. */
  fun rowSelected(
    session: ChatSessionEntry,
    nested: Boolean,
    selectedKey: String?,
  ): Boolean =
    session.key == selectedKey ||
      (
        selectedKey != null && childrenOf(session, nested).isNotEmpty() && !childrenShown(session, nested) &&
          recentPresentation.descendantsOf(session.key).any { it.key == selectedKey }
      )

  @Composable
  fun SessionNode(
    session: ChatSessionEntry,
    depth: Int,
    dragSource: SidebarSessionDragSource?,
    nested: Boolean,
    selectedKey: String?,
    /** The section, then each parent, this occurrence is drawn under. */
    anchorScope: String,
    underPinned: Boolean,
    /** Whether the row after this one and its children is selected; null when they end the section. */
    nextSelected: Boolean?,
  ) {
    // One session can be listed in several sections; only the tapped occurrence may open its menu.
    val anchor = "$anchorScope:${session.key}"
    val children = childrenOf(session, nested)
    val expanded = childrenShown(session, nested)
    val selected = rowSelected(session, nested, selectedKey)
    // Flat search rows stand alone; only a disclosure may carry hidden children's requests.
    val attentionRows = if (nested) recentPresentation.attentionRows(session, expanded) else listOf(session)
    SidebarSessionRow(
      session = session,
      showPreview = options.preview,
      attention = attentionFor(attentionRows.map { sidebarAttentionSessionKey(it.key, it.ownerAgentId ?: selectedAgentId ?: defaultAgentId) }),
      selected = selected,
      showDivider = sessionRowNeedsDivider(selected, if (expanded) rowSelected(children.first(), nested = true, selectedKey) else nextSelected),
      palette = palette,
      nowMs = rowTimeNowMs,
      showPin = session.pinned == true && !underPinned,
      onClick = { onSelectSession(session) },
      onDragCommit =
        if (dragSource != null && pinAccess.nextSessionPin(session, sessionNowMs) != null) {
          { direction ->
            sidebarSessionPinnedAfterDrag(dragSource, direction)?.takeIf { it == pinAccess.nextSessionPin(session, sessionNowMs) }?.let { pinned ->
              setSessionPinned(session.key, session.ownerAgentId, pinned)
            }
          }
        } else {
          null
        },
      onDragActiveChange = if (dragSource == null) ({}) else onRowDragActiveChange,
      depth = depth,
      children =
        children.takeIf { it.isNotEmpty() }?.let {
          SidebarSessionChildren(
            count = it.size,
            expanded = expanded,
            collapsedActivity = recentPresentation.collapsedChildActivity(session.key),
            onToggle = {
              if (expanded) {
                expandedParentKeys = expandedParentKeys - session.key
                collapsedParentKeys = collapsedParentKeys + session.key
              } else {
                collapsedParentKeys = collapsedParentKeys - session.key
                expandedParentKeys = expandedParentKeys + session.key
              }
            },
          )
        },
      actions = sessionActions(session, anchor = anchor, title = sessionPresentationTitle(session) { session.key }),
    )
    // Child rows are reached through their parent; pinning by drag stays a top-level gesture.
    ClawExpandable(expanded, animationsEnabled) {
      Column {
        children.forEachIndexed { index, child ->
          key(child.key) {
            SessionNode(
              child,
              depth + 1,
              dragSource = null,
              nested = true,
              selectedKey = selectedKey,
              anchorScope = anchor,
              underPinned = underPinned,
              nextSelected = children.getOrNull(index + 1)?.let { rowSelected(it, nested = true, selectedKey) } ?: nextSelected,
            )
          }
        }
      }
    }
  }

  @Composable
  fun SessionRows(
    section: String,
    entries: List<ChatSessionEntry>,
    dragSource: SidebarSessionDragSource?,
    nested: Boolean = true,
    selectedKey: String? = selectedSessionKey,
  ) {
    Column {
      entries.forEachIndexed { index, session ->
        key(session.key) {
          SessionNode(
            session,
            depth = 0,
            dragSource = dragSource,
            nested = nested,
            selectedKey = selectedKey,
            anchorScope = section,
            underPinned = dragSource == SidebarSessionDragSource.Pinned,
            nextSelected = entries.getOrNull(index + 1)?.let { rowSelected(it, nested, selectedKey) },
          )
        }
      }
    }
  }
  LaunchedEffect(connection.isConnected, gatewayStableId, selectedAgentId, visible) {
    if (connection.isConnected && visible) {
      viewModel.refreshSessionGroups()
      viewModel.refreshCurrentChatSessionWindow()
    }
  }
  val sectionRows: @Composable (String, List<ChatSessionEntry>, String?) -> Unit = { token, entries, selectedKey ->
    val window = sidebarSectionWindow(entries, visibleLimits[token] ?: SIDEBAR_SESSION_PAGE_SIZE, activeRootKey)
    SessionRows(section = "folder:$token", window.rows, SidebarSessionDragSource.Recent, selectedKey = selectedKey)
    if (window.canShowMore) {
      SidebarActionRow(nativeString("Show more"), ClawIcons.ChevronDown, palette, onClick = {
        visibleLimits[token] = (visibleLimits[token] ?: SIDEBAR_SESSION_PAGE_SIZE) + SIDEBAR_SESSION_PAGE_SIZE
      })
    }
    if (window.canShowLess) {
      SidebarActionRow(nativeString("Show less"), ClawIcons.ArrowUp, palette, onClick = {
        visibleLimits[token] = SIDEBAR_SESSION_PAGE_SIZE
      })
    }
  }

  @Composable
  fun RecentSection() {
    SidebarCollapsibleHeader(
      label = if (active) nativeString("Recent") else nativeString("Ungrouped"),
      selected = !recentExpanded && containsSelection(recentRows),
      attention = if (recentExpanded) null else attentionFor(recentPresentation.withDescendants(recentRows).map { it.key }),
      expanded = recentExpanded,
      palette = palette,
      hiddenActivity = if (recentExpanded) null else recentPresentation.collapsedSectionChildActivity(recentRows),
      onClick = {
        if (active) viewModel.setSidebarRecentExpanded(!viewModel.sidebarRecentExpanded.value) else filteredExpanded = !filteredExpanded
      },
    )
    ClawExpandable(recentExpanded, animationsEnabled) {
      when {
        recentRows.isEmpty() -> {
          Text(
            nativeString("No recent sessions"),
            style = ClawTheme.type.rowCaption.tabularNumerals(),
            color = palette.muted,
            modifier = Modifier.padding(start = sidebarLabelInset, end = ClawTheme.spacing.xs, top = 10.dp, bottom = 10.dp),
          )
        }

        recentFirst -> {
          SessionRows(section = "recent", recentFirstWindow.rows, SidebarSessionDragSource.Recent)
          if (recentFirstWindow.canShowMore || rosterHasMore) {
            SidebarActionRow(nativeString("View all threads"), ClawIcons.ChevronRight, palette, onClick = {
              onSelectDestination(SidebarDestination.Threads)
            })
          }
        }

        else -> {
          sectionRows("ungrouped", recentRows, selectedSessionKey)
        }
      }
    }
  }

  // A root already shown in Recent carries its children's requests and activity there too.
  val shownInRecent = if (recentFirst && recentExpanded) recentFirstWindow.rows.mapTo(mutableSetOf()) { it.key } else emptySet()

  fun folderAttention(
    hidden: List<ChatSessionEntry>,
    catalogKeys: Set<String> = emptySet(),
  ): SidebarAttention? {
    val keys = recentPresentation.withDescendants(hidden).mapTo(mutableSetOf()) { sidebarAttentionSessionKey(it.key, it.ownerAgentId ?: attentionAgentId) }
    keys.addAll(catalogKeys)
    return attentionFor(keys)
  }

  @Composable
  fun FoldersHeading() {
    val label = if (folders.local) nativeString("Folders on this device") else nativeString("Folders")
    val create: @Composable () -> Unit = {
      ClawCircleIconButton(ClawIcons.Plus, nativeString("New folder"), folders.create)
    }
    if (recentFirst) {
      val hidden =
        if (foldersExpanded) {
          emptyList()
        } else {
          (recentPresentation.groups.flatMap { it.entries } + recentPresentation.chatGroups).filterNot { it.key in shownInRecent }
        }
      SidebarCollapsibleHeader(
        label = label,
        attention = if (foldersExpanded) null else folderAttention(hidden, if (catalogAvailable) catalogSessionKeys else emptySet()),
        hiddenActivity = if (foldersExpanded) null else recentPresentation.collapsedSectionChildActivity(hidden),
        expanded = foldersExpanded,
        palette = palette,
        selected = !foldersExpanded && selectedCatalogEntry != null,
        onClick = { foldersExpanded = !foldersExpanded },
        trailingContent = create,
      )
    } else {
      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SidebarSectionTitle(label, palette, Modifier.weight(1f))
        create()
      }
    }
  }

  @Composable
  fun FolderSection(
    token: String,
    label: String,
    entries: List<ChatSessionEntry>,
    trailingContent: (@Composable () -> Unit)? = null,
    iconContent: (@Composable () -> Unit)? = null,
  ) {
    val expanded = (token in toggledFolders) == recentFirst
    // Below Recent a folder lists chats a second time, so Recent alone marks the open chat and what it already shows.
    val hidden = if (expanded) emptyList() else entries.filterNot { it.key in shownInRecent }
    SidebarCollapsibleHeader(
      label = label,
      selected = !recentFirst && !expanded && containsSelection(entries),
      attention = if (expanded) null else folderAttention(hidden),
      expanded = expanded,
      palette = palette,
      iconContent = iconContent,
      trailingContent = trailingContent,
      hiddenActivity = recentPresentation.collapsedSectionChildActivity(hidden),
      // The roster is paged, so an unfinished count says so.
      countLabel = entries.size.toString() + (if (rosterHasMore) "+" else ""),
      onClick = { toggledFolders = toggleSidebarExpansion(toggledFolders, token) },
    )
    ClawExpandable(expanded, animationsEnabled) { sectionRows(token, entries, selectedSessionKey.takeUnless { recentFirst }) }
  }
  LaunchedEffect(
    connection.isConnected,
    selectedAgentId,
    anyCatalogExpanded,
    catalogRefreshNeeded,
    catalogDiscoveryNeeded,
    visible,
    lifecycle,
    catalogAvailable,
  ) {
    if (
      !connection.isConnected ||
      !catalogAvailable ||
      !visible
    ) {
      return@LaunchedEffect
    }
    if (!catalogRefreshNeeded) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      viewModel.refreshSessionCatalog(selectedAgentId)
      viewModel.sessionCatalogState
        .map { state ->
          state.errorText != null ||
            state.catalogs.any { catalog ->
              catalog.errorText != null || catalog.hosts.any { it.errorText != null }
            }
        }.distinctUntilChanged()
        .collectLatest { failed ->
          while (true) {
            delay(if (failed) 30_000L else 120_000L)
            viewModel.refreshSessionCatalog(selectedAgentId)
          }
        }
    }
  }
  val windowWake by viewModel.sessionWindowWake.collectAsState()
  val nextWake =
    listOfNotNull(
      SessionSnooze.nextWake(sessions, sessionNowMs, windowWake),
      SessionSnooze.nextWake(searchState.entries, sessionNowMs, windowWake),
    ).minByOrNull { it.localMs }
  LaunchedEffect(nextWake, personalPins, gatewayStableId, visible, lifecycle) {
    val wake = nextWake ?: return@LaunchedEffect
    if (!visible) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      sessionNowMs = awaitSessionStatusExpiry(wake.localMs)
      if (personalPins) viewModel.refreshChatSessionsAfterWake(wake)
    }
  }
  Column(
    modifier =
      Modifier
        .fillMaxSize()
        .background(palette.background)
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(start = sidebarSidePadding, end = sidebarSidePadding, top = ClawTheme.spacing.xxs),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (agentPicker.selected != null) {
        AgentPicker(
          state = agentPicker,
          onSelectAgent = onSelectAgent,
          modifier = Modifier.weight(1f),
        )
      } else {
        ClawIcon(ClawIcons.OpenClaw, contentDescription = null, tint = palette.muted)
        Text(
          text = "OpenClaw",
          modifier = Modifier.weight(1f).padding(start = 4.dp),
          style = ClawTheme.type.row,
          fontWeight = FontWeight.SemiBold,
          overflow = TextOverflow.Ellipsis,
          color = palette.text,
          maxLines = 1,
        )
      }
      ClawCircleIconButton(
        icon = ClawIcons.Search,
        contentDescription = nativeString(if (searchVisible) "Hide search" else "Search sessions"),
        onClick =
          if (searchVisible) {
            {
              query = ""
              searchVisible = false
            }
          } else {
            // Global search cannot page through a filtered list, so a filtered drawer searches in place.
            onOpenCommand?.takeIf { active } ?: { searchVisible = true }
          },
        modifier = Modifier.testTag("sidebar-search-toggle"),
      )
      SessionFilterButton(options, viewModel::setSessionViewOptions, dotRing = palette.background, sidebar = true)
    }
    if (searchVisible) {
      SidebarSearchField(
        query = query,
        onQueryChange = { query = it },
        palette = palette,
        modifier =
          Modifier
            .padding(top = 4.dp, bottom = 10.dp)
            .focusRequester(searchFocus)
            .onFocusChanged { searchFocused = it.isFocused },
      )
    }

    // Cancel gesture-bearing rows when changing hosts; keep navigation, search and scroll above it.
    key(showCloseButton) {
      Column(
        modifier =
          Modifier
            .weight(1f)
            .fillMaxWidth()
            .scrollEdgeFade(palette.background, top = false, bleed = sidebarSidePadding) { (scrollState.maxValue - scrollState.value).toFloat() }
            .verticalScroll(scrollState),
      ) {
        if (options.modified) {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(options.summary(), Modifier.weight(1f).padding(horizontal = 12.dp), style = ClawTheme.type.caption, color = palette.muted)
            ClawSecondaryButton(text = nativeString("Reset filters"), onClick = {
              query = ""
              viewModel.setSessionViewOptions(SessionViewOptions())
            })
          }
        }
        if (options.status == SessionFilter.All && searchState.unavailable) {
          SidebarCatalogStatus(nativeString("Some sessions could not be loaded."), palette)
        }
        if (searchState.query.isNotEmpty()) {
          SidebarSectionTitle(nativeString("Threads"), palette)
          if (searchResults.isEmpty()) {
            Text(
              text = if (searchState.loading) nativeString("Searching threads") else nativeString("No matching threads"),
              style = ClawTheme.type.rowCaption.tabularNumerals(),
              color = palette.muted,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            )
          } else {
            // Search lists each match once, without pulling in children that did not match.
            SessionRows(section = "search", searchResults, dragSource = null, nested = false)
          }
        } else {
          visiblePages.forEachIndexed { index, destination ->
            key(destination.stableId) {
              SidebarNavigationRow(
                destination = destination,
                selected = destination == activeDestination,
                palette = palette,
                onClick = { onSelectDestination(destination) },
                canMoveUp = index > 0,
                canMoveDown = index < visiblePages.lastIndex,
                onMove = { direction -> movePage(destination, direction, visibleOnly = true) },
                onDragActiveChange = onDragActiveChange,
                badge = pageBadge(destination),
              )
            }
          }
          val morePages = orderedPages - visiblePages.toSet()
          SidebarMorePagesRow(
            expanded = morePagesExpanded,
            selected = !morePagesExpanded && activeDestination in morePages,
            hiddenBadges = if (morePagesExpanded) emptyList() else morePages.mapNotNull(::pageBadge),
            hiddenActivity = homeActivity.takeIf { !morePagesExpanded && SidebarDestination.Home in morePages },
            palette = palette,
            onToggleExpanded = { morePagesExpanded = !morePagesExpanded },
          )
          ClawExpandable(morePagesExpanded, animationsEnabled) {
            morePages.forEach { destination ->
              key(destination.stableId) {
                SidebarNavigationRow(
                  destination = destination,
                  selected = destination == activeDestination,
                  palette = palette,
                  onClick = {
                    // The next opening of the drawer starts at the chats again.
                    if (showCloseButton) morePagesExpanded = false
                    onSelectDestination(destination)
                  },
                  badge = pageBadge(destination),
                )
              }
            }
            SidebarCustomizePagesRow(
              destinations = orderedPages,
              visiblePageIds = visiblePageIdSet,
              palette = palette,
              onVisibilityChange = { destination, visible ->
                viewModel.setSidebarVisiblePages(
                  updateSidebarDestinationVisibility(
                    visibleIds = visiblePageIds,
                    destination = destination,
                    visible = visible,
                  ),
                )
              },
              onMove = { destination, direction -> movePage(destination, direction, visibleOnly = false) },
              onReset = {
                viewModel.setSidebarPageOrder(defaultSidebarPageOrder)
                viewModel.setSidebarVisiblePages(defaultSidebarVisiblePages)
              },
              onDragActiveChange = onDragActiveChange,
            )
          }
          HorizontalDivider(
            modifier = Modifier.padding(vertical = ClawTheme.spacing.xxxs).bleed(sidebarSidePadding).testTag("sidebar-pages-divider"),
            color = palette.hairline,
          )
          if (!recentFirst && options.folders) FoldersHeading()
          if (searchResults.isEmpty() && !layoutApplies) {
            // An unfinished archive may still hold matches; its own row below continues the search.
            if (searchState.continuation?.partial != true) {
              SidebarCatalogStatus(
                if (searchState.loading) {
                  nativeString("Loading threads…")
                } else if (searchState.unavailable) {
                  nativeString("Threads unavailable")
                } else {
                  nativeString("No matching threads")
                },
                palette,
              )
            }
          } else if (options.grouping == SessionGrouping.Project || options.grouping == SessionGrouping.Person) {
            metadataSections(searchResults, options.grouping).forEach { section ->
              SidebarSectionTitle(requireNotNull(section.title), palette)
              SessionRows(section = "metadata:${section.title}", section.entries, dragSource = null, nested = false)
            }
          } else if (!options.folders) {
            SessionRows(section = "all", searchResults, dragSource = null, nested = false)
          } else {
            if (pinnedSessions.isNotEmpty() || draggingSession || pinHint != null) {
              SidebarCollapsibleHeader(
                label = nativeString("Pinned"),
                attention = if (pinnedExpanded) null else attentionFor(recentPresentation.withDescendants(pinnedSessions).map { sidebarAttentionSessionKey(it.key, it.ownerAgentId ?: selectedAgentId ?: defaultAgentId) }),
                expanded = pinnedExpanded,
                palette = palette,
                hiddenActivity = if (pinnedExpanded) null else recentPresentation.collapsedSectionChildActivity(pinnedSessions),
                onClick = { pinnedExpanded = !pinnedExpanded },
                selected = !pinnedExpanded && containsSelection(pinnedSessions),
              )
              ClawExpandable(pinnedExpanded, animationsEnabled) {
                pinHint?.let { SidebarCatalogStatus(it, palette) }
                if (pinnedSessions.isNotEmpty()) SessionRows(section = "pinned", pinnedSessions, SidebarSessionDragSource.Pinned)
              }
            }

            if (recentFirst) {
              RecentSection()
              FoldersHeading()
            }
            for (token in if (!recentFirst) {
              sectionOrder
            } else if (foldersExpanded) {
              sidebarRecentFirstSections(sectionOrder)
            } else {
              emptyList()
            }) {
              key(token) {
                when {
                  token.startsWith("catalog:") -> {
                    val section = catalogSections.firstOrNull { it.catalog.id == token.removePrefix("catalog:") }
                    if (section != null) {
                      val catalog = section.catalog
                      key("catalog:${catalog.id}") {
                        SidebarCollapsibleHeader(
                          label = catalog.label,
                          selected = !section.expanded && selectedCatalogEntry?.catalogId == catalog.id,
                          attention = if (section.expanded) null else attentionFor(sidebarVisibleCatalogSessionKeys(listOf(catalog))),
                          expanded = section.expanded,
                          palette = palette,
                          iconContent = {
                            ProviderBrandIcon(provider = catalog.id, size = ClawTheme.spacing.iconV3)
                          },
                          trailingContent =
                            if (
                              sidebarCatalogSessionCreationEnabled(catalog, canMutateSessions) &&
                              catalogState.continuingEntryId == null
                            ) {
                              {
                                ClawCircleIconButton(
                                  icon = ClawIcons.Plus,
                                  contentDescription = nativeString("New session"),
                                  onClick = { onCreateCatalogSession(catalog.id) },
                                  enabled = !sessionCreating,
                                )
                              }
                            } else {
                              null
                            },
                          onClick = {
                            expandedCatalogIds = toggleSidebarExpansion(expandedCatalogIds, catalog.id)
                          },
                        )
                        ClawExpandable(section.expanded, animationsEnabled) {
                          SidebarSessionCatalog(
                            animationsEnabled = animationsEnabled,
                            attentionFor = ::attentionFor,
                            state = catalogState,
                            catalog = catalog,
                            selectedEntry = selectedCatalogEntry,
                            liveSessionsByKey = liveSessionsByKey,
                            collapsedHostIds = collapsedCatalogHostIds.toSet(),
                            collapsedWorkspaceIds = collapsedCatalogWorkspaceIds.toSet(),
                            palette = palette,
                            onToggleHost = { stableId ->
                              collapsedCatalogHostIds = toggleSidebarExpansion(collapsedCatalogHostIds, stableId)
                            },
                            onToggleWorkspace = { stableId ->
                              collapsedCatalogWorkspaceIds = toggleSidebarExpansion(collapsedCatalogWorkspaceIds, stableId)
                            },
                            onSelectSession = onSelectCatalogSession,
                            onLoadMore = viewModel::loadMoreSessionCatalog,
                            canMutateSessions = canMutateSessions,
                            pinAccess = pinAccess,
                            nowMs = sessionNowMs,
                            rowTimeNowMs = rowTimeNowMs,
                            onPinSession = setSessionPinned,
                            onDragActiveChange = onRowDragActiveChange,
                            sessionActions = ::sessionActions,
                          )
                        }
                      }
                    }
                  }

                  token.startsWith("category:") -> {
                    groupsByName[token.removePrefix("category:")]?.let { group ->
                      FolderSection(token, group.name, group.entries, trailingContent = { SessionFolderMenu(group.name, folders) }) {
                        ClawIcon(ClawIcons.Folder, contentDescription = null, tint = palette.muted)
                      }
                    }
                  }

                  token == "groups" && recentPresentation.chatGroups.isNotEmpty() -> {
                    FolderSection(token, nativeString("Groups"), recentPresentation.chatGroups)
                  }

                  token == "ungrouped" -> {
                    RecentSection()
                  }
                }
              }
            }
            if (active && catalogAvailable) {
              if (catalogState.loading) SidebarCatalogStatus(nativeString("Loading"), palette, progress = true)
              catalogErrorText?.let { SidebarCatalogStatus(it, palette) }
            }
          }
          if (rosterHasMore && options.status != SessionFilter.Archived) {
            if (rosterLoadFailed) {
              SidebarCatalogStatus(nativeString("Could not load more sessions. Try again."), palette)
            }
            SidebarActionRow(
              label = nativeString(if (rosterLoadingMore) "Loading" else "Load more sessions"),
              icon = ClawIcons.ChevronDown,
              palette = palette,
              onClick = { if (!rosterLoadingMore) scope.launch { viewModel.loadMoreChatSessions() } },
            )
          }
        }
        SidebarActionRow(nativeString("View all sessions"), ClawIcons.ChevronRight, palette, onClick = { onSelectDestination(SidebarDestination.Threads) })
        // Archived chats page on their own, with or without a search.
        searchState.continuation?.let { continuation ->
          if (continuation.partial) SidebarCatalogStatus(nativeString("Sorting loaded threads only"), palette)
          continuation.errorText()?.let { SidebarCatalogStatus(it, palette) }
          SidebarActionRow(continuation.actionLabel(), ClawIcons.ChevronDown, palette, onClick = continuation.onLoad)
        }
      }
    }
    SidebarFooter(
      palette = palette,
      settingsSelected = activeDestination == SidebarDestination.Settings,
      creating = sessionCreating,
      onOpenSettings = { onSelectDestination(SidebarDestination.Settings) },
      onNewChat = onNewSession,
    ) {
      SidebarGatewayControl(viewModel, connection, palette) {
        viewModel.openGatewaySettings()
        onClose()
      }
    }
  }
}

private val sidebarSidePadding = 12.dp

/** Where page and section labels start: the row's padding, its icon and the gap after it. */
private val sidebarLabelInset = 44.dp

/** Returns a primitive, unlike `() -> Float`, so reading it while drawing never boxes. */
internal fun interface FloatProvider {
  fun value(): Float
}

/**
 * Dissolves scrolled content into [color] at one edge of its viewport. It only draws, so touches pass through, and it
 * eases out as [hiddenPx], the distance left to scroll past that edge, reaches zero: resting content is never dimmed.
 */
internal fun Modifier.scrollEdgeFade(
  color: Color,
  top: Boolean,
  bleed: Dp = 0.dp,
  hiddenPx: FloatProvider,
): Modifier =
  drawWithCache {
    val fade = 20.dp.toPx()
    val side = bleed.toPx()
    val start = if (top) 0f else size.height - fade
    val clear = color.copy(alpha = 0f)
    val brush = Brush.verticalGradient(if (top) listOf(color, clear) else listOf(clear, color), startY = start, endY = start + fade)
    onDrawWithContent {
      drawContent()
      val strength = (hiddenPx.value() / fade).coerceIn(0f, 1f)
      if (strength > 0f) drawRect(brush, Offset(-side, start), Size(size.width + side * 2, fade), alpha = strength)
    }
  }

/** Widens a child past its parent's side padding, so a rule can span the whole panel. */
private fun Modifier.bleed(side: Dp): Modifier =
  layout { measurable, constraints ->
    val extra = side.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra * 2, maxWidth = constraints.maxWidth + extra * 2))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
  }

/** Discloses the pages without their own row. Selected only while it hides the page that is open. */
@Composable
private fun SidebarMorePagesRow(
  expanded: Boolean,
  selected: Boolean,
  hiddenBadges: List<@Composable () -> Unit>,
  /** Home activity behind this row; announced with the expansion state. */
  hiddenActivity: SidebarSessionActivity?,
  palette: SidebarPalette,
  onToggleExpanded: () -> Unit,
) {
  val expansionState = if (expanded) nativeString("Expanded") else nativeString("Collapsed")
  val activityState = hiddenActivity?.let { sidebarSessionActivityLabel(it) }
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = ClawTheme.spacing.row)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .background(if (selected) palette.selection else Color.Transparent)
        .sessionColorStripe(palette.selectionMarker.takeIf { selected })
        .clickable(role = Role.Button, onClick = onToggleExpanded)
        .semantics {
          this.selected = selected
          stateDescription = listOfNotNull(expansionState, activityState).joinToString(", ")
        }.testTag("sidebar-more-pages")
        // Aligns with the icon and label of the page rows above.
        .padding(horizontal = ClawTheme.spacing.xs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    ClawIcon(ClawIcons.MoreHorizontal, contentDescription = null, tint = palette.icon(selected))
    Text(
      text = nativeString("More…"),
      style = ClawTheme.type.row,
      fontWeight = if (selected) FontWeight.SemiBold else null,
      color = palette.text,
      modifier = Modifier.weight(1f),
      maxLines = 1,
    )
    hiddenBadges.forEach { it() }
    SidebarDisclosureIcon(expanded, palette)
  }
}

/** Last row of the open More list. Edits which pages have a row of their own above it. */
@Composable
private fun SidebarCustomizePagesRow(
  destinations: List<SidebarDestination>,
  visiblePageIds: Set<String>,
  palette: SidebarPalette,
  onVisibilityChange: (SidebarDestination, Boolean) -> Unit,
  onMove: (SidebarDestination, Int) -> Boolean,
  onReset: () -> Unit,
  onDragActiveChange: (Boolean) -> Unit,
) {
  val sheet = rememberClawSheetController()
  SidebarCommandRow(ClawIcons.Pencil, nativeString("Customize pages"), palette, Modifier.testTag("sidebar-pages-menu")) { sheet.open() }
  ClawSheetContainer(controller = sheet, title = nativeString("Customize pages"), doneLabel = nativeString("Done")) { scope ->
    Column(Modifier.padding(horizontal = ClawTheme.spacing.xxs)) {
      destinations.forEachIndexed { index, destination ->
        key(destination.stableId) {
          val visible = destination.stableId in visiblePageIds
          SidebarNavigationRow(
            destination = destination,
            selected = false,
            pinned = visible,
            palette = palette,
            onClick = { scope.update { onVisibilityChange(destination, !visible) } },
            canMoveUp = index > 0,
            canMoveDown = index < destinations.lastIndex,
            onMove = { direction -> onMove(destination, direction) },
            onDragActiveChange = onDragActiveChange,
          )
        }
      }
      HorizontalDivider(modifier = Modifier.padding(horizontal = ClawTheme.spacing.xs, vertical = 6.dp), color = palette.hairline)
      SidebarCommandRow(ClawIcons.Refresh, nativeString("Reset pinned items"), palette) { scope.update(onReset) }
    }
  }
}

/** An action drawn with the icon and label of the page rows around it. */
@Composable
private fun SidebarCommandRow(
  icon: ImageVector,
  label: String,
  palette: SidebarPalette,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = ClawTheme.spacing.row)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = ClawTheme.spacing.xs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    ClawIcon(icon, contentDescription = null, tint = palette.muted)
    Text(
      text = label,
      style = ClawTheme.type.row,
      color = palette.text,
      modifier = Modifier.weight(1f),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** The held occurrence draws its own sheet; a session listed twice must not open two. */
@Composable
private fun SidebarSessionActionSheet(
  state: SessionManagementState,
  anchor: String,
  title: String,
) {
  val target = (state.surface as? SessionManagementSurface.Menu)?.takeIf { it.anchor == anchor }?.target ?: return
  val session = state.current(target) ?: return
  val alertsMuted = target.alertsMuted(session, state.notificationSettings())
  val items = sessionManagementItems(session, state.pinAccess(), System.currentTimeMillis(), alertsMuted, state.canMoveToFolder)
  ClawActionSheet(
    controller = state.sheet,
    title = title,
    subtitle = session.category?.trim()?.takeIf(String::isNotEmpty),
    groups = sessionManagementSheetGroups(items) { state.select(target, it) },
  )
}

@Composable
internal fun SidebarDockButton(
  icon: ImageVector,
  description: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  selected: Boolean = false,
  dot: Color? = null,
) {
  val colors = ClawTheme.colors
  val interactions = remember { MutableInteractionSource() }
  Box(
    modifier =
      modifier
        .size(ClawTheme.spacing.touchTarget)
        .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
        .semantics { if (selected) this.selected = true },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier
          .size(ClawTheme.spacing.dock)
          .clip(CircleShape)
          .background(if (selected) colors.fill else colors.surfaceRaised)
          .border(1.dp, colors.hairlineStrongOn(colors.surfaceRaised), CircleShape)
          .indication(interactions, LocalIndication.current),
      contentAlignment = Alignment.Center,
    ) {
      ClawIcon(icon, description, tint = colors.text)
    }
    if (dot != null) {
      ClawStatusDot(
        color = dot,
        size = 7.dp,
        modifier =
          Modifier
            .align(Alignment.BottomEnd)
            .padding(3.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
            .padding(2.dp),
      )
    }
  }
}

@Composable
private fun SidebarFooter(
  palette: SidebarPalette,
  settingsSelected: Boolean,
  creating: Boolean,
  onOpenSettings: () -> Unit,
  onNewChat: () -> Unit,
  gatewayControl: @Composable () -> Unit,
) {
  val label = nativeString("New chat")
  val width = rememberTextMeasurer().measure(label, ClawTheme.type.label, softWrap = false).size.width
  val newChat: @Composable (Modifier) -> Unit = { modifier ->
    NewChatButton(
      label = label,
      creating = creating,
      onClick = onNewChat,
      modifier = modifier.testTag("sidebar-new-chat").semantics { if (creating) stateDescription = nativeString("Loading") },
    )
  }
  BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = ClawTheme.spacing.xxxs, vertical = ClawTheme.spacing.xs)) {
    val inline = width + with(LocalDensity.current) { (ClawTheme.spacing.touchTarget * 2 + 68.dp).roundToPx() } <= constraints.maxWidth
    Column {
      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SidebarDockButton(ClawIcons.Settings, nativeString("Settings"), onOpenSettings, selected = settingsSelected)
        gatewayControl()
        if (inline) {
          Spacer(Modifier.weight(1f))
          newChat(Modifier)
        }
      }
      if (!inline) newChat(Modifier.align(Alignment.End))
    }
  }
}

@Composable
private fun SidebarSessionCatalog(
  animationsEnabled: Boolean,
  attentionFor: (Collection<String>) -> SidebarAttention?,
  state: SessionCatalogState,
  catalog: SessionCatalog,
  selectedEntry: SessionCatalogEntry?,
  liveSessionsByKey: Map<String, ChatSessionEntry>,
  collapsedHostIds: Set<String>,
  collapsedWorkspaceIds: Set<String>,
  palette: SidebarPalette,
  onToggleHost: (String) -> Unit,
  onToggleWorkspace: (String) -> Unit,
  onSelectSession: (SessionCatalogEntry) -> Unit,
  onLoadMore: (String) -> Unit,
  canMutateSessions: Boolean,
  pinAccess: PersonalSessionPinAccess,
  nowMs: Long,
  rowTimeNowMs: Long,
  onPinSession: (String, String?, Boolean) -> Unit,
  onDragActiveChange: (Boolean) -> Unit,
  sessionActions: (ChatSessionEntry, String, String) -> SidebarRowActions?,
) {
  val hosts = sidebarCatalogHosts(listOf(catalog))
  when {
    hosts.isEmpty() -> {
      SidebarCatalogStatus(catalog.errorText ?: nativeString("No sessions"), palette)
    }

    else -> {
      catalog.errorText?.let { error ->
        SidebarCatalogStatus(error, palette)
      }
      hosts.forEach { host ->
        val hostExpanded = host.stableId !in collapsedHostIds
        val hostSelected = !hostExpanded && host.workspaces.any { selectedEntry in it.sessions }
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .heightIn(min = ClawTheme.spacing.touchTarget)
              .sidebarSelection(hostSelected, palette)
              .clickable(role = Role.Button) { onToggleHost(host.stableId) }
              .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
              .semantics {
                stateDescription = if (hostExpanded) nativeString("Expanded") else nativeString("Collapsed")
              },
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SidebarDisclosureIcon(hostExpanded, palette)
          ClawIcon(
            icon = ClawIcons.Desktop,
            contentDescription = null,
            tint = palette.muted,
            size = 16.dp,
          )
          Text(
            text = host.label,
            style = ClawTheme.type.rowCaption.tabularNumerals(),
            color = palette.caption(hostSelected),
            modifier = Modifier.weight(1f),
            maxLines = 1,
          )
          if (!host.errorText.isNullOrBlank()) {
            ClawIcon(
              icon = ClawIcons.AlertCircle,
              contentDescription = nativeString("Host error"),
              tint = ClawTheme.colors.danger,
              size = 16.dp,
            )
          } else {
            Text(
              text = if (host.connected) host.workspaces.sumOf { it.sessions.size }.toString() else nativeString("Offline"),
              style = ClawTheme.type.rowCaption.tabularNumerals(),
              color = palette.caption(hostSelected),
              maxLines = 1,
            )
          }
          if (!hostExpanded) attentionFor(host.workspaces.flatMap { it.sessions }.mapNotNull { it.sessionKey })?.let { SidebarAttentionIndicator(it, palette) }
        }
        ClawExpandable(hostExpanded, animationsEnabled) {
          host.errorText?.let { SidebarCatalogStatus(it, palette) }
          if (host.workspaces.isEmpty() && host.errorText == null) {
            SidebarCatalogStatus(nativeString("No sessions"), palette)
          }
          host.workspaces.forEach { workspace ->
            val expanded = workspace.stableId !in collapsedWorkspaceIds
            val workspaceSelected = !expanded && selectedEntry in workspace.sessions
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .heightIn(min = ClawTheme.spacing.touchTarget)
                  .sidebarSelection(workspaceSelected, palette)
                  .clickable(role = Role.Button) { onToggleWorkspace(workspace.stableId) }
                  .padding(start = 24.dp, end = 12.dp, top = 7.dp, bottom = 7.dp)
                  .semantics {
                    stateDescription = if (expanded) nativeString("Expanded") else nativeString("Collapsed")
                  },
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              SidebarDisclosureIcon(expanded, palette)
              ClawIcon(
                icon = ClawIcons.Folder,
                contentDescription = null,
                tint = palette.muted,
                size = 16.dp,
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = workspace.label,
                  style = ClawTheme.type.body,
                  color = palette.text,
                  maxLines = 1,
                )
                workspace.path?.takeIf { it != workspace.label }?.let { path ->
                  Text(
                    text = path,
                    style = ClawTheme.type.rowCaption.tabularNumerals(),
                    color = palette.caption(workspaceSelected),
                    maxLines = 1,
                  )
                }
              }
              Text(
                text = workspace.sessions.size.toString(),
                style = ClawTheme.type.rowCaption.tabularNumerals(),
                color = palette.caption(workspaceSelected),
                maxLines = 1,
              )
              if (!expanded) attentionFor(workspace.sessions.mapNotNull { it.sessionKey })?.let { SidebarAttentionIndicator(it, palette) }
            }
            ClawExpandable(expanded, animationsEnabled) {
              workspace.sessions.forEachIndexed { index, session ->
                val liveSession = session.sessionKey?.let(liveSessionsByKey::get)
                SidebarCatalogSessionRow(
                  session = session,
                  attention = session.sessionKey?.let { attentionFor(listOf(sidebarAttentionSessionKey(it, session.agentId ?: state.agentId))) },
                  liveSession = liveSession,
                  selected = session == selectedEntry,
                  showDivider = sessionRowNeedsDivider(session == selectedEntry, workspace.sessions.getOrNull(index + 1)?.let { it == selectedEntry }),
                  continuing = state.continuingEntryId == session.locatorId,
                  selectionEnabled = state.continuingEntryId == null,
                  palette = palette,
                  nowMs = rowTimeNowMs,
                  onClick = { onSelectSession(session) },
                  canMutateSessions = canMutateSessions,
                  nextPinned = liveSession?.let { pinAccess.nextSessionPin(it, nowMs) },
                  onPinSession = onPinSession,
                  onDragActiveChange = onDragActiveChange,
                  sessionActions = sessionActions,
                )
              }
            }
          }
        }
      }
      if (hosts.any(SidebarCatalogHost::canLoadMore)) {
        if (catalog.id in state.loadingMoreCatalogIds) {
          SidebarCatalogStatus(nativeString("Loading more sessions"), palette, progress = true)
        } else {
          SidebarActionRow(
            label = nativeString("Load more"),
            icon = ClawIcons.ChevronDown,
            palette = palette,
            onClick = { onLoadMore(catalog.id) },
          )
        }
      }
    }
  }
}

internal fun sidebarCatalogSessionSelectionEnabled(
  session: SessionCatalogEntry,
  canMutateSessions: Boolean,
): Boolean = session.sessionKey != null || (session.canContinue && canMutateSessions)

@Composable
private fun SidebarCatalogSessionRow(
  session: SessionCatalogEntry,
  attention: SidebarAttention?,
  liveSession: ChatSessionEntry?,
  selected: Boolean,
  showDivider: Boolean,
  continuing: Boolean,
  selectionEnabled: Boolean,
  palette: SidebarPalette,
  nowMs: Long,
  onClick: () -> Unit,
  canMutateSessions: Boolean,
  nextPinned: Boolean?,
  onPinSession: (String, String?, Boolean) -> Unit,
  onDragActiveChange: (Boolean) -> Unit,
  sessionActions: (ChatSessionEntry, String, String) -> SidebarRowActions?,
) {
  val enabled = sidebarCatalogSessionSelectionEnabled(session, canMutateSessions)
  val nativeTitle = session.name?.takeIf(String::isNotBlank) ?: session.threadId
  val title = liveSession?.let { sessionPresentationTitle(it) { nativeTitle } } ?: nativeTitle
  val actions = liveSession?.let { sessionActions(it, "catalog:${session.locatorId}", title) }
  val pinned = liveSession?.pinned == true
  val draggableSession = liveSession?.takeIf { nextPinned != null }
  val activity =
    sidebarSessionActivity(
      // Adopted rows use Gateway state; unadopted catalogs also call their running state "active".
      status =
        if (liveSession != null) {
          liveSession.status
        } else {
          session.status
            .trim()
            .lowercase()
            .let { if (it == "active") "running" else it }
        },
      lastRunError = liveSession?.lastRunError,
      hasActiveRun = liveSession?.hasActiveRun,
      unread = liveSession?.unread == true,
      continuing = continuing,
    )
  val row = sidebarRowState(title, liveSession, activity, attention, selected, nowMs)
  SidebarRowSurface(
    selected = selected,
    stateDescription = listOfNotNull(row.unseenStatus, session.gitBranch).joinToString(", ").ifEmpty { null },
    palette = palette,
    enabled = enabled && selectionEnabled,
    onClick = onClick,
    dragKey = session.locatorId.takeIf { draggableSession != null },
    onDragCommit =
      draggableSession?.let { live ->
        { direction: Int ->
          sidebarSessionPinnedAfterDrag(SidebarSessionDragSource.Catalog, direction, currentlyPinned = nextPinned == false)?.let { requested ->
            onPinSession(live.key, live.ownerAgentId, requested)
          }
        }
      },
    onDragActiveChange = onDragActiveChange,
    contentPadding = sidebarSessionRowPadding(start = 24.dp),
    actions = actions,
    showDivider = showDivider,
  ) {
    SidebarSessionContent(row, palette, activity, attention, pinned, enabled)
  }
}

@Composable
private fun SidebarCatalogStatus(
  text: String,
  palette: SidebarPalette,
  progress: Boolean = false,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(start = sidebarLabelInset, end = ClawTheme.spacing.xs, top = 10.dp, bottom = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (progress) {
      CircularProgressIndicator(
        modifier = Modifier.size(14.dp),
        color = palette.text,
        strokeWidth = 1.67.dp,
      )
    }
    Text(text = text, style = ClawTheme.type.rowCaption.tabularNumerals(), color = palette.muted)
  }
}
