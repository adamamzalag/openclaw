package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.GatewayControlPage
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatBrowserTab
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.ChatSelection
import ai.openclaw.app.chat.ChatWorker
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.operatorScopesAllowAdmin
import ai.openclaw.app.operatorScopesAllowRead
import ai.openclaw.app.operatorScopesAllowSessionWrite
import ai.openclaw.app.operatorScopesAllowWrite
import ai.openclaw.app.ui.ControlUiWebView
import ai.openclaw.app.ui.DesktopViewer
import ai.openclaw.app.ui.chat.ChatWorkersInspector
import ai.openclaw.app.ui.chat.chatBrowserUrl
import ai.openclaw.app.ui.sessionDashboardUrl
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler

/** Connects the sheet to the app for one selected chat. Every action checks that this chat is still the selected one. */
@Composable
internal fun ChatDetailsPanelsBinding(
  viewModel: MainViewModel,
  host: ChatDetailsPanelsHost,
  selection: ChatSelection,
  sessionKey: String,
  chat: ChatDetailsChat,
  browserTab: ChatBrowserTab?,
  onRefreshProgress: (() -> Unit)?,
  onOpenVersions: () -> Unit,
  onReference: (String) -> Unit,
  onOpenWorkerThread: (ChatWorker) -> Unit,
) {
  val gatewayId = selection.owner.gatewayStableId ?: return
  val connection by viewModel.gatewayConnectionDisplay.collectAsState()
  // Every hello moves this on, so it tells two connections to the same Gateway apart.
  val connectionRevision by viewModel.gatewayCatalogRevision.collectAsState()
  val methods by viewModel.chatPanelMethods.collectAsState()
  val scopes by viewModel.operatorScopes.collectAsState()
  val page by viewModel.gatewayControlPage.collectAsState()
  val roster by viewModel.chatWorkerRoster.collectAsState()
  val stops by viewModel.chatWorkerStops.collectAsState()
  val connected = connection.isConnected
  val target = ChatPanelTarget(gatewayId, sessionKey, selection.owner.agentId)
  val offered =
    ChatPanelAccess(
      connected = connected,
      connection = connectionRevision,
      methods = methods,
      canRead = operatorScopesAllowRead(scopes),
      canWrite = operatorScopesAllowWrite(scopes),
      canAdmin = operatorScopesAllowAdmin(scopes),
      // A pinned certificate rules out embedded pages, so the panels that need one are not offered at all.
      webPages = page != null && page?.tlsFingerprintSha256 == null,
      browserPage = page?.browserFocusAvailable == true,
      browserTab = browserTab != null,
      dashboardPage = page?.let { sessionDashboardUrl(it.baseUrl, sessionKey, target.agentId) } != null,
    )

  fun current() = viewModel.isCurrentChatSelection(selection.owner, selection.generation)
  ChatDetailsPanelsSheet(
    host = host,
    target = target,
    gateway = viewModel.chatPanels,
    offered = offered,
    chat = chat,
    isCurrent = ::current,
    // The connection the sheet checked, not the newest one: this can run before the sheet has seen a reconnect.
    loadDiff = { approved -> viewModel.loadSessionDiff(sessionKey, target.agentId, gatewayId, approved) },
    onRefreshProgress = onRefreshProgress?.let { refresh -> { if (current()) refresh() } },
    onOpenVersions = {
      if (current()) {
        host.controller.close()
        onOpenVersions()
      }
    },
    onReference = { reference ->
      if (current()) {
        host.controller.close()
        onReference(reference)
      }
    },
    workersPanel = { selectedKey, onSelect ->
      val live = roster.takeIf { it.isFor(sessionKey, selection.generation) }
      ChatWorkersInspector(
        workers = chat.workers,
        selectedKey = selectedKey,
        loading = live?.loading == true,
        loadFailed = live?.failed == true,
        stops = stops,
        canStop = { connected && operatorScopesAllowSessionWrite(scopes, it.session.sharingRole) && viewModel.canStopChatWorker(it) },
        loadOutput = viewModel::loadChatWorkerOutput,
        onReload = viewModel::refreshChatWorkers,
        // A refused stop means this list is behind.
        onStop = { worker, runId -> if (!viewModel.stopChatWorker(selection, worker.key, runId)) viewModel.refreshChatWorkers() },
        onOpenThread = { worker ->
          if (current()) {
            host.controller.close()
            onOpenWorkerThread(worker)
          }
        },
        onSelect = { onSelect(it.key) },
        // The sheet's own Back already leads from a worker to the list.
        onBack = null,
      )
    },
    webPanel = { panel -> page?.let { ChatWebPanel(panel, it, target, browserTab, host::back) } },
  )
}

/** The Gateway's own page for a panel, signed in as this app. */
@Composable
private fun ChatWebPanel(
  panel: ChatPanelId,
  page: GatewayControlPage,
  target: ChatPanelTarget,
  browserTab: ChatBrowserTab?,
  onBack: () -> Unit,
) {
  if (panel == ChatPanelId.Desktop) {
    DesktopViewer(page = page, isConnected = true, session = target.sessionKey, claimsDrags = true, onBack = onBack)
    return
  }
  val url =
    when (panel) {
      ChatPanelId.Browser -> browserTab?.let { chatBrowserUrl(page.baseUrl, target.sessionKey, it) }
      ChatPanelId.Dashboard -> sessionDashboardUrl(page.baseUrl, target.sessionKey, target.agentId)
      else -> null
    }
  if (url == null) {
    ChatPanelNote(nativeString("This panel is no longer available."))
    return
  }
  val uriHandler = LocalUriHandler.current
  key(page, url) {
    ControlUiWebView(
      page = page,
      url = url,
      modifier = Modifier.fillMaxSize(),
      claimsDrags = true,
      onUnhandledBack = onBack.takeIf { panel == ChatPanelId.Dashboard },
      onExternalLink = if (panel == ChatPanelId.Browser) ({ link -> uriHandler.openUri(link) }) else null,
    )
  }
}
