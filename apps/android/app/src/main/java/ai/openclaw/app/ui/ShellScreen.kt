package ai.openclaw.app.ui

import ai.openclaw.app.AppLanguage
import ai.openclaw.app.AppearanceThemeMode
import ai.openclaw.app.BuildConfig
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.GatewayChannelsSummary
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.GatewayConnectionProblem
import ai.openclaw.app.GatewayNodesDevicesSummary
import ai.openclaw.app.HomeDestination
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.R
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.isSessionRunActive
import ai.openclaw.app.currentAppLanguage
import ai.openclaw.app.firstGraphemeOrNull
import ai.openclaw.app.gateway.GatewaySessionRouting
import ai.openclaw.app.gatewayConnectionStatusForDisplay
import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.joinedNativeText
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.i18n.resolveNativeTextResource
import ai.openclaw.app.i18n.verbatimText
import ai.openclaw.app.normalizeMainKey
import ai.openclaw.app.resolveAgentIdFromMainSessionKey
import ai.openclaw.app.ui.design.ClawAgentAvatar
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawFloatingIconButton
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawScaffold
import ai.openclaw.app.ui.design.ClawSessionRow
import ai.openclaw.app.ui.design.ClawSessionRowState
import ai.openclaw.app.ui.design.ClawStatusDot
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.ClawTopBar
import ai.openclaw.app.ui.design.agentAvatarSource
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairline
import ai.openclaw.app.ui.design.rememberClawMotionSpec
import ai.openclaw.app.ui.design.sessionRowNeedsDivider
import ai.openclaw.app.ui.design.surfaceElevation
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.ops.GatewayUpdatesScreen
import ai.openclaw.app.ui.ops.SystemBusynessScreen
import ai.openclaw.app.ui.sessions.SessionTreeEntry
import ai.openclaw.app.ui.talk.TalkHost
import ai.openclaw.app.ui.talk.TalkReturnPill
import ai.openclaw.app.ui.talk.currentTalkState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.window.layout.DisplayFeature
import kotlinx.coroutines.launch
import java.util.Locale

internal enum class Tab {
  Overview,
  Chat,
  Sessions,
  Settings,
  ProvidersModels,
  Files,
  Dashboard,
  GatewayUpdates,
  SystemBusyness,
}

private const val overviewRecentSessionLimit = 50
private const val overviewRecentSessionVisibleLimit = 5

/** Overview, Threads and Settings all put their 56dp bar this far below the safe area. */
internal val topLevelBarInset = 4.dp

/** Leaves the bottom to the list itself, so its rows run under the gesture bar instead of being cut above it. */
@Composable
internal fun topLevelScreenInsets(): WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

/** Lets the last row of such a list scroll clear of the gesture bar. */
@Composable
private fun topLevelListPadding(): PaddingValues = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp)

@Composable
fun ShellScreen(
  viewModel: MainViewModel,
  modifier: Modifier = Modifier,
  features: List<DisplayFeature> = emptyList(),
) {
  val appearanceThemeMode by viewModel.appearanceThemeMode.collectAsState()
  val appearanceThemeFamily by viewModel.appearanceThemeFamily.collectAsState()
  val appearanceAccentArgb by viewModel.appearanceAccentArgb.collectAsState()
  val gatewayAccentArgb by viewModel.gatewayAccentArgb.collectAsState()
  val shellDark = appearanceThemeMode.isDark(systemDark = isSystemInDarkTheme())
  OpenClawSystemBarAppearance(lightAppearance = !shellDark)
  ClawDesignTheme(dark = shellDark, family = appearanceThemeFamily, accentArgb = appearanceAccentArgb ?: gatewayAccentArgb) {
    val nav =
      rememberSaveable(saver = ShellNavigation.Saver) {
        ShellNavigation(activeTab = initialShellTab(eligible = viewModel.initialChatEligible, currentOwnerHasChat = viewModel.takeInitialChat()))
      }
    var commandOpen by rememberSaveable { mutableStateOf(false) }
    val talkActive by viewModel.talkModeEnabled.collectAsState()
    var startTalkRequested by remember { mutableStateOf(false) }
    var showTranscript by rememberSaveable(talkActive) { mutableStateOf(false) }
    val talkStarted by viewModel.talkStartedAtMs.collectAsState()
    val talkExpanded = talkActive && !showTranscript
    val releaseInput = rememberInputRelease()
    LaunchedEffect(talkExpanded) {
      if (talkExpanded) {
        releaseInput()
        commandOpen = false
      }
    }
    var conversationScreenWasActive by rememberSaveable { mutableStateOf(false) }
    val pendingTrust by viewModel.pendingGatewayTrust.collectAsState()
    val gatewayAddition by viewModel.gatewayAdditionRequest.collectAsState()
    FoldAwareContent(
      features = features,
      modifier = modifier.background(ClawTheme.colors.canvas),
      sidebarPanesEnabled = !talkExpanded && !commandOpen && pendingTrust == null,
      tabletopEnabled = !talkExpanded && nav.activeTab == Tab.Chat && !commandOpen && pendingTrust == null,
    ) { foldBounds ->
      val sidebarPanes = foldBounds.sidebar
      val permanentSidebar = sidebarPanes != null
      // Mode changes discard modal operations and their drag state, not the two content slots.
      val sidebarDrawerState = key(permanentSidebar) { rememberDrawerState(initialValue = DrawerValue.Closed) }
      var sidebarRowDragging by remember(sidebarDrawerState) { mutableStateOf(false) }
      val drawerScope = key(sidebarDrawerState) { rememberCoroutineScope() }
      val drawerSpec = rememberClawMotionSpec<Float>(ClawMotion.DrawerDurationMs)
      val openSidebar: () -> Unit = {
        if (!permanentSidebar) {
          releaseInput()
          drawerScope.launch { sidebarDrawerState.moveTo(DrawerValue.Open, drawerSpec) }
        }
      }
      val closeSidebar: () -> Unit = {
        if (!permanentSidebar) {
          drawerScope.launch {
            // Animating a resting drawer moves nothing but would hold Back for the whole duration.
            if (!sidebarDrawerState.isRestingClosed) sidebarDrawerState.moveTo(DrawerValue.Closed, drawerSpec)
          }
        }
      }
      val openChat: () -> Unit = {
        nav.selectTab(Tab.Chat)
        closeSidebar()
      }
      val requestedHomeDestination by viewModel.requestedHomeDestination.collectAsState()
      val runtimeInitialized by viewModel.runtimeInitialized.collectAsState()
      val gatewayAgents by viewModel.gatewayAgents.collectAsState()
      val gatewayDefaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
      val chatSessionOwnerAgentId by viewModel.chatSessionOwnerAgentId.collectAsState()
      val chatSessions by viewModel.chatSessions.collectAsState()
      val chatSessionKey by viewModel.chatSessionKey.collectAsState()
      val mainSessionKey by viewModel.mainSessionKey.collectAsState()
      val selectedAgentId = chatSessionOwnerAgentId ?: gatewayDefaultAgentId
      val homeRouting by viewModel.homeSessionRouting.collectAsState()
      val homeSessionKey = sidebarHomeSessionKey(selectedAgentId, mainSessionKey, homeRouting)
      val gatewayConnectionDisplay by viewModel.gatewayConnectionDisplay.collectAsState()

      LaunchedEffect(requestedHomeDestination) {
        val destination = requestedHomeDestination ?: return@LaunchedEffect
        // HomeDestination is a one-shot command from launch intents and settings
        // actions; consume it after translating to local shell state.
        val route = viewModel.requestedSettingsRoute.value
        val deepLinked = viewModel.takeRequestedChatDeepLink()
        if (route != null) {
          // Detail requests must retain their origin before any top-level tab selection.
          nav.openSettingsRoute(route)
          viewModel.clearRequestedSettingsRoute()
        } else {
          nav.selectTab(
            when (destination) {
              HomeDestination.Connect -> Tab.Overview
              HomeDestination.Chat, HomeDestination.Voice -> Tab.Chat
              HomeDestination.Settings -> Tab.Settings
            },
          )
          if (deepLinked && nav.activeTab == Tab.Chat) {
            viewModel.currentChatDestination()?.let(nav::openDeepLinkedChat)
          }
        }
        closeSidebar()
        viewModel.clearRequestedHomeDestination()
      }

      LaunchedEffect(nav.activeTab, runtimeInitialized) {
        val conversationScreenActive = nav.activeTab == Tab.Chat
        if (conversationScreenActive || conversationScreenWasActive || runtimeInitialized) {
          viewModel.setVoiceScreenActive(conversationScreenActive)
        }
        conversationScreenWasActive = conversationScreenActive
      }

      val pendingConversationNavigations by viewModel.pendingConversationNavigations.collectAsState()
      val windowFocused = LocalWindowInfo.current.isWindowFocused
      val drawerAtRest = permanentSidebar || sidebarDrawerState.isRestingClosed
      val shellUnobstructed =
        !talkExpanded && !commandOpen && pendingTrust == null && gatewayAddition == null &&
          drawerAtRest
      val chatSurfaceVisible = nav.activeTab == Tab.Chat && shellUnobstructed && windowFocused
      // Resume follows onNewIntent, so a tapped notification is already pending before the previous chat counts as read.
      LifecycleResumeEffect(chatSurfaceVisible, requestedHomeDestination, pendingConversationNavigations, runtimeInitialized) {
        viewModel.setChatVisible(chatSurfaceVisible)
        onPauseOrDispose { viewModel.setChatVisible(false) }
      }

      val activeGatewayId by viewModel.activeGatewayStableId.collectAsState()
      LaunchedEffect(activeGatewayId, selectedAgentId, chatSessionKey) {
        // A missing Gateway or agent is still being restored; that proves nothing about the open chat.
        val current = viewModel.currentChatDestination()?.takeIf { it.gatewayId != null } ?: return@LaunchedEffect
        nav.retainChatOrigins(current)
      }
      val returnToChatOrigin: () -> Boolean = {
        val origin = nav.popChatOrigin(viewModel.currentChatDestination())
        if (origin != null) viewModel.switchChatSession(origin.chat.sessionKey, origin.chat.agentId)
        origin != null
      }
      val routeBack =
        rememberPredictiveBackPreview(enabled = shellUnobstructed && nav.activeTab != Tab.Overview) {
          if (!returnToChatOrigin()) nav.back()
        }
      // Material owns Back once fully open; consume it while the drawer is in transit too.
      BackHandler(enabled = !drawerAtRest, onBack = closeSidebar)

      val keyboardController = LocalSoftwareKeyboardController.current

      @OptIn(ExperimentalLayoutApi::class)
      val keyboardOpen = WindowInsets.isImeVisible

      // Back closes an open keyboard before it navigates. The keyboard's own Back callback wins
      // only if it registered after ours; navigation that enables while the keyboard is open, or
      // a keyboard that registers none, would otherwise leave the screen. Joining when the
      // keyboard opens makes this the newest app callback.
      if (keyboardOpen) {
        BackHandler { keyboardController?.hide() }
      }

      LaunchedEffect(commandOpen, pendingTrust, sidebarDrawerState) {
        if (commandOpen || pendingTrust != null) closeSidebar()
      }

      val activeSidebarDestination =
        when (nav.activeTab) {
          Tab.Settings -> SidebarDestination.entries.firstOrNull { it.settingsRoute == nav.settingsRoute } ?: SidebarDestination.Settings
          Tab.Chat -> SidebarDestination.Home.takeIf { chatSessionKey == homeSessionKey || chatSessionKey == "main" }
          Tab.Files -> SidebarDestination.Work
          Tab.Dashboard -> SidebarDestination.Threads
          Tab.ProvidersModels -> SidebarDestination.Settings
          else -> SidebarDestination.entries.first { it.tab == nav.activeTab }
        }
      val selectSidebarDestination: (SidebarDestination) -> Unit = { destination ->
        if (destination == SidebarDestination.Home) {
          viewModel.switchChatSession(homeSessionKey, selectedAgentId)
        }
        val route = destination.settingsRoute
        if (route != null) {
          nav.openSettingsRoute(route)
        } else {
          nav.selectTab(destination.tab ?: error("Missing sidebar route for $destination"))
        }
        closeSidebar()
      }

      Box(modifier = Modifier.fillMaxSize().background(ClawTheme.colors.canvas)) {
        Box(
          Modifier
            .fillMaxSize()
            .releaseInputWhenSidebarOpens(sidebarDrawerState, releaseInput)
            .semantics { if (commandOpen || talkExpanded) hideFromAccessibility() },
        ) {
          SidebarNavigationShell(
            drawerState = sidebarDrawerState,
            sidebarPanes = sidebarPanes,
            sidebarBand = foldBounds.sidebarBand,
            gesturesEnabled = !talkExpanded && !sidebarRowDragging,
            drawerContent = {
              OpenClawSidebar(
                onOpenCommand = { commandOpen = true },
                viewModel = viewModel,
                agents = gatewayAgents,
                selectedAgentId = selectedAgentId,
                sessions = chatSessions,
                activeSessionKey = chatSessionKey,
                activeDestination = activeSidebarDestination,
                connection = gatewayConnectionDisplay,
                visible =
                  !commandOpen && pendingTrust == null &&
                    (permanentSidebar || sidebarDrawerState.isOpen || sidebarDrawerState.targetValue == DrawerValue.Open),
                showCloseButton = !permanentSidebar,
                onClose = closeSidebar,
                onDragActiveChange = { sidebarRowDragging = it },
                onNewSession = {
                  viewModel.startNewChat(worktree = false)
                  openChat()
                },
                onSelectAgent = { agentId ->
                  viewModel.selectChatAgent(agentId)
                  openChat()
                },
                onSelectSession = { session ->
                  viewModel.switchChatSession(session.key, session.ownerAgentId)
                  openChat()
                },
                onSelectCatalogSession = { session ->
                  viewModel.continueSessionCatalogEntry(session) { continued ->
                    if (continued) openChat()
                  }
                },
                onCreateCatalogSession = { catalogId ->
                  openChat()
                  viewModel.createSessionCatalogEntry(catalogId)
                },
                onSelectDestination = selectSidebarDestination,
                onOpenChat = openChat,
              )
            },
          ) {
            Column(Modifier.fillMaxSize().predictiveBackPreview(routeBack)) {
              Box(Modifier.weight(1f)) {
                when (nav.activeTab) {
                  Tab.Overview -> {
                    OverviewScreen(
                      viewModel = viewModel,
                      showSidebarButton = !permanentSidebar,
                      onOpenSidebar = openSidebar,
                      onSelectTab = nav::selectTab,
                      onTalk = {
                        nav.selectTab(Tab.Chat)
                        showTranscript = false
                        startTalkRequested = !talkActive
                      },
                      onOpenSettingsRoute = nav::openSettingsRoute,
                      onOpenCommand = { commandOpen = true },
                    )
                  }

                  Tab.Chat -> {
                    UnifiedChatShellScreen(
                      viewModel = viewModel,
                      tabletopPanes = foldBounds.tabletop,
                      features = features,
                      showSidebarButton = !permanentSidebar,
                      onOpenSidebar = openSidebar,
                      onOpenDashboard = nav::openSessionDashboard,
                      onOpenGatewaySettings = { nav.openSettingsRoute(SettingsRoute.Gateway) },
                      onOpenProvidersModels = { nav.openDetailTab(Tab.ProvidersModels) },
                      allowDesktopHandoffPresentation = shellUnobstructed,
                      startTalkRequested = startTalkRequested,
                      consumeStartTalk = { startTalkRequested = false },
                      minimizedTalkStart = talkStarted.takeIf { talkActive && showTranscript },
                      onReturnToTalk = { showTranscript = false },
                      chatOrigin = nav.chatOrigin,
                      onReturnToOrigin = { returnToChatOrigin() },
                      onChatParentResolved = if (nav.awaitsChatParent) nav::adoptChatParent else null,
                      onOpenLinkedChat = { origin, chat ->
                        nav.openLinkedChat(origin, chat)
                        viewModel.switchChatSession(chat.sessionKey, chat.agentId)
                      },
                    )
                  }

                  Tab.ProvidersModels -> {
                    ProvidersModelsScreen(
                      viewModel = viewModel,
                      onBack = nav::back,
                    )
                  }

                  Tab.Sessions -> {
                    SessionsScreen(
                      onOpenCommand = { commandOpen = true },
                      viewModel = viewModel,
                      showSidebarButton = !permanentSidebar,
                      onOpenSidebar = openSidebar,
                      onOpenChat = { nav.selectTab(Tab.Chat) },
                    )
                  }

                  Tab.Files -> {
                    WorkspaceFilesScreen(
                      viewModel = viewModel,
                      onBack = nav::back,
                    )
                  }

                  Tab.Dashboard -> {
                    SessionDashboardScreen(
                      viewModel = viewModel,
                      sessionKey = nav.dashboardSessionKey,
                      onBack = nav::back,
                    )
                  }

                  Tab.GatewayUpdates -> {
                    GatewayUpdatesScreen(viewModel, nav::back)
                  }

                  Tab.SystemBusyness -> {
                    SystemBusynessScreen(viewModel, nav::back)
                  }

                  Tab.Settings -> {
                    SettingsShellScreen(
                      viewModel = viewModel,
                      route = nav.settingsRoute,
                      showSidebarButton = !permanentSidebar,
                      onOpenSidebar = openSidebar,
                      onRouteChange = nav::openSettingsRouteFromHome,
                      onOpenUpdates = { nav.openDetailTab(Tab.GatewayUpdates) },
                      onBack = nav::back,
                      onOpenCommand = { commandOpen = true },
                    )
                  }
                }
              }
              if (talkActive && showTranscript && nav.activeTab != Tab.Chat) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                  TalkReturnPill(currentTalkState(viewModel), talkStarted, { showTranscript = false }) { viewModel.setTalkModeEnabled(false) }
                }
              }
            }
          }
        }
        TalkHost(
          viewModel = viewModel,
          enabled = talkActive,
          expanded = talkExpanded,
          started = talkStarted,
          onReturnToTalk = {
            showTranscript = false
            closeSidebar()
          },
          onShowChat = {
            nav.selectTab(Tab.Chat)
            showTranscript = true
            closeSidebar()
          },
        )

        if (commandOpen) {
          CommandPalette(
            viewModel = viewModel,
            onDismiss = { commandOpen = false },
            onOpen = { action ->
              when (action) {
                CommandAction.Chat, CommandAction.Voice -> {
                  nav.selectTab(Tab.Chat)
                }

                CommandAction.Sessions -> {
                  nav.openDetailTab(Tab.Sessions)
                }

                is CommandAction.Settings -> {
                  when {
                    // Keep the provider command on its standalone screen; entering
                    // Settings detail would also start the Home summary refreshes.
                    action.route == SettingsRoute.ProvidersModels -> nav.openDetailTab(Tab.ProvidersModels)

                    action.route != SettingsRoute.Home && nav.activeTab == Tab.Settings && nav.settingsRoute == SettingsRoute.Home -> nav.openSettingsRouteFromHome(action.route)

                    else -> nav.openSettingsRoute(action.route)
                  }
                }
              }
              commandOpen = false
            },
            onOpenSession = { sessionKey, ownerAgentId ->
              viewModel.switchChatSession(sessionKey, ownerAgentId)
              nav.selectTab(Tab.Chat)
              commandOpen = false
            },
          )
        }

        gatewayAddition?.let { request ->
          key(request) { GatewayAdditionDialog(viewModel, request) }
        }

        pendingTrust?.let { prompt ->
          // Gateway certificate trust is modal across the shell so navigation
          // cannot hide a changed TLS identity prompt.
          GatewayTrustDialog(
            prompt = prompt,
            confirmLabel = stringResource(R.string.trust_and_continue),
            cancelLabel = stringResource(R.string.cancel),
            onAccept = { viewModel.acceptGatewayTrustPrompt(prompt, it) },
            onUseSystemTrust = { viewModel.useSystemGatewayTrustPrompt(prompt) },
            onDecline = { viewModel.declineGatewayTrustPrompt(prompt) },
          )
        }
      }
    }
  }
}

@Composable
private fun OverviewScreen(
  viewModel: MainViewModel,
  showSidebarButton: Boolean,
  onOpenSidebar: () -> Unit,
  onSelectTab: (Tab) -> Unit,
  onTalk: () -> Unit,
  onOpenSettingsRoute: (SettingsRoute) -> Unit,
  onOpenCommand: () -> Unit,
) {
  val sessions by viewModel.chatSessions.collectAsState()
  val pendingRunCount by viewModel.pendingRunCount.collectAsState()
  val activeSessionKey by viewModel.chatSessionKey.collectAsState()
  val workingCount =
    remember(sessions, activeSessionKey, pendingRunCount) {
      overviewWorkingCount(sessions, activeSessionKey, pendingRunCount)
    }
  val gatewayConnectionDisplay by viewModel.gatewayConnectionDisplay.collectAsState()
  val isConnected = gatewayConnectionDisplay.isConnected
  val models by viewModel.providerModelCatalog.collectAsState()
  val providers by viewModel.modelAuthProviders.collectAsState()
  val approvalInbox by viewModel.execApprovalInbox.collectAsState()
  val pendingToolCalls by viewModel.chatPendingToolCalls.collectAsState()
  val cronStatus by viewModel.cronStatus.collectAsState()
  val nodesDevicesSummary by viewModel.nodesDevicesSummary.collectAsState()
  val channelsState by viewModel.channelsState.collectAsState()
  val channelsSummary = channelsState.summary
  val agents by viewModel.gatewayAgents.collectAsState()
  val defaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
  val selectedAgentId by viewModel.chatSessionOwnerAgentId.collectAsState()
  val activeAgentId = overviewActiveAgentId(selectedAgentId = selectedAgentId, defaultAgentId = defaultAgentId)
  val providerRows = providerRows(providers = providers, models = models)
  val readyProviderCount = providerRows.count { it.ready }
  val unknownProviderCount = providerRows.count { it.availability == ProviderAvailability.Unknown }
  val pendingApprovalsCount = approvalInbox.approvals.size + pendingToolCalls.size
  val attentionRows =
    homeAttentionRows(
      isConnected = isConnected,
      pendingApprovals = pendingApprovalsCount,
      channelsSummary = channelsSummary,
      nodesDevicesSummary = nodesDevicesSummary,
      readyProviderCount = readyProviderCount,
      unknownProviderCount = unknownProviderCount,
    )
  val questions by viewModel.chatQuestions.collectAsState()
  val pendingQuestions =
    remember(questions, defaultAgentId) {
      sidebarAttentionRequests(questions, emptyList(), defaultAgentId).size
    }
  val activeAgentName = overviewAgentName(agents = agents, defaultAgentId = activeAgentId)
  val activeAgentBadge = overviewAgentBadgeText(agents = agents, defaultAgentId = activeAgentId)
  val activeAgentAvatar = overviewAgent(agents = agents, defaultAgentId = activeAgentId)?.let(::agentAvatarSource)
  val overviewSessions = remember(sessions) { overviewRecentSessions(sessions) }
  val candidateRecentRows =
    remember(overviewSessions, channelsSummary) {
      overviewRecentSessionRows(sessions = overviewSessions, channelsSummary = channelsSummary)
    }
  var recentRows by remember { mutableStateOf<List<RecentSessionListItem>>(emptyList()) }
  val visibleRecentRows = recentRows.ifEmpty { candidateRecentRows }
  val workspaceRows =
    overviewWorkspaceRows(
      isConnected = isConnected,
      nodesDevicesSummary = nodesDevicesSummary,
      pendingApprovals = pendingApprovalsCount,
      cronJobCount = cronStatus.jobs,
      attentionRows = attentionRows,
    )

  LaunchedEffect(candidateRecentRows) {
    recentRows =
      stableOverviewRecentRows(
        previousRows = recentRows,
        candidateRows = candidateRecentRows,
      )
  }

  SettingsRefreshOnConnect(isConnected) {
    viewModel.refreshChatSessions(limit = 20)
    viewModel.refreshAgents()
    viewModel.refreshModelCatalog()
    viewModel.refreshProviderModels()
    viewModel.refreshCronJobs()
    viewModel.refreshNodesDevices()
    viewModel.refreshChannels()
    viewModel.refreshExecApprovals()
  }

  ClawScaffold(contentPadding = PaddingValues(top = topLevelBarInset), contentWindowInsets = topLevelScreenInsets()) {
    Column {
      ClawTopBar(
        title = nativeString("Overview"),
        titleStyle = ClawTheme.type.display,
        wrapTitle = true,
        navigation = {
          if (showSidebarButton) {
            ClawFloatingIconButton(
              icon = ClawIcons.MenuTwoLine,
              contentDescription = nativeString("Show Sidebar"),
              onClick = onOpenSidebar,
              modifier = Modifier.testTag("sidebar-open-overview"),
            )
          }
        },
        actions = {
          ClawFloatingIconButton(icon = ClawIcons.Search, contentDescription = nativeString("Search"), onClick = onOpenCommand)
        },
      )
      LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = topLevelListPadding()) {
        item {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = nativeString("Open agents")) { onOpenSettingsRoute(SettingsRoute.Agents) }
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier =
                Modifier
                  .size(48.dp)
                  .clip(CircleShape)
                  .background(ClawTheme.colors.fill)
                  .clearAndSetSemantics { },
              contentAlignment = Alignment.Center,
            ) {
              ClawAgentAvatar(source = activeAgentAvatar, size = 48.dp) {
                Text(activeAgentBadge, style = ClawTheme.type.title, color = ClawTheme.colors.text, maxLines = 1)
              }
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(text = activeAgentName, style = ClawTheme.type.title, color = ClawTheme.colors.text)
              Text(
                text = overviewAgentActivityText(isConnected, workingCount, pendingApprovalsCount + pendingQuestions),
                style = ClawTheme.type.body.tabularNumerals(),
                color = ClawTheme.colors.captionColor,
              )
            }
          }
          OverviewActions(onOpenChat = { onSelectTab(Tab.Chat) }, onTalk = onTalk)
        }
        item {
          ClawGroupedCard(
            header = nativeString("Workspace"),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp),
          ) {
            workspaceRows.forEach { row ->
              val online = row.settingsRoute == SettingsRoute.Gateway && isConnected
              ClawGroupedRow(
                title = row.title,
                icon = row.icon,
                value = row.value.takeUnless { online },
                needsAttention = row.settingsRoute == SettingsRoute.Approvals && isConnected && pendingApprovalsCount > 0,
                onClick = {
                  val route = row.settingsRoute
                  if (route != null) onOpenSettingsRoute(route) else onSelectTab(Tab.Files)
                },
                trailing = if (online) ({ OnlineStatus(row.value.orEmpty()) }) else null,
              )
            }
          }
        }
        item {
          Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.Bottom,
          ) {
            Text(
              nativeString("Recent"),
              modifier = Modifier.weight(1f).padding(bottom = 8.dp).semantics { heading() },
              style = ClawTheme.type.sectionQuiet,
              color = ClawTheme.colors.captionColor,
            )
            Text(
              nativeString("All threads"),
              modifier =
                Modifier
                  .clickable(role = Role.Button) { onSelectTab(Tab.Sessions) }
                  .heightIn(min = ClawTheme.spacing.touchTarget)
                  .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
              style = ClawTheme.type.sectionQuiet,
              color = ClawTheme.colors.text,
            )
          }
          ClawGroupedCard(modifier = Modifier.padding(horizontal = 16.dp).testTag("overview-recent")) {
            // The card trims this much from its first child, where its own rows keep their divider.
            Spacer(Modifier.height(1.dp))
            if (visibleRecentRows.isEmpty()) {
              Text(
                nativeString("No recent threads"),
                modifier = Modifier.padding(horizontal = ClawTheme.spacing.sm, vertical = 14.dp),
                style = ClawTheme.type.body,
                color = ClawTheme.colors.captionColor,
              )
            }
            visibleRecentRows.forEachIndexed { index, row ->
              key(row.key) {
                ClawSessionRow(
                  state = row.state,
                  surface = ClawTheme.colors.surface,
                  onClick = {
                    viewModel.switchChatSession(row.key, row.ownerAgentId)
                    onSelectTab(Tab.Chat)
                  },
                  showDivider = sessionRowNeedsDivider(row.state.selected, visibleRecentRows.getOrNull(index + 1)?.state?.selected),
                  // With the row's own padding, titles line up with the icons in the card above.
                  edgeInset = ClawTheme.spacing.xxxs,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun OnlineStatus(label: String) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    ClawStatusDot(ClawTheme.colors.success, modifier = Modifier.testTag("overview-gateway-online"))
    Text(text = label, modifier = Modifier.weight(1f, fill = false), style = ClawTheme.type.body, color = ClawTheme.colors.captionColor)
    ClawIcon(ClawIcons.ChevronRight, contentDescription = null, size = ClawTheme.spacing.iconChevron, tint = ClawTheme.colors.captionColor)
  }
}

@Composable
private fun OverviewActions(
  onOpenChat: () -> Unit,
  onTalk: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    ClawPrimaryButton(
      text = nativeString("Resume chat"),
      onClick = onOpenChat,
      modifier = Modifier.weight(1.6f).fillMaxHeight(),
      shape = CircleShape,
    )
    Surface(
      onClick = onTalk,
      modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = ClawTheme.spacing.touchTarget),
      shape = CircleShape,
      color = ClawTheme.colors.surface,
      contentColor = ClawTheme.colors.text,
      shadowElevation = ClawTheme.colors.surfaceElevation,
      border = BorderStroke(1.dp, ClawTheme.colors.hairline),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
      ) {
        ClawIcon(ClawIcons.Waveform, contentDescription = null, size = 18.dp, tint = ClawTheme.colors.text)
        Text(text = nativeString("Talk"), style = ClawTheme.type.label)
      }
    }
  }
}

internal fun localizedUppercase(
  value: String,
  languageTag: String?,
  fallbackLocale: Locale = Locale.getDefault(),
): String = value.uppercase(languageTag?.let(Locale::forLanguageTag) ?: fallbackLocale)

internal fun localizedInitial(
  value: String,
  languageTag: String?,
  fallbackLocale: Locale = Locale.getDefault(),
): String? = value.firstGraphemeOrNull()?.let { localizedUppercase(it, languageTag, fallbackLocale) }

@Composable
internal fun UppercaseSectionLabel(
  title: String,
  verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
  horizontalArrangement: Arrangement.Horizontal = Arrangement.SpaceBetween,
  action: @Composable () -> Unit = {},
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = verticalAlignment,
    horizontalArrangement = horizontalArrangement,
  ) {
    Text(
      text = localizedUppercase(title, currentAppLanguage().languageTag),
      style = ClawTheme.type.caption,
      color = ClawTheme.colors.textMuted,
    )
    action()
  }
}

/** Top-level sessions only, ranked by their newest child; child sessions are reached through their parent. */
internal fun overviewRecentSessions(sessions: List<ChatSessionEntry>): List<ChatSessionEntry> {
  val visibleSessions = sessions.filterNot { isActiveMemorySessionKey(it.key) }
  val parentByKey = navigationParentLinks(visibleSessions)
  val threadActivity = mutableMapOf<String, Long>()
  visibleSessions.forEach { session ->
    val activity = session.lastActivityAt ?: session.updatedAtMs ?: Long.MIN_VALUE
    var root = session.key
    while (true) root = parentByKey[root] ?: break
    threadActivity[root] = maxOf(threadActivity[root] ?: Long.MIN_VALUE, activity)
  }
  return visibleSessions
    .filter { it.key !in parentByKey }
    .sortedWith(
      compareByDescending<ChatSessionEntry> { threadActivity[it.key] ?: Long.MIN_VALUE }
        .thenByDescending { it.lastActivityAt ?: it.updatedAtMs ?: Long.MIN_VALUE }
        .thenBy { it.key },
    ).distinctBy(ChatSessionEntry::key)
    .take(overviewRecentSessionLimit)
}

internal data class OverviewWorkspaceRow(
  val title: String,
  val value: String?,
  val icon: ImageVector,
  val settingsRoute: SettingsRoute?,
)

internal fun overviewWorkspaceRows(
  isConnected: Boolean,
  nodesDevicesSummary: GatewayNodesDevicesSummary,
  pendingApprovals: Int,
  cronJobCount: Int,
  attentionRows: List<HomeAttentionRow>,
): List<OverviewWorkspaceRow> {
  val onlineNodes = nodesDevicesSummary.nodes.count { it.connected }
  val nodeCount = nodesDevicesSummary.nodes.size
  val offline = nativeString("Offline").takeUnless { isConnected }
  val nodes =
    when {
      nodesDevicesSummary.hasNodeCapabilityApprovalPending() -> nativeString("Review node access")
      nodesDevicesSummary.pendingDevices.isNotEmpty() || (nodeCount == 0 && nodesDevicesSummary.pairedDevices.isNotEmpty()) -> nodesDevicesSummaryText(nodesDevicesSummary)
      nodeCount == 0 -> nativeString("None paired")
      onlineNodes == nodeCount -> nativeString("\$onlineNodes online", onlineNodes)
      else -> nativeString("\$onlineNodes of \$nodeCount online", onlineNodes, nodeCount)
    }
  return buildList {
    add(
      OverviewWorkspaceRow(
        nativeString("Approvals"),
        if (!isConnected) {
          null
        } else if (pendingApprovals == 0) {
          nativeString("None")
        } else {
          nativeString("\$pendingApprovals waiting", pendingApprovals)
        },
        ClawIcons.Approvals,
        SettingsRoute.Approvals,
      ),
    )
    add(OverviewWorkspaceRow(nativeString("Gateway"), offline ?: nativeString("Online"), ClawIcons.Gateway, SettingsRoute.Gateway))
    add(OverviewWorkspaceRow(nativeString("Nodes"), nodes.takeIf { isConnected }, ClawIcons.Devices, SettingsRoute.NodesDevices))
    add(OverviewWorkspaceRow(nativeString("Automations"), cronJobsSummary(cronJobCount).takeIf { isConnected }, ClawIcons.Automations, SettingsRoute.CronJobs))
    add(OverviewWorkspaceRow(nativeString("Files"), null, ClawIcons.Folder, null))
    attentionRows.filter { it.settingsRoute == SettingsRoute.Channels || it.settingsRoute == SettingsRoute.ProvidersModels }.forEach { row ->
      add(OverviewWorkspaceRow(row.title, row.subtitle, row.settingsRoute.icon, row.settingsRoute))
    }
  }
}

internal fun overviewActiveAgentId(
  selectedAgentId: String?,
  defaultAgentId: String?,
): String? = selectedAgentId?.trim()?.takeIf(String::isNotEmpty) ?: defaultAgentId

internal fun overviewAgentName(
  agents: List<GatewayAgentSummary>,
  defaultAgentId: String?,
): String {
  val agent = overviewAgent(agents = agents, defaultAgentId = defaultAgentId)
  return agent?.name?.takeIf { it.isNotBlank() } ?: agent?.id?.takeIf { it.isNotBlank() } ?: nativeString("OpenClaw")
}

internal fun overviewAgentBadgeText(
  agents: List<GatewayAgentSummary>,
  defaultAgentId: String?,
): String {
  val agent = overviewAgent(agents = agents, defaultAgentId = defaultAgentId)
  agent
    ?.emoji
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.let { return it }
  if (agent == null) return "OC"
  val source = agent.name?.takeIf { it.isNotBlank() } ?: agent.id.takeIf { it.isNotBlank() } ?: nativeString("OpenClaw")
  return agentInitials(source)
}

private fun overviewAgent(
  agents: List<GatewayAgentSummary>,
  defaultAgentId: String?,
): GatewayAgentSummary? {
  val defaultId = defaultAgentId?.trim()?.takeIf(String::isNotEmpty)
  return defaultId?.let { id -> agents.firstOrNull { it.id == id } } ?: agents.firstOrNull()
}

internal fun overviewWorkingCount(
  sessions: List<ChatSessionEntry>,
  activeSessionKey: String,
  pendingRunCount: Int,
): Int {
  val workingKeys = sessions.filter { isSessionRunActive(it.hasActiveRun, it.status) }.mapTo(mutableSetOf()) { it.key }
  return workingKeys.size + if (activeSessionKey in workingKeys) 0 else pendingRunCount
}

/** Names only what is happening; an idle agent is simply online. */
internal fun overviewAgentActivityText(
  isConnected: Boolean,
  pendingRunCount: Int,
  needsYou: Int,
): String =
  when {
    !isConnected -> nativeString("Gateway offline")
    pendingRunCount == 0 && needsYou == 0 -> nativeString("Online")
    pendingRunCount == 0 -> needsYouLabel(needsYou)
    needsYou == 0 -> listOfNotNull(sidebarSessionActivityLabel(SidebarSessionActivity.Running), pendingRunCount.takeIf { it > 1 }).joinToString(" · ")
    needsYou == 1 -> nativeString("\$pendingRunCount working, 1 needs you", pendingRunCount)
    else -> nativeString("\$pendingRunCount working, \$needsYou need you", pendingRunCount, needsYou)
  }

private fun agentInitials(name: String): String =
  name
    .split(' ', '-', '_')
    .filter { it.isNotBlank() }
    .take(2)
    .mapNotNull { part -> localizedInitial(part, currentAppLanguage().languageTag) }
    .joinToString("")
    .ifBlank { "OC" }

internal fun sidebarHomeSessionKey(
  agentId: String?,
  mainSessionKey: String,
  routing: GatewaySessionRouting?,
): String {
  if (routing?.scope == "global" || routing?.mainSessionKey == "global") return "global"
  val deviceOwner = resolveAgentIdFromMainSessionKey(mainSessionKey)
  if (routing == null) {
    return if (agentId != null && deviceOwner != null && deviceOwner != agentId) "agent:$agentId:main" else mainSessionKey
  }
  val owner = agentId ?: resolveAgentIdFromMainSessionKey(routing.mainSessionKey) ?: deviceOwner
  return if (owner != null) "agent:$owner:${normalizeMainKey(routing.mainKey)}" else normalizeMainKey(routing.mainSessionKey)
}

private val sessionSourceLabels =
  mapOf(
    "cron" to "Cron",
    "discord" to "Discord",
    "guildchat" to "Guildchat",
    "imessage" to "iMessage",
    "matrix" to "Matrix",
    "slack" to "Slack",
    "telegram" to "Telegram",
    "whatsapp" to "WhatsApp",
  )

internal fun sessionSourceLabel(
  sessionKey: String,
  channelsSummary: GatewayChannelsSummary? = null,
): String? {
  val normalized = sessionKey.trim()
  val scopedKey =
    if (normalized.startsWith("agent:", ignoreCase = true)) {
      normalized.substringAfter(':', missingDelimiterValue = "").substringAfter(':', missingDelimiterValue = "")
    } else {
      normalized
    }
  if (!scopedKey.contains(':') && !scopedKey.contains('#')) return null
  val source = scopedKey.substringBefore(':').substringBefore('#').lowercase()
  val channelLabel =
    channelsSummary
      ?.channels
      ?.firstOrNull { channel ->
        channel.id.equals(source, ignoreCase = true)
      }?.label
      ?.takeIf { it.isNotBlank() }
  if (channelLabel != null) return channelLabel
  return sessionSourceLabels[source]?.let { nativeString(it) }
}

internal data class HomeAttentionRow(
  val title: String,
  val subtitle: String,
  val settingsRoute: SettingsRoute,
)

internal fun homeAttentionRows(
  isConnected: Boolean,
  pendingApprovals: Int,
  channelsSummary: GatewayChannelsSummary?,
  nodesDevicesSummary: GatewayNodesDevicesSummary,
  readyProviderCount: Int,
  unknownProviderCount: Int = 0,
): List<HomeAttentionRow> =
  buildList {
    if (!isConnected) {
      add(
        HomeAttentionRow(
          nativeString("Gateway"),
          nativeString("Connect before chat, voice, and live status."),
          SettingsRoute.Gateway,
        ),
      )
    }
    if (pendingApprovals > 0) {
      add(HomeAttentionRow(nativeString("Approvals"), approvalsSummary(pendingApprovals), SettingsRoute.Approvals))
    }
    if (channelsSummary?.channels?.any { it.error != null } == true) {
      add(HomeAttentionRow(nativeString("Channels"), channelsSummaryText(channelsSummary), SettingsRoute.Channels))
    }
    if (nodesDevicesSummary.pendingDevices.isNotEmpty() || nodesDevicesSummary.hasNodeCapabilityApprovalPending()) {
      add(HomeAttentionRow(nativeString("Nodes & Devices"), nodesDevicesSummaryText(nodesDevicesSummary), SettingsRoute.NodesDevices))
    }
    if (isConnected && readyProviderCount == 0 && unknownProviderCount == 0) {
      add(HomeAttentionRow(nativeString("Providers"), nativeString("No ready providers"), SettingsRoute.ProvidersModels))
    }
  }

internal data class RecentSessionListItem(
  val key: String,
  val state: ClawSessionRowState,
  val ownerAgentId: String? = null,
)

internal fun overviewRecentSessionRows(
  sessions: List<ChatSessionEntry>,
  channelsSummary: GatewayChannelsSummary?,
): List<RecentSessionListItem> {
  val now = System.currentTimeMillis()
  return sessions.take(overviewRecentSessionVisibleLimit).map { session ->
    val state = sessionRowState(SessionTreeEntry(session, depth = 0, hasChildren = false), currentSessionKey = "", nowMs = now)
    RecentSessionListItem(
      key = session.key,
      ownerAgentId = session.ownerAgentId,
      state =
        state.copy(
          channel = sessionListSubtitle(session, sessionSourceLabel(session.key, channelsSummary), now).ifBlank { null },
          time = state.time.takeIf { session.lastActivityAt != null || session.updatedAtMs != null },
        ),
    )
  }
}

internal fun stableOverviewRecentRows(
  previousRows: List<RecentSessionListItem>,
  candidateRows: List<RecentSessionListItem>,
): List<RecentSessionListItem> {
  val previousRowsByKey = previousRows.associateBy { it.key }
  return candidateRows.map { row ->
    val previous = previousRowsByKey[row.key]?.takeIf { it.ownerAgentId == row.ownerAgentId }?.state
    if (previous == null) {
      row
    } else {
      row.copy(
        state =
          row.state.copy(
            title = row.state.title.ifBlank { previous.title },
            time = row.state.time ?: previous.time,
          ),
      )
    }
  }
}

internal fun appearanceSettingsSummary(
  mode: AppearanceThemeMode,
  language: AppLanguage,
): NativeText {
  val theme = appearanceThemeSummary(mode)
  if (language.languageTag == null || language.displayName == theme) return verbatimText(theme)
  return joinedNativeText(separator = " · ", parts = listOf(verbatimText(theme), verbatimText(language.displayName)))
}

@Composable
private fun SettingsShellScreen(
  viewModel: MainViewModel,
  route: SettingsRoute,
  showSidebarButton: Boolean,
  onOpenSidebar: () -> Unit,
  onRouteChange: (SettingsRoute) -> Unit,
  onOpenUpdates: () -> Unit,
  onBack: () -> Unit,
  onOpenCommand: () -> Unit,
) {
  // Detail destinations own their own refreshes; opening an operational page must
  // not start all of the Settings Home subscriptions and requests.
  if (route != SettingsRoute.Home) {
    SettingsDetailScreen(viewModel = viewModel, route = route, onBack = onBack, onOpenUpdates = onOpenUpdates)
    return
  }
  val displayName by viewModel.displayName.collectAsState()
  val gatewayConnectionDisplay by viewModel.gatewayConnectionDisplay.collectAsState()
  val isConnected = gatewayConnectionDisplay.isConnected
  val models by viewModel.providerModelCatalog.collectAsState()
  val providers by viewModel.modelAuthProviders.collectAsState()
  val chatNotificationSettings by viewModel.chatNotificationSettings.collectAsState()
  val speakerEnabled by viewModel.speakerEnabled.collectAsState()
  val approvalInbox by viewModel.execApprovalInbox.collectAsState()
  val pendingToolCalls by viewModel.chatPendingToolCalls.collectAsState()
  val nodesDevicesSummary by viewModel.nodesDevicesSummary.collectAsState()
  val channelsState by viewModel.channelsState.collectAsState()
  val appearanceThemeMode by viewModel.appearanceThemeMode.collectAsState()
  val providerRows = providerRows(providers = providers, models = models)
  val readyProviderCount = providerRows.count { it.ready }
  val unknownProviderCount = providerRows.count { it.availability == ProviderAvailability.Unknown }
  val pendingApprovalsCount = approvalInbox.approvals.size + pendingToolCalls.size
  val appLanguage = currentAppLanguage()

  SettingsRefreshOnConnect(isConnected) {
    viewModel.refreshModelCatalog()
    viewModel.refreshProviderModels()
    viewModel.refreshNodesDevices()
    viewModel.refreshChannels()
    viewModel.refreshExecApprovals()
  }

  val channels = channelsState
  val settingsRows =
    listOf(
      SettingsRow(
        SettingsRoute.Appearance,
        appearanceSettingsSummary(appearanceThemeMode, appLanguage),
      ),
      SettingsRow(SettingsRoute.Voice, if (speakerEnabled) nativeText("Speaker on") else nativeText("Speaker muted")),
      SettingsRow(
        SettingsRoute.Notifications,
        chatNotificationSettings?.preferences?.enabled?.let { if (it) nativeText("On") else nativeText("Off") },
      ),
      SettingsRow(SettingsRoute.PhoneCapabilities, subtitle = nativeText("Permissions and shared capabilities")),
      SettingsRow(SettingsRoute.Gateway, verbatimText(gatewaySummary(gatewayConnectionDisplay)), needsAttention = !isConnected),
      SettingsRow(
        SettingsRoute.NodesDevices,
        value = if (isConnected) verbatimText(nodesDevicesSummaryText(nodesDevicesSummary)) else null,
        subtitle = if (isConnected) null else nativeText("Connect to manage devices"),
        needsAttention = isConnected && (nodesDevicesSummary.pendingDevices.isNotEmpty() || nodesDevicesSummary.hasNodeCapabilityApprovalPending()),
      ),
      when {
        !isConnected -> {
          SettingsRow(SettingsRoute.Channels, subtitle = nativeText("Connect to manage channels"))
        }

        channels.errorText != null -> {
          SettingsRow(SettingsRoute.Channels, subtitle = channels.errorText, needsAttention = true)
        }

        channels.summary != null -> {
          SettingsRow(
            SettingsRoute.Channels,
            value = verbatimText(channelsSummaryText(channels.summary)),
            needsAttention = channels.summary.channels.any { it.error != null },
          )
        }

        channels.refreshing -> {
          SettingsRow(SettingsRoute.Channels, value = nativeText("Refreshing"))
        }

        else -> {
          SettingsRow(SettingsRoute.Channels, subtitle = nativeText("Load from gateway"))
        }
      },
      SettingsRow(
        SettingsRoute.ProvidersModels,
        subtitle = if (isConnected) null else nativeText("Connect to manage providers"),
        value =
          when {
            !isConnected -> null
            readyProviderCount > 0 -> nativeText("\$readyProviderCount ready", readyProviderCount)
            unknownProviderCount > 0 -> nativeText("Availability unknown")
            else -> nativeText("Review readiness")
          },
        needsAttention = isConnected && readyProviderCount == 0 && unknownProviderCount == 0,
      ),
      SettingsRow(
        SettingsRoute.Approvals,
        value = if (isConnected) verbatimText(approvalsSummary(pendingApprovalsCount)) else null,
        subtitle = if (isConnected) null else nativeText("Connect to review approvals"),
        needsAttention = isConnected && pendingApprovalsCount > 0,
      ),
      SettingsRow(SettingsRoute.Health, subtitle = nativeText("Diagnostics and logs")),
      SettingsRow(SettingsRoute.About, subtitle = nativeText("Version and update")),
    )

  ClawScaffold(contentPadding = PaddingValues(top = topLevelBarInset), contentWindowInsets = topLevelScreenInsets()) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = topLevelListPadding(),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      item {
        ClawTopBar(
          title = nativeString("Settings"),
          wrapTitle = true,
          titleStyle = ClawTheme.type.display,
          navigation = {
            if (showSidebarButton) {
              ClawFloatingIconButton(
                icon = ClawIcons.MenuTwoLine,
                contentDescription = nativeString("Show Sidebar"),
                onClick = onOpenSidebar,
                modifier = Modifier.testTag("sidebar-open-settings"),
              )
            }
          },
          actions = {
            ClawFloatingIconButton(icon = ClawIcons.Search, contentDescription = nativeString("Search settings"), onClick = onOpenCommand)
          },
        )
      }
      item {
        val openProfile = nativeString("Open profile")
        ClawGroupedCard(modifier = Modifier.padding(horizontal = 16.dp)) {
          ClawGroupedRow(
            title = displayName.ifBlank { "OpenClaw" },
            subtitle = nativeString("Device name and identity"),
            icon = SettingsRoute.Profile.icon,
            modifier = Modifier.semantics { contentDescription = openProfile },
            onClick = { onRouteChange(SettingsRoute.Profile) },
          )
          SettingsListRow(
            title = SettingsRoute.SystemAgent.title,
            subtitle = nativeText("Setup, status, and repair"),
            icon = SettingsRoute.SystemAgent.icon,
            iconTint = ClawTheme.colors.accent,
            onClick = { onRouteChange(SettingsRoute.SystemAgent) },
          )
        }
      }
      settingsSections(settingsRows).forEach { section ->
        item {
          ClawGroupedCard(header = section.title.resolveNativeTextResource(), modifier = Modifier.padding(horizontal = 16.dp)) {
            section.rows.forEach { row ->
              SettingsListRow(
                title = row.route.title,
                value = row.value,
                subtitle = row.subtitle,
                icon = row.route.icon,
                needsAttention = row.needsAttention,
                onClick = { onRouteChange(row.route) },
              )
            }
          }
        }
      }
      item {
        ClawGroupedCard(header = nativeString("Account"), modifier = Modifier.padding(horizontal = 16.dp)) {
          SettingsListRow(
            title = nativeText("Sign Out"),
            subtitle = nativeText("Return to setup"),
            icon = ClawIcons.LogOut,
            opensRoute = false,
            onClick = viewModel::returnToGatewaySetup,
          )
        }
      }
      item {
        ClawGroupedCard(header = nativeString("Licenses"), modifier = Modifier.padding(horizontal = 16.dp)) {
          SettingsListRow(
            title = SettingsRoute.Licenses.title,
            icon = SettingsRoute.Licenses.icon,
            onClick = { onRouteChange(SettingsRoute.Licenses) },
          )
        }
      }
      item {
        Text(
          modifier = Modifier.fillMaxWidth().padding(top = ClawTheme.spacing.lg),
          text = nativeString("OpenClaw \${BuildConfig.VERSION_NAME} (\${BuildConfig.VERSION_CODE})", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
          style = ClawTheme.type.caption,
          color = ClawTheme.colors.textMuted,
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

private fun approvalsSummary(count: Int): String =
  when (count) {
    0 -> nativeString("No pending approvals")
    1 -> nativeString("1 pending")
    else -> nativeString("\$count pending", count)
  }

private fun cronJobsSummary(count: Int): String =
  when (count) {
    0 -> nativeString("No scheduled jobs")
    1 -> nativeString("1 scheduled")
    else -> nativeString("\$count scheduled", count)
  }

private fun nodesDevicesSummaryText(summary: GatewayNodesDevicesSummary): String {
  val online = summary.nodes.count { it.connected }
  val devices = summary.pairedDevices.size
  return when {
    summary.pendingDevices.isNotEmpty() -> nativeString("\${summary.pendingDevices.size} pending", summary.pendingDevices.size)
    summary.hasNodeCapabilityApprovalPending() -> nativeString("Node approval pending")
    summary.nodes.isNotEmpty() -> nativeString("\$online/\${summary.nodes.size} online", online, summary.nodes.size)
    devices > 0 -> nativeString("\$devices paired", devices)
    else -> nativeString("No devices")
  }
}

private fun GatewayNodesDevicesSummary.hasNodeCapabilityApprovalPending(): Boolean = nodes.any { node -> nodeCapabilityApprovalNeedsUserAction(node.approvalState) }

internal fun channelsSummaryText(summary: GatewayChannelsSummary): String {
  val connected = summary.channels.count { it.connected }
  val issueCount = summary.channels.count { it.error != null }
  return when {
    issueCount == 1 -> nativeString("1 issue")
    issueCount > 1 -> nativeString("\$issueCount issues", issueCount)
    summary.channels.isNotEmpty() -> nativeString("\$connected/\${summary.channels.size} connected", connected, summary.channels.size)
    else -> nativeString("No channels")
  }
}

internal data class SettingsRow(
  val route: SettingsRoute,
  val value: NativeText? = null,
  val subtitle: NativeText? = null,
  val needsAttention: Boolean = false,
)

internal data class SettingsSection(
  val title: NativeText,
  val rows: List<SettingsRow>,
)

internal fun settingsSections(rows: List<SettingsRow>): List<SettingsSection> =
  SettingsCategory.entries.filter { it != SettingsCategory.Workspace }.mapNotNull { category ->
    val sectionRows = rows.filter { row -> row.route.category == category }
    if (sectionRows.isEmpty()) null else SettingsSection(title = category.title, rows = sectionRows)
  }

@Composable
private fun SettingsListRow(
  title: NativeText,
  icon: ImageVector,
  value: NativeText? = null,
  subtitle: NativeText? = null,
  needsAttention: Boolean = false,
  opensRoute: Boolean = true,
  /** Colours the one icon that is a brand mark; every other settings icon stays neutral. */
  iconTint: Color? = null,
  onClick: () -> Unit,
) {
  val localizedTitle = title.resolveNativeTextResource()
  val description = settingsRowDisclosureDescription(localizedTitle, opensRoute)
  val status = value?.resolveNativeTextResource()
  Box(contentAlignment = Alignment.CenterStart) {
    ClawGroupedRow(
      title = localizedTitle,
      // Grouped rows tint every icon alike, so a coloured one is drawn over the space theirs would take.
      icon = if (iconTint == null) icon else blankIcon,
      modifier = Modifier.semantics { contentDescription = description },
      value = status.takeUnless { needsAttention },
      subtitle = subtitle?.resolveNativeTextResource() ?: status.takeIf { needsAttention },
      needsAttention = needsAttention,
      onClick = onClick,
    )
    if (iconTint != null) ClawIcon(icon, contentDescription = null, modifier = Modifier.padding(start = ClawTheme.spacing.sm), tint = iconTint)
  }
}

private val blankIcon: ImageVector by lazy { ImageVector.Builder("Blank", 24.dp, 24.dp, 24f, 24f).build() }

internal fun settingsRowDisclosureDescription(
  localizedTitle: String,
  opensRoute: Boolean,
): String = if (opensRoute) nativeString("Open \${row.title}", localizedTitle) else localizedTitle

internal fun gatewaySummary(
  statusText: String,
  isConnected: Boolean,
  gatewayConnectionProblem: GatewayConnectionProblem? = null,
): String {
  if (isConnected) return if (statusText == "Connected (node offline)") gatewayConnectionStatusForDisplay(statusText) else nativeString("Online and ready")
  val status = statusText.trim().lowercase()
  return when {
    status.contains("connecting") -> nativeString("Connecting...")
    status.contains("pairing") -> nativeString("Waiting for pairing")
    status.contains("auth") || status.contains("device identity") -> gatewayAuthRecoveryLabel(gatewayConnectionProblem) ?: nativeString("Authentication needed")
    status.contains("fingerprint verification timed out") -> nativeString("TLS timed out")
    status.contains("no tls endpoint") -> nativeString("No TLS endpoint")
    status.contains("certificate") || status.contains("tls") -> nativeString("Certificate review needed")
    else -> nativeString("Not connected")
  }
}

internal fun gatewaySummary(display: GatewayConnectionDisplay): String = gatewaySummary(display.statusText, display.isConnected, display.problem)
