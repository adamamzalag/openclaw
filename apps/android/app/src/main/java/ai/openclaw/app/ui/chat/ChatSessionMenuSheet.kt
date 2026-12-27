package ai.openclaw.app.ui.chat

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatDisplayPreferences
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatSelection
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.SessionBranch
import ai.openclaw.app.chat.keepsDraftOnDisk
import ai.openclaw.app.chat.showsMessage
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionManagementState
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawSheetRequests
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.LocalClawSheetOnCancel
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.sessionManagementSheetGroups
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class ChatSessionMenuPage {
  Menu,
  Advanced,
  Appearance,
  Assign,
  Sharing,
  ;

  fun back(): ChatSessionMenuPage? =
    when (this) {
      Menu -> null
      Appearance -> Advanced
      else -> Menu
    }
}

internal fun chatSessionLink(
  baseUrl: String?,
  selection: ChatSelection,
): String? {
  val owner = selection.owner
  if (!owner.keepsDraftOnDisk() || !owner.sessionKey.startsWith("agent:${owner.agentId}:", ignoreCase = true)) return null
  val base = baseUrl?.toHttpUrlOrNull() ?: return null
  if (base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null || base.fragment != null) return null
  return base
    .newBuilder()
    .addPathSegment("chat")
    .addQueryParameter("session", owner.sessionKey)
    .build()
    .toString()
}

/** Only loaded, shareable prose. Never include tools, reasoning, internal notices or private commands. */
internal fun chatSessionTranscript(
  messages: List<ChatMessage>,
  display: ChatDisplayPreferences,
  activeRunIds: Set<String> = emptySet(),
): String =
  messages
    .asSequence()
    .filter { it.role in setOf("user", "assistant") && it.provenance == null && it.privateCommandRedactedContent == null && display.showsMessage(it, activeRunIds) }
    .mapNotNull { message ->
      val text = chatMessagePlainText(message.content).trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
      val speaker =
        when {
          message.role == "user" -> nativeString("User")
          message.deliveryMirror?.kind == "model-fallback" -> nativeString("System")
          else -> nativeString("Assistant")
        }
      "$speaker: $text"
    }.joinToString("\n\n")

@Composable
internal fun ChatSessionMenuSheet(
  viewModel: MainViewModel,
  selection: ChatSelection,
  session: ChatSessionEntry?,
  management: SessionManagementState,
  nested: ClawSheetRequests<ChatSessionMenuPage>,
  messages: List<ChatMessage>,
  activeRunIds: Set<String>,
  display: ChatDisplayPreferences,
  onDetails: (() -> Unit)?,
  onManageAction: () -> Unit,
  actions: ClawSheetController,
  contextUsage: ChatContextUsage,
  contextEnabled: Boolean,
  onOpenContext: () -> Unit,
  newChatEnabled: Boolean,
  workspaceGit: Boolean,
  sessionDiffAvailable: Boolean,
  compactContextVisible: Boolean,
  compactingContext: Boolean,
  compactContextEnabled: Boolean,
  onCompactContext: () -> Unit,
  branches: List<SessionBranch>,
  branchSwitchEnabled: Boolean,
  onNewChatInWorktree: () -> Unit,
  modelDiscoveryRetrying: Boolean,
  onRefresh: () -> Unit,
  onOpenDashboard: () -> Unit,
  onOpenBrowser: (() -> Unit)?,
  onOpenReviewDiff: () -> Unit,
  onOpenBranchSwitcher: () -> Unit,
  onManageChat: (() -> Unit)?,
) {
  val context = LocalContext.current
  val uriHandler = LocalUriHandler.current
  val scopes by viewModel.operatorScopes.collectAsState()
  val revision by viewModel.gatewayCatalogRevision.collectAsState()
  val controlPage by viewModel.gatewayControlPage.collectAsState()
  val agents by viewModel.gatewayAgents.collectAsState()
  val alerts = management.notificationSettings()
  val alertScope = management.alertScope(alerts)
  val viewer = alertScope?.viewerProfileId
  val opened = remember { session }
  val binding =
    remember {
      opened?.let { viewModel.captureSessionMutationBinding(it, selection.owner.gatewayStableId, revision, selection) }
    }
  val gateway =
    remember(binding) {
      if (opened == null || binding == null) null else ChatSessionMenuGateway(viewModel, opened, binding)
    }?.takeIf { session?.sessionId == opened?.sessionId && it.current() }
  val access =
    chatSessionMenuAccess(
      session = session.takeIf { gateway != null },
      scopes = scopes,
      supports = { binding?.lease?.supportsMethod(it) == true },
      pinAccess = management.pinAccess(),
      canMove = management.canMoveToFolder,
      identified = viewer != null,
    )

  fun current() = viewModel.isCurrentChatSelection(selection.owner, selection.generation)

  fun show(page: ChatSessionMenuPage) {
    if (!current()) return
    actions.close()
    nested.controller.close()
    if (page == ChatSessionMenuPage.Menu) actions.open() else nested.show(page)
  }

  fun commit(action: suspend () -> Unit) {
    if (gateway?.current() != true) return
    viewModel.viewModelScope.launch {
      try {
        action()
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        if (gateway.current()) Toast.makeText(context, nativeString("Session change could not be verified. Refresh to check."), Toast.LENGTH_LONG).show()
      }
    }
  }

  val page = nested.shown
  if (page != null) {
    val available =
      when (page) {
        ChatSessionMenuPage.Advanced -> onDetails != null
        ChatSessionMenuPage.Appearance -> access.appearance
        ChatSessionMenuPage.Assign -> access.assign
        ChatSessionMenuPage.Sharing -> access.sharing
        ChatSessionMenuPage.Menu -> false
      }
    if (!available) {
      LaunchedEffect(page) { nested.controller.close() }
      return
    }
    CompositionLocalProvider(LocalClawSheetOnCancel provides { page.back()?.let(::show) }) {
      when (page) {
        ChatSessionMenuPage.Advanced -> {
          ChatAdvancedSheet(
            controller = nested.controller,
            display = display,
            onChange = { change -> if (current()) viewModel.chatDisplayPreferences.update(selection.owner, change) },
            onAppearance = if (access.appearance) ({ show(ChatSessionMenuPage.Appearance) }) else null,
            forkLastCompleted = session?.hasActiveRun == true,
            onFork = gateway?.takeIf { access.fork }?.let { target -> { commit { target.fork(session?.hasActiveRun == true) } } },
          )
        }

        ChatSessionMenuPage.Appearance -> {
          if (gateway != null && access.appearance) {
            ChatAppearanceSheet(nested.controller, gateway.session) { patch -> commit { gateway.patch(patch) } }
          }
        }

        ChatSessionMenuPage.Assign -> {
          if (gateway != null && access.assign && viewer != null) {
            val choices =
              buildList {
                add(ClawSheetAction(nativeString("Assign to me"), ClawIcons.Profile) { commit { gateway.assign("human", viewer) } })
                agents.forEach { agent ->
                  add(ClawSheetAction(agent.name ?: agent.id, ClawIcons.Bot, detail = agent.id) { commit { gateway.assign("agent", agent.id) } })
                }
              }
            ClawActionSheet(nested.controller, listOf(choices), title = nativeString("Assign"))
          }
        }

        ChatSessionMenuPage.Sharing -> {
          if (gateway != null && access.sharing) {
            ChatSharingSheet(nested.controller, gateway) { visibility -> commit { gateway.setVisibility(visibility) } }
          }
        }

        ChatSessionMenuPage.Menu -> {}
      }
    }
    return
  }
  val direct =
    sessionManagementSheetGroups(access.management) { action ->
      if (session != null && gateway?.current() == true) {
        actions.close()
        onManageAction()
        management.perform(session, action, alertScope)
      }
    }.flatten()
  val pageAtOpen = controlPage
  val link = chatSessionLink(pageAtOpen?.baseUrl, selection)

  fun linkCurrent() = current() && viewModel.gatewayControlPage.value === pageAtOpen

  val transcript = remember(messages, display, activeRunIds) { chatSessionTranscript(messages, display, activeRunIds) }
  val newChatInWorktreeLabel = nativeString("Separate working copy")
  ClawActionSheet(
    controller = actions,
    title = nativeString("Chat actions"),
    groups =
      listOf(
        buildList {
          add(
            ClawSheetAction(
              label = if (modelDiscoveryRetrying) nativeString("Refreshing") else nativeString("Refresh chat"),
              icon = ClawIcons.Refresh,
              enabled = !modelDiscoveryRetrying,
              onAction = onRefresh,
            ),
          )
          val summary = chatContextSummary(contextUsage)
          add(
            ClawSheetAction(
              label = nativeString("Context"),
              enabled = contextEnabled,
              leading = {
                CircularProgressIndicator(
                  progress = { summary?.fraction ?: 0f },
                  modifier = Modifier.size(ClawTheme.spacing.iconV3).clearAndSetSemantics { summary?.let { stateDescription = it.detail } },
                  color = chatContextColor(summary),
                  trackColor = ClawTheme.colors.borderStrong,
                  strokeWidth = 2.dp,
                )
              },
              onAction = onOpenContext,
            ),
          )
          if (compactContextVisible) {
            add(
              ClawSheetAction(
                label = if (compactingContext) nativeString("Compacting context…") else nativeString("Compact context"),
                icon = ClawIcons.Compact,
                enabled = compactContextEnabled && !compactingContext,
                onAction = onCompactContext,
              ),
            )
          }
          if (branches.size > 1) {
            add(
              ClawSheetAction(nativeString("Switch branch"), ClawIcons.Fork, enabled = branchSwitchEnabled, onAction = onOpenBranchSwitcher),
            )
          }
          if (sessionDiffAvailable) add(ClawSheetAction(nativeString("Review changes"), ChatIcons.FileDiff, onAction = onOpenReviewDiff))
        },
        buildList {
          onDetails?.let { add(ClawSheetAction(nativeString("Session details"), ClawIcons.About, onAction = it)) }
          if (onDetails != null) add(ClawSheetAction(nativeString("Advanced"), ChatIcons.SlidersHorizontal) { show(ChatSessionMenuPage.Advanced) })
        },
        buildList {
          addAll(direct)
          if (access.assign) add(ClawSheetAction(nativeString("Assign"), ClawIcons.Profile) { show(ChatSessionMenuPage.Assign) })
          if (access.sharing) add(ClawSheetAction(nativeString("Sharing options"), ClawIcons.Permissions) { show(ChatSessionMenuPage.Sharing) })
        },
        buildList {
          add(ClawSheetAction(nativeString("Dashboard"), ChatIcons.LayoutDashboard, onAction = onOpenDashboard))
          onOpenBrowser?.let { add(ClawSheetAction(nativeString("Agent browser"), ChatIcons.Globe, onAction = it)) }
          if (workspaceGit) add(ClawSheetAction(newChatInWorktreeLabel, ClawIcons.FolderPlus, enabled = newChatEnabled, onAction = onNewChatInWorktree))
          onManageChat?.takeIf { gateway != null && opened?.sharingRole in setOf(null, "admin", "owner") }?.let { add(ClawSheetAction(nativeString("Manage chat…"), ChatIcons.SlidersHorizontal, onAction = it)) }
        },
        buildList {
          if (link != null && onDetails != null) {
            add(
              ClawSheetAction(nativeString("Open in browser"), ClawIcons.ExternalLink) {
                if (linkCurrent()) {
                  runCatching { uriHandler.openUri(link) }.onFailure {
                    Toast.makeText(context, nativeString("No browser available"), Toast.LENGTH_SHORT).show()
                  }
                }
              },
            )
            add(ClawSheetAction(nativeString("Share link"), ClawIcons.Share) { if (linkCurrent()) shareChatMessage(context, link) })
            add(ClawSheetAction(nativeString("Copy link"), ClawIcons.Copy) { if (linkCurrent()) copyChatText(context, link) })
          }
          if (transcript.isNotBlank() && onDetails != null) {
            add(
              ClawSheetAction(nativeString("Copy loaded transcript"), ClawIcons.Copy) {
                if (current()) {
                  if (transcript.length > 200_000) {
                    Toast.makeText(context, nativeString("Transcript too large to copy"), Toast.LENGTH_SHORT).show()
                  } else {
                    copyChatText(context, transcript)
                  }
                }
              },
            )
          }
        },
      ),
  )
}
