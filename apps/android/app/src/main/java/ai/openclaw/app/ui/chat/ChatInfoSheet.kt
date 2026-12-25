package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionManagementAction
import ai.openclaw.app.ui.SessionManagementItem
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawGroupedSwitchRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetActions
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.sessionManagementSheetGroups
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

/** One chat as its info sheet shows it. A null callback leaves the row readable but not tappable. */
@Immutable
internal data class ChatInfo(
  val title: String,
  val model: String,
  val onChooseModel: (() -> Unit)?,
  /** False for a chat the Gateway has not stored yet, which cannot be filed. */
  val stored: Boolean,
  val folder: String?,
  val onMoveToFolder: (() -> Unit)?,
  val context: String?,
  val onOpenContext: (() -> Unit)?,
  val compact: ChatInfoCompact?,
  /** Null when this phone has no alert settings for the chat's Gateway. */
  val alertsMuted: Boolean?,
  val onMuteAlerts: (Boolean) -> Unit,
  val manage: List<SessionManagementItem>,
  val onManage: (SessionManagementAction) -> Unit,
)

@Immutable
internal data class ChatInfoCompact(
  val running: Boolean,
  val enabled: Boolean,
  val onCompact: () -> Unit,
)

private val quickManageActions =
  setOf(
    SessionManagementAction.Pin,
    SessionManagementAction.Unpin,
    SessionManagementAction.Rename,
    SessionManagementAction.Archive,
    SessionManagementAction.Unarchive,
    SessionManagementAction.Delete,
  )

@Composable
internal fun ChatInfoSheet(
  controller: ClawSheetController,
  info: ChatInfo,
) {
  ClawSheetContainer(controller = controller, title = nativeString("Chat info"), subtitle = info.title) { sheet ->
    // Each of these opens or changes something else, so the sheet gets out of the way first.
    fun leavingFor(action: (() -> Unit)?): (() -> Unit)? = action?.let { { sheet.finish(it) } }
    ClawGroupedCard(Modifier.padding(horizontal = ClawTheme.spacing.sm)) {
      ClawGroupedRow(title = nativeString("Model"), icon = ClawIcons.Providers, value = info.model, onClick = leavingFor(info.onChooseModel))
      if (info.stored) {
        ClawGroupedRow(
          title = nativeString("Folder"),
          icon = ClawIcons.Folder,
          value = info.folder ?: nativeString("None"),
          onClick = leavingFor(info.onMoveToFolder),
        )
      }
      ClawGroupedRow(title = nativeString("Context"), icon = ClawIcons.Usage, value = info.context, onClick = leavingFor(info.onOpenContext))
      info.compact?.let { compact ->
        ClawGroupedRow(
          title = if (compact.running) nativeString("Compacting context…") else nativeString("Compact context"),
          subtitle = nativeString("Summarize older messages to free up space"),
          icon = ClawIcons.Compact,
          enabled = compact.enabled && !compact.running,
          onClick = leavingFor(compact.onCompact),
          // It acts here rather than leading somewhere, so it has no chevron.
          trailing = {},
        )
      }
      info.alertsMuted?.let { muted ->
        ClawGroupedSwitchRow(
          title = nativeString("Alerts for this chat"),
          icon = if (muted) ClawIcons.BellOff else ClawIcons.Bell,
          checked = !muted,
          onCheckedChange = { on -> sheet.update { info.onMuteAlerts(!on) } },
        )
      }
    }
    val manage = info.manage.filter { it.action in quickManageActions }
    if (manage.isNotEmpty()) {
      Spacer(Modifier.height(ClawTheme.spacing.xs))
      ClawSheetActions(sheet, sessionManagementSheetGroups(manage, info.onManage))
    }
  }
}
