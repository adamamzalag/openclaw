package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.ChatIcons
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairline
import ai.openclaw.app.ui.design.isDark
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.ui.design.sheetSelection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun chatPanelLabel(panel: ChatPanelId): String =
  when (panel) {
    ChatPanelId.SideChat -> nativeString("Side chat")
    ChatPanelId.Files -> nativeString("Files")
    ChatPanelId.Browser -> nativeString("Browser")
    ChatPanelId.Review -> nativeString("Review")
    ChatPanelId.Subagents -> nativeString("Subagents")
    ChatPanelId.Processes -> nativeString("Processes")
    ChatPanelId.Desktop -> nativeString("Desktop")
    ChatPanelId.Dashboard -> nativeString("Dashboard")
    ChatPanelId.Portal -> nativeString("Portal")
    ChatPanelId.Terminal -> nativeString("Terminal")
    ChatPanelId.DeepResearch -> nativeString("Deep research")
  }

internal fun chatPanelIcon(panel: ChatPanelId): ImageVector =
  when (panel) {
    ChatPanelId.SideChat -> ClawIcons.Chat
    ChatPanelId.Files -> ChatIcons.FileText
    ChatPanelId.Browser -> ChatIcons.Globe
    ChatPanelId.Review -> ChatIcons.FileDiff
    ChatPanelId.Subagents -> ChatIcons.Bot
    ChatPanelId.Processes -> ChatIcons.ListTree
    ChatPanelId.Desktop -> ClawIcons.Desktop
    ChatPanelId.Dashboard -> ChatIcons.LayoutDashboard
    ChatPanelId.Portal -> ChatIcons.Globe
    ChatPanelId.Terminal -> ClawIcons.Terminal
    ChatPanelId.DeepResearch -> ClawIcons.Search
  }

@Composable
private fun chatDetailsPageLabel(page: ChatDetailsPage): String =
  when (page) {
    ChatDetailsPage.People -> nativeString("People and sharing")
    ChatDetailsPage.Progress -> nativeString("Task progress")
    ChatDetailsPage.PullRequests -> nativeString("Pull requests")
    ChatDetailsPage.Outputs -> nativeString("Outputs")
  }

/** The chat header's two actions in one capsule: the panels sheet, then the action menu. */
@Composable
internal fun ChatHeaderCapsule(
  onOpenPanels: (() -> Unit)?,
  onOpenActions: () -> Unit,
) {
  val touch = ClawTheme.spacing.touchTarget
  Box(contentAlignment = Alignment.Center) {
    Surface(
      modifier = Modifier.size(width = if (onOpenPanels == null) 40.dp else touch * 2 - 8.dp, height = 40.dp),
      shape = CircleShape,
      color = ClawTheme.colors.surface,
      border = BorderStroke(1.dp, ClawTheme.colors.hairline),
      shadowElevation = if (ClawTheme.colors.isDark) 0.dp else 1.5.dp,
      content = {},
    )
    Row {
      onOpenPanels?.let { CapsuleIcon(ChatIcons.PanelRight, nativeString("Details and panels"), it) }
      CapsuleIcon(ClawIcons.MoreHorizontal, nativeString("Chat actions"), onOpenActions)
    }
  }
}

@Composable
private fun CapsuleIcon(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    modifier = Modifier.size(ClawTheme.spacing.touchTarget),
    shape = CircleShape,
    color = Color.Transparent,
    contentColor = ClawTheme.colors.text,
  ) {
    Box(contentAlignment = Alignment.Center) { ClawIcon(icon, contentDescription = contentDescription, size = 20.dp) }
  }
}

/**
 * Details and Panels for the open chat, over the chat rather than instead of it: the transcript, its scroll position and
 * the draft stay where they are. [offered] is what the connection allows; whether this chat's workspace may be read is
 * settled here, from the chat's own description. [isCurrent] says whether this chat is still the selected one.
 */
@Composable
internal fun ChatDetailsPanelsSheet(
  host: ChatDetailsPanelsHost,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
  offered: ChatPanelAccess,
  chat: ChatDetailsChat,
  isCurrent: () -> Boolean,
  loadDiff: suspend (connection: Long) -> SessionDiffSnapshot,
  onRefreshProgress: (() -> Unit)?,
  onOpenVersions: () -> Unit,
  onReference: (String) -> Unit,
  workersPanel: @Composable (selectedKey: String?, onSelect: (String) -> Unit) -> Unit,
  webPanel: @Composable (ChatPanelId) -> Unit,
) {
  if (!host.controller.isOpen) return
  val access = offered.copy(workspace = host.workspaceAccess(offered.connection))
  val choices = resolveChatPanels(access)
  // A dropped connection takes every panel away for a moment; only a live one can say a panel is really gone.
  LaunchedEffect(choices, access) {
    if (access.connected) host.update { it.retain(choices.all + ChatPanelId.entries.filter(access::awaitsWorkspace)) }
  }
  ChatDetailsReads(host, target, gateway, access, chat.running, loadDiff)
  ClawSheetContainer(controller = host.controller, scrollable = false) {
    val state = host.state
    BackHandler(enabled = state.drilledIn) { host.back() }
    Column(Modifier.fillMaxWidth().fillMaxHeight().testTag("chat-details-panels")) {
      SheetHeading(host)
      if (state.tab == ChatDetailsPanelsTab.Panels && state.openPanels.isNotEmpty()) OpenPanelChips(host)
      Box(Modifier.weight(1f).fillMaxWidth()) {
        val panel = state.activePanel
        when {
          state.tab == ChatDetailsPanelsTab.Details -> {
            ChatDetailsTab(host, access, chat, onRefreshProgress, onOpenVersions)
          }

          panel == null -> {
            ChatPanelsLauncher(choices, access.connected) { next -> host.update { it.openPanel(next) } }
          }

          access.awaitsWorkspace(panel) -> {
            WorkspaceAccessNote(checking = access.details && !host.details.failed && (host.details.loading || host.details.value == null), onRetry = host::refresh)
          }

          !access.allows(panel) -> {
            ChatPanelNote(if (access.connected) nativeString("This panel is no longer available.") else nativeString("Offline. Reconnect to your Gateway to continue here."))
          }

          else -> {
            key(panel) {
              when (panel) {
                ChatPanelId.Files -> ChatFilesPanel(host, target, access.connection, gateway)
                ChatPanelId.SideChat -> ChatSideChatPanel(host.sideChat, target, gateway, canReset = access.resetSideChat, isCurrent = isCurrent)
                ChatPanelId.Processes -> ChatProcessesPanel(host.processes, target, gateway)
                ChatPanelId.Review -> ChatReviewPanel(host, onReference)
                ChatPanelId.Subagents -> workersPanel(state.trail(panel).lastOrNull()) { worker -> host.update { it.push(panel, worker) } }
                ChatPanelId.Portal -> ChatPortalsPanel(host.portals, target, gateway)
                ChatPanelId.DeepResearch -> ChatResearchPanel(host.research, target, gateway)
                ChatPanelId.Browser, ChatPanelId.Desktop, ChatPanelId.Dashboard -> webPanel(panel)
                ChatPanelId.Terminal -> Unit
              }
            }
          }
        }
      }
    }
  }
}

/** Reads what Details summarises while the sheet is open, and again when a reply ends or the connection returns. */
@Composable
private fun ChatDetailsReads(
  host: ChatDetailsPanelsHost,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
  access: ChatPanelAccess,
  running: Boolean,
  loadDiff: suspend (connection: Long) -> SessionDiffSnapshot,
) {
  LaunchedEffect(target, access.connection, access.details, running, host.refreshes) {
    if (access.details) host.readDetails(access.connection) { gateway.details(target) } else host.forgetWorkspace()
  }
  // Nothing watches the connection while the sheet is closed, so the next opening asks again.
  DisposableEffect(host) { onDispose(host::forgetWorkspace) }
  LaunchedEffect(target, access.connection, access.changes, running, host.refreshes) {
    if (access.changes) host.diff.read { loadDiff(access.connection) }
  }
  LaunchedEffect(target, access.outputs, running, host.refreshes) {
    if (access.outputs) host.outputs.read { gateway.outputs(target) }
  }
  LaunchedEffect(target, access.pullRequests, host.refreshes) {
    if (access.pullRequests) runCatching { gateway.watchPullRequests(target, host.pullRequests::publish) }
  }
}

@Composable
private fun SheetHeading(host: ChatDetailsPanelsHost) {
  val state = host.state
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = ClawTheme.spacing.touchTarget).padding(horizontal = ClawTheme.spacing.xs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    if (state.drilledIn) {
      ClawPlainIconButton(ClawIcons.ArrowLeft, nativeString("Back"), host::back)
      Text(
        text = state.page?.let { chatDetailsPageLabel(it) } ?: state.activePanel?.let { chatPanelLabel(it) }.orEmpty(),
        modifier = Modifier.weight(1f).semantics { heading() },
        style = ClawTheme.type.title,
        color = ClawTheme.colors.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    } else {
      Row(
        modifier = Modifier.weight(1f).background(ClawTheme.colors.sheetTabTrack, RoundedCornerShape(ClawTheme.radii.pill)).selectableGroup(),
      ) {
        SheetTab(nativeString("Details"), state.tab == ChatDetailsPanelsTab.Details, Modifier.weight(1f)) { host.update { it.select(ChatDetailsPanelsTab.Details) } }
        SheetTab(nativeString("Panels"), state.tab == ChatDetailsPanelsTab.Panels, Modifier.weight(1f)) { host.update { it.select(ChatDetailsPanelsTab.Panels) } }
      }
      if (state.tab == ChatDetailsPanelsTab.Details) ClawPlainIconButton(ClawIcons.Refresh, nativeString("Refresh details"), host::refresh)
    }
  }
}

/** What the two tabs are painted on. */
internal val ClawColors.sheetTabTrack: Color
  get() = fill.compositeOver(sheetBackground)

internal fun ClawColors.sheetTabInk(selected: Boolean): Color = if (selected) text else captionColorOn(sheetTabTrack)

@Composable
private fun SheetTab(
  label: String,
  selected: Boolean,
  modifier: Modifier,
  onSelect: () -> Unit,
) {
  val shape = RoundedCornerShape(ClawTheme.radii.pill)
  Box(
    modifier =
      modifier
        .heightIn(min = ClawTheme.spacing.touchTarget)
        .clip(shape)
        // Outside the padding: the whole height takes the tap, not only the painted pill.
        .selectable(selected = selected, role = Role.Tab, onClick = onSelect)
        .padding(4.dp)
        .clip(shape)
        .background(if (selected) ClawTheme.colors.sheetSelection else Color.Transparent)
        .heightIn(min = 40.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, style = ClawTheme.type.label, color = ClawTheme.colors.sheetTabInk(selected))
  }
}

@Composable
private fun OpenPanelChips(host: ChatDetailsPanelsHost) {
  val state = host.state
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .testTag("chat-open-panels")
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = ClawTheme.spacing.sm, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    state.openPanels.forEach { panel ->
      key(panel) {
        val label = chatPanelLabel(panel)
        val selected = panel == state.activePanel
        Row(
          modifier =
            Modifier
              .clip(RoundedCornerShape(ClawTheme.radii.pill))
              .background(if (selected) ClawTheme.colors.sheetSelection else ClawTheme.colors.fill),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier =
              Modifier
                .selectable(selected = selected, role = Role.Tab) { host.update { it.openPanel(panel) } }
                .heightIn(min = ClawTheme.spacing.touchTarget)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            ClawIcon(chatPanelIcon(panel), contentDescription = null, size = 16.dp)
            Text(label, style = ClawTheme.type.label, color = ClawTheme.colors.text, maxLines = 1)
          }
          Box(
            modifier =
              Modifier
                .heightIn(min = ClawTheme.spacing.touchTarget)
                .width(ClawTheme.spacing.touchTarget)
                .clickable(role = Role.Button) { host.update { it.closePanel(panel) } },
            contentAlignment = Alignment.Center,
          ) {
            ClawIcon(ClawIcons.Close, contentDescription = nativeString("Close \$panel panel", label), size = 14.dp)
          }
        }
      }
    }
  }
}

@Composable
private fun WorkspaceAccessNote(
  checking: Boolean,
  onRetry: () -> Unit,
) {
  Column {
    ChatPanelNote(if (checking) nativeString("Checking access to this chat’s workspace…") else nativeString("Couldn’t confirm access to this chat’s workspace."))
    if (!checking) ClawSecondaryButton(nativeString("Try again"), onRetry, Modifier.fillMaxWidth().padding(horizontal = ClawTheme.spacing.sm))
  }
}

/** A line of explanation where a panel has nothing else to show. */
@Composable
internal fun ChatPanelNote(
  text: String,
  modifier: Modifier = Modifier,
) {
  Text(
    text = text,
    modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = ClawTheme.spacing.sm),
    style = ClawTheme.type.body,
    color = ClawTheme.colors.captionColorOn(ClawTheme.colors.sheetBackground),
  )
}
