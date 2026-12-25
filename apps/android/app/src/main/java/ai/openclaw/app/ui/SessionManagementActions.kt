package ai.openclaw.app.ui

import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.ChatNotificationSettings
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.chat.ChatSelection
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionMutationBinding
import ai.openclaw.app.chat.ChatSessionPatch
import ai.openclaw.app.chat.SessionSnooze
import ai.openclaw.app.chatNotificationSessionKey
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawRowAction
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawHaptics
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class SessionManagementAction {
  Pin,
  Unpin,
  Snooze,
  Wake,
  MarkRead,
  MarkUnread,
  MuteAlerts,
  UnmuteAlerts,
  MoveToFolder,
  Rename,
  Archive,
  Unarchive,
  Delete,
}

internal data class SessionManagementItem(
  val action: SessionManagementAction,
  val label: String,
  val enabled: Boolean = true,
)

private val SessionManagementAction.icon: ImageVector
  get() =
    when (this) {
      SessionManagementAction.Pin -> ClawIcons.Pin
      SessionManagementAction.Unpin -> ClawIcons.PinOff
      SessionManagementAction.Snooze, SessionManagementAction.Wake -> ClawIcons.Clock
      SessionManagementAction.MarkRead, SessionManagementAction.MarkUnread -> ClawIcons.Mail
      SessionManagementAction.MuteAlerts -> ClawIcons.BellOff
      SessionManagementAction.UnmuteAlerts -> ClawIcons.Bell
      SessionManagementAction.MoveToFolder -> ClawIcons.Folder
      SessionManagementAction.Rename -> ClawIcons.Pencil
      SessionManagementAction.Archive -> ClawIcons.Archive
      SessionManagementAction.Unarchive -> ClawIcons.ArchiveRestore
      SessionManagementAction.Delete -> ClawIcons.Trash
    }

/** Everyday actions, then organising, then what takes the chat off the list. */
private val SessionManagementAction.group: Int
  get() =
    when (this) {
      SessionManagementAction.MoveToFolder, SessionManagementAction.Rename -> 1
      SessionManagementAction.Archive, SessionManagementAction.Unarchive, SessionManagementAction.Delete -> 2
      else -> 0
    }

/** Archive can be undone, so only Delete is red. */
internal fun sessionManagementSheetGroups(
  items: List<SessionManagementItem>,
  onSelect: (SessionManagementAction) -> Unit,
): List<List<ClawSheetAction>> =
  items
    .groupBy { it.action.group }
    .toSortedMap()
    .values
    .map { group ->
      group.map { item ->
        ClawSheetAction(
          label = item.label,
          icon = item.action.icon,
          enabled = item.enabled,
          destructive = item.action == SessionManagementAction.Delete,
        ) { onSelect(item.action) }
      }
    }

/**
 * The Gateway only deletes archived sessions for a write-scoped operator, so active rows never offer it.
 * A null [alertsMuted] means this phone has no alert settings for the session's Gateway.
 * [canMoveToFolder] is set by screens that host the folder picker.
 */
internal fun sessionManagementItems(
  session: ChatSessionEntry,
  pinAccess: PersonalSessionPinAccess,
  nowMs: Long,
  alertsMuted: Boolean? = null,
  canMoveToFolder: Boolean = false,
): List<SessionManagementItem> =
  buildList {
    if (session.sessionId.isNullOrBlank()) return@buildList
    if (session.archived == true) {
      add(SessionManagementItem(SessionManagementAction.Unarchive, nativeString("Unarchive")))
      add(SessionManagementItem(SessionManagementAction.Delete, nativeString("Delete…")))
      return@buildList
    }
    val nextPinned = pinAccess.nextSessionPin(session, nowMs)
    add(
      SessionManagementItem(
        if (nextPinned == false) SessionManagementAction.Unpin else SessionManagementAction.Pin,
        pinAccess.sessionPinLabel(session, nextPinned),
        enabled = nextPinned != null,
      ),
    )
    if (canSnoozeSession(session)) {
      add(
        if (session.isSnoozed(nowMs)) {
          SessionManagementItem(SessionManagementAction.Wake, sessionWakeActionLabel(session, nowMs))
        } else {
          SessionManagementItem(SessionManagementAction.Snooze, nativeString("Snooze"))
        },
      )
    }
    add(
      if (session.unread == true) {
        SessionManagementItem(SessionManagementAction.MarkRead, nativeString("Mark as read"))
      } else {
        SessionManagementItem(SessionManagementAction.MarkUnread, nativeString("Mark as unread"))
      },
    )
    when (alertsMuted) {
      true -> {
        add(SessionManagementItem(SessionManagementAction.UnmuteAlerts, nativeString("Unmute alerts")))
      }

      false -> {
        add(SessionManagementItem(SessionManagementAction.MuteAlerts, nativeString("Mute alerts")))
      }

      null -> {}
    }
    if (canMoveToFolder) add(SessionManagementItem(SessionManagementAction.MoveToFolder, nativeString("Move to folder")))
    add(SessionManagementItem(SessionManagementAction.Rename, nativeString("Rename…")))
    add(SessionManagementItem(SessionManagementAction.Archive, nativeString("Archive")))
  }

internal fun PersonalSessionPinAccess.sessionPinLabel(
  session: ChatSessionEntry,
  nextPinned: Boolean?,
): String =
  when {
    this == PersonalSessionPinAccess.Unsupported -> nativeString("Update the Gateway to change personal session pins.")
    !canEdit(session.sharingRole) -> nativeString("Personal pins are read-only here.")
    nextPinned == false -> nativeString("Unpin")
    else -> nativeString("Pin")
  }

internal fun sessionWakeActionLabel(
  session: ChatSessionEntry,
  nowMs: Long,
): String = nativeString("Wake session · \$wakeLabel", SessionSnooze.wakeLabel(requireNotNull(session.localSnoozeWakeMs), nowMs))

internal fun SessionSnooze.Preset.actionLabel(): String {
  val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(wakeAtMs).atZone(ZoneId.systemDefault()))
  return nativeString("\$title · \$time", title, time)
}

/** A null [wakeAtMs] wakes the session now. */
internal fun ChatSessionEntry.snoozePatch(wakeAtMs: Long?): ChatSessionPatch =
  ChatSessionPatch(
    key = key,
    ownerAgentId = ownerAgentId,
    snoozedUntil = wakeAtMs,
    clearSnooze = wakeAtMs == null,
    expectedSessionId = sessionId,
  )

internal fun ChatSessionEntry.archivePatch(archived: Boolean): ChatSessionPatch =
  ChatSessionPatch(
    key = key,
    ownerAgentId = ownerAgentId,
    expectedSessionId = sessionId,
    archived = archived,
  )

/** Null when the owning agent is unknown, because "main" and "global" exist once per agent. */
internal fun ChatSessionEntry.notificationMuteKey(): String? {
  val agentId = ownerAgentId ?: if (key.startsWith("agent:")) "" else return null
  return chatNotificationSessionKey(agentId, key)
}

/** Null unless [settings] still belong to [scope], the viewer they were offered to. */
internal fun ChatSessionEntry.alertsMuted(
  settings: ChatNotificationSettings?,
  scope: ChatNotificationScope?,
): Boolean? {
  if (settings == null || settings.scope != scope) return null
  return notificationMuteKey()?.let { it in settings.preferences.mutedSessionKeys }
}

/** Search reaches past the loaded roster, but an older result must not stand in for a row the roster already has. */
internal fun manageableSessionRows(
  loaded: List<ChatSessionEntry>,
  found: List<ChatSessionEntry>,
): List<ChatSessionEntry> {
  val loadedKeys = loaded.mapTo(HashSet()) { it.key }
  return loaded + found.filterNot { it.key in loadedKeys }
}

/** Identity captured when management opens. A reused key, new connection or other agent must not inherit it. */
internal data class SessionManagementTarget(
  val key: String,
  val ownerAgentId: String?,
  val sessionId: String?,
  val binding: ChatSessionMutationBinding,
  /** The viewer whose alert settings were offered; null when none were loaded for this Gateway. */
  val notificationScope: ChatNotificationScope?,
) {
  fun matches(session: ChatSessionEntry): Boolean = session.key == key && session.ownerAgentId == ownerAgentId && session.sessionId == sessionId

  /** Null once [settings] belong to another Gateway or profile than the one this target was opened for. */
  fun alertsMuted(
    session: ChatSessionEntry,
    settings: ChatNotificationSettings?,
  ): Boolean? = session.alertsMuted(settings, notificationScope)
}

/** One frame's manageable sessions and the connection they were drawn for. */
internal data class SessionManagementRows(
  val sessions: List<ChatSessionEntry>,
  val gatewayStableId: String?,
  val connectionRevision: Long,
  val selection: ChatSelection?,
)

/** One open surface at a time, so a sheet is always gone before its dialog appears. */
internal sealed interface SessionManagementSurface {
  val target: SessionManagementTarget

  /** Shown in the shared sheet; the others are dialogs. */
  sealed interface Sheet : SessionManagementSurface

  /** [anchor] names one row occurrence; a session can be listed more than once. */
  data class Menu(
    override val target: SessionManagementTarget,
    val anchor: String,
  ) : Sheet

  data class Manage(
    override val target: SessionManagementTarget,
  ) : Sheet

  data class Rename(
    override val target: SessionManagementTarget,
    val initialName: String,
  ) : SessionManagementSurface

  data class Snooze(
    override val target: SessionManagementTarget,
    val presets: List<SessionSnooze.Preset>,
  ) : Sheet

  data class Delete(
    override val target: SessionManagementTarget,
  ) : SessionManagementSurface
}

@Stable
internal class SessionManagementState(
  private val viewModel: MainViewModel,
  val sheet: ClawSheetController,
  private val rendered: () -> SessionManagementRows,
  private val onCommitHaptic: () -> Unit,
  /** Null on screens without a folder picker, which then do not offer the move. */
  private val moveToFolder: () -> ((ChatSessionEntry) -> Unit)? = { null },
  private val offersFolders: () -> Boolean = { false },
) {
  /** Rows read this while composing, so it must not follow the callback itself, which can change every frame. */
  val canMoveToFolder: Boolean get() = offersFolders()

  private var requested by mutableStateOf<SessionManagementSurface?>(null)

  /** A sheet the user swiped away, or a fold closed, is no longer open. */
  val surface: SessionManagementSurface? get() = requested?.takeIf { it !is SessionManagementSurface.Sheet || sheet.isOpen }

  @Composable
  fun pinAccess(): PersonalSessionPinAccess = viewModel.personalSessionPinAccess.collectAsState().value

  @Composable
  fun notificationSettings(): ChatNotificationSettings? = viewModel.chatNotificationSettings.collectAsState().value

  fun openMenu(
    session: ChatSessionEntry,
    anchor: String,
  ) = open(target(session)?.let { SessionManagementSurface.Menu(it, anchor) })

  fun openManage(session: ChatSessionEntry) = open(target(session)?.let { SessionManagementSurface.Manage(it) })

  fun close() {
    sheet.close()
    requested = null
  }

  fun closeMenu() {
    if (surface is SessionManagementSurface.Menu) close()
  }

  fun closeIfStale() {
    if (surface?.let { current(it.target) } == null) close()
  }

  /** The live row for [target], or null once its connection, owner, identity or write access is gone. */
  fun current(target: SessionManagementTarget): ChatSessionEntry? {
    if (!target.binding.isCurrent()) return null
    val row = rendered().sessions.firstOrNull(target::matches) ?: return null
    return viewModel.writableChatSession(row)?.takeIf(target::matches)
  }

  /** The viewer whose alert settings this frame may offer; null when they belong to another Gateway. */
  fun alertScope(settings: ChatNotificationSettings?): ChatNotificationScope? = settings?.scope?.takeIf { it.gatewayStableId == rendered().gatewayStableId }

  /** The sheet's choices without opening it, for TalkBack's actions menu. Each is checked again when used. */
  fun rowActions(
    session: ChatSessionEntry,
    pinAccess: PersonalSessionPinAccess,
    nowMs: Long,
    alerts: ChatNotificationSettings?,
  ): List<ClawRowAction> {
    val scope = alertScope(alerts)
    return sessionManagementItems(session, pinAccess, nowMs, session.alertsMuted(alerts, scope), canMoveToFolder)
      .filter { it.enabled }
      .map { item -> ClawRowAction(item.label) { perform(session, item.action, scope) } }
  }

  /** Runs an action offered outside the sheet. [alertScope] is the viewer it was offered to. */
  fun perform(
    session: ChatSessionEntry,
    action: SessionManagementAction,
    alertScope: ChatNotificationScope?,
  ) {
    target(session, alertScope)?.let { select(it, action) }
  }

  fun select(
    target: SessionManagementTarget,
    action: SessionManagementAction,
  ) {
    when (action) {
      SessionManagementAction.Rename -> {
        open(current(target)?.let { SessionManagementSurface.Rename(target, it.label ?: it.displayName.orEmpty()) })
      }

      SessionManagementAction.MoveToFolder -> {
        close()
        current(target)?.let { session -> moveToFolder()?.invoke(session) }
      }

      SessionManagementAction.Snooze -> {
        open(SessionManagementSurface.Snooze(target, SessionSnooze.presets(System.currentTimeMillis())))
      }

      SessionManagementAction.Delete -> {
        open(SessionManagementSurface.Delete(target))
      }

      SessionManagementAction.Pin, SessionManagementAction.Unpin -> {
        patch(target, action) { ChatSessionPatch(key = it.key, ownerAgentId = it.ownerAgentId, pinned = action == SessionManagementAction.Pin) }
      }

      SessionManagementAction.Wake -> {
        patch(target, action) { it.snoozePatch(null) }
      }

      SessionManagementAction.MarkRead, SessionManagementAction.MarkUnread -> {
        patch(target, action) { ChatSessionPatch(key = it.key, ownerAgentId = it.ownerAgentId, expectedSessionId = it.sessionId, unread = action == SessionManagementAction.MarkUnread) }
      }

      SessionManagementAction.MuteAlerts, SessionManagementAction.UnmuteAlerts -> {
        setAlertsMuted(target, action)
      }

      SessionManagementAction.Archive, SessionManagementAction.Unarchive -> {
        patch(target, action) { it.archivePatch(action == SessionManagementAction.Archive) }
      }
    }
  }

  fun rename(
    target: SessionManagementTarget,
    name: String,
  ) {
    close()
    val label = name.trim()
    patch(target, SessionManagementAction.Rename) {
      ChatSessionPatch(
        key = it.key,
        ownerAgentId = it.ownerAgentId,
        expectedSessionId = it.sessionId,
        label = label.takeIf(String::isNotEmpty),
        clearLabel = label.isEmpty(),
      )
    }
  }

  fun snooze(
    target: SessionManagementTarget,
    wakeAtMs: Long,
  ) {
    patch(target, SessionManagementAction.Snooze) { it.snoozePatch(wakeAtMs) }
  }

  fun delete(target: SessionManagementTarget) {
    close()
    dispatch(target, SessionManagementAction.Delete) { viewModel.deleteChatSession(target.key, target.ownerAgentId, target.sessionId, target.binding) }
  }

  private fun open(next: SessionManagementSurface?) {
    close()
    requested = next?.takeIf { current(it.target) != null && (it !is SessionManagementSurface.Sheet || sheet.open()) }
  }

  private fun target(
    session: ChatSessionEntry,
    alertScope: ChatNotificationScope? = viewModel.chatNotificationSettings.value?.scope,
  ): SessionManagementTarget? {
    val frame = rendered()
    val binding = viewModel.captureSessionMutationBinding(session, frame.gatewayStableId, frame.connectionRevision, frame.selection) ?: return null
    return SessionManagementTarget(session.key, session.ownerAgentId, session.sessionId, binding, alertScope?.takeIf { it.gatewayStableId == binding.gatewayStableId })
  }

  private fun setAlertsMuted(
    target: SessionManagementTarget,
    action: SessionManagementAction,
  ) = dispatch(target, action) { session ->
    val scope = target.notificationScope ?: return@dispatch
    val key = session.notificationMuteKey() ?: return@dispatch
    viewModel.updateChatNotificationPreferences(scope) {
      it.copy(mutedSessionKeys = if (action == SessionManagementAction.MuteAlerts) it.mutedSessionKeys + key else it.mutedSessionKeys - key)
    }
  }

  private fun patch(
    target: SessionManagementTarget,
    action: SessionManagementAction,
    build: (ChatSessionEntry) -> ChatSessionPatch,
  ) = dispatch(target, action) {
    val patch = build(it)
    val accepted = viewModel.patchChatSession(patch, target.binding)
    if (accepted && (patch.pinned != null || patch.archived != null)) onCommitHaptic()
  }

  private fun dispatch(
    target: SessionManagementTarget,
    action: SessionManagementAction,
    command: suspend (ChatSessionEntry) -> Unit,
  ) {
    // An archive can outlast the screen that requested it; its acknowledgement still has to land.
    viewModel.viewModelScope.launch {
      val session = current(target) ?: return@launch
      val alertsMuted = target.alertsMuted(session, viewModel.chatNotificationSettings.value)
      val offered = sessionManagementItems(session, viewModel.personalSessionPinAccess.value, System.currentTimeMillis(), alertsMuted)
      if (offered.any { it.action == action && it.enabled }) command(session)
    }
  }
}

/**
 * [rows] are the sessions this screen may manage now; pass none while it is hidden or not ready.
 * A screen that manages only its open chat passes that [selection], so leaving the chat retires its dialogs.
 */
@Composable
internal fun rememberSessionManagement(
  viewModel: MainViewModel,
  rows: List<ChatSessionEntry>,
  selection: ChatSelection? = null,
  onMoveToFolder: ((ChatSessionEntry) -> Unit)? = null,
): SessionManagementState {
  val gatewayStableId by viewModel.activeGatewayStableId.collectAsState()
  val connectionRevision by viewModel.gatewayCatalogRevision.collectAsState()
  val connected by viewModel.isConnected.collectAsState()
  val handoff by viewModel.gatewayConnectionHandoff.collectAsState()
  val operatorScopes by viewModel.operatorScopes.collectAsState()
  val ownerAgentId by viewModel.chatSessionOwnerAgentId.collectAsState()
  val defaultAgentId by viewModel.gatewayDefaultAgentId.collectAsState()
  val rendered = SessionManagementRows(rows, gatewayStableId, connectionRevision, selection)
  val currentRendered by rememberUpdatedState(rendered)
  val currentMoveToFolder by rememberUpdatedState(onMoveToFolder)
  val offersFolders by rememberUpdatedState(onMoveToFolder != null)
  val sheet = rememberClawSheetController()
  val haptics = rememberClawHaptics()
  val state =
    remember(viewModel, sheet, haptics) {
      SessionManagementState(viewModel, sheet, rendered = { currentRendered }, onCommitHaptic = haptics::commit, moveToFolder = { currentMoveToFolder }, offersFolders = { offersFolders })
    }
  LaunchedEffect(state, rendered, connected, handoff, operatorScopes, ownerAgentId, defaultAgentId) { state.closeIfStale() }
  return state
}

@Composable
internal fun SessionActionsButton(
  state: SessionManagementState,
  session: ChatSessionEntry,
  anchor: String,
  title: String,
  enabled: Boolean,
) {
  val menu = (state.surface as? SessionManagementSurface.Menu)?.takeIf { it.anchor == anchor }
  ClawCircleIconButton(
    icon = ClawIcons.MoreHorizontal,
    contentDescription = nativeString("Actions for \$title", title),
    onClick = { state.openMenu(session, anchor) },
    enabled = enabled,
  )
  // Drawn by the tapped occurrence, so its sheet goes when that row does.
  if (menu != null) SessionManagementSheet(state, menu.target, title)
}

@Composable
internal fun SessionManagementDialogs(
  state: SessionManagementState,
) {
  when (val surface = state.surface) {
    null, is SessionManagementSurface.Menu -> {}

    is SessionManagementSurface.Manage -> {
      SessionManagementSheet(state, surface.target)
    }

    is SessionManagementSurface.Rename -> {
      SessionTextDialog(
        title = nativeString("Rename thread"),
        stateKey = surface.target.toString(),
        initialValue = surface.initialName,
        confirmLabel = nativeString("Rename"),
        allowEmpty = true,
        onDismiss = state::close,
        onConfirm = { state.rename(surface.target, it) },
      )
    }

    is SessionManagementSurface.Snooze -> {
      SessionSnoozeSheet(state.sheet, surface.presets) { state.snooze(surface.target, it) }
    }

    is SessionManagementSurface.Delete -> {
      SessionDeleteDialog(
        title = nativeString("Delete chat?"),
        text = nativeString("A copy of this chat is kept."),
        onDismiss = state::close,
        onConfirm = { state.delete(surface.target) },
      )
    }
  }
}

@Composable
private fun SessionManagementSheet(
  state: SessionManagementState,
  target: SessionManagementTarget,
  title: String? = null,
) {
  val session = state.current(target) ?: return
  val alertsMuted = target.alertsMuted(session, state.notificationSettings())
  val items = sessionManagementItems(session, state.pinAccess(), System.currentTimeMillis(), alertsMuted, state.canMoveToFolder)
  ClawActionSheet(
    controller = state.sheet,
    title = title ?: sessionPresentationTitle(session) { nativeString("Main thread") },
    subtitle = session.category?.trim()?.takeIf(String::isNotEmpty),
    groups = sessionManagementSheetGroups(items) { state.select(target, it) },
  )
}

@Composable
internal fun SessionSnoozeSheet(
  sheet: ClawSheetController,
  presets: List<SessionSnooze.Preset>,
  onSnooze: (Long) -> Unit,
) {
  ClawActionSheet(
    controller = sheet,
    title = nativeString("Snooze"),
    groups = listOf(presets.map { preset -> ClawSheetAction(preset.actionLabel(), ClawIcons.Clock) { onSnooze(preset.wakeAtMs) } }),
  )
}
