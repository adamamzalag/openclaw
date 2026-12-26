package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionManagementAction
import ai.openclaw.app.ui.SessionManagementItem
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawGroupedSwitchRow
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetActions
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.sessionManagementSheetGroups
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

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
  val onOpenManage: (() -> Unit)?,
  val onManage: (SessionManagementAction) -> Unit,
  /** Null when this Gateway has no Goals and the chat carries none. */
  val goal: ChatInfoGoal? = null,
)

@Immutable
internal data class ChatInfoGoal(
  val objective: String?,
  /** Without this, a chat that has no Goal reads None instead of offering to set one. */
  val canSet: Boolean,
  val onOpen: () -> Unit,
)

private const val GOAL_SUMMARY_MAX_CHARS = 40

/** The objective's first line, short enough to sit beside its label. */
internal fun chatGoalSummary(objective: String): String {
  val text = objective.trim()
  val line = text.lineSequence().first().trimEnd()
  if (line.length <= GOAL_SUMMARY_MAX_CHARS) return if (line.length == text.length) line else line + "…"
  val end = if (line[GOAL_SUMMARY_MAX_CHARS - 1].isHighSurrogate()) GOAL_SUMMARY_MAX_CHARS - 1 else GOAL_SUMMARY_MAX_CHARS
  return line.take(end).trimEnd() + "…"
}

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

/** The share of the row a goal may take, leaving its label room on the same line. */
private const val GOAL_VALUE_WIDTH_FRACTION = 0.7f

/** A value and chevron like the rows around it, but free text here ends in an ellipsis instead of wrapping under the label. */
@Composable
private fun ChatInfoGoalValue(summary: String) {
  Row(
    modifier = Modifier.fillMaxWidth(GOAL_VALUE_WIDTH_FRACTION),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
  ) {
    Text(
      text = summary,
      modifier = Modifier.weight(1f, fill = false),
      style = ClawTheme.type.body.tabularNumerals(),
      color = ClawTheme.colors.captionColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    ClawIcon(
      icon = ClawIcons.ChevronRight,
      contentDescription = null,
      size = ClawTheme.spacing.iconChevron,
      tint = ClawTheme.colors.captionColor,
    )
  }
}

@Composable
internal fun ChatInfoSheet(
  controller: ClawSheetController,
  info: ChatInfo,
) {
  ClawSheetContainer(controller = controller, title = nativeString("Chat info"), subtitle = info.title) { sheet ->
    fun leavingFor(action: (() -> Unit)?): (() -> Unit)? =
      action?.let {
        {
          sheet.update {
            controller.close()
            it()
          }
        }
      }
    val manage = info.manage.filter { it.action in quickManageActions }
    ClawGroupedCard(Modifier.padding(horizontal = ClawTheme.spacing.sm)) {
      ClawGroupedRow(title = nativeString("Model"), icon = ClawIcons.Providers, value = info.model, onClick = leavingFor(info.onChooseModel))
      ClawGroupedRow(
        title = nativeString("Folder"),
        icon = ClawIcons.Folder,
        value = if (info.stored) info.folder ?: nativeString("None") else nativeString("Unavailable"),
        onClick = leavingFor(info.onMoveToFolder),
      )
      info.goal?.let { goal ->
        val objective = goal.objective?.takeIf(String::isNotBlank)
        ClawGroupedRow(
          title = nativeString("Goal"),
          icon = ChatIcons.Target,
          value =
            when {
              objective != null -> null
              goal.canSet -> nativeString("Set goal")
              else -> nativeString("None")
            },
          onClick = leavingFor(goal.onOpen),
          trailing =
            objective?.let {
              { ChatInfoGoalValue(chatGoalSummary(it)) }
            },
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
      val muted = info.alertsMuted

      ClawGroupedSwitchRow(
        title = nativeString("Alerts for this chat"),
        enabled = muted != null,
        subtitle = if (muted == null) nativeString("Unavailable") else null,
        icon = if (muted == true) ClawIcons.BellOff else ClawIcons.Bell,
        checked = muted == false,
        onCheckedChange = { on -> sheet.update { info.onMuteAlerts(!on) } },
      )
      if (manage.isEmpty() || manage.size < info.manage.size) {
        ClawGroupedRow(
          title = nativeString("Manage chat…"),
          icon = ChatIcons.SlidersHorizontal,
          enabled = info.onOpenManage != null,
          onClick = leavingFor(info.onOpenManage),
        )
      }
    }
    if (manage.isNotEmpty()) {
      val actions = sessionManagementSheetGroups(manage, info.onManage).flatten()
      ClawGroupedCard(Modifier.padding(top = 12.dp).padding(horizontal = ClawTheme.spacing.sm)) {
        val inset = ClawTheme.spacing.xxs + ClawTheme.spacing.xs - ClawTheme.spacing.sm
        Column(
          Modifier.layout { measurable, constraints ->
            val extra = inset.roundToPx()
            val rows = measurable.measure(constraints.offset(horizontal = extra * 2))
            layout(rows.width - extra * 2, rows.height) { rows.place(-extra, 0) }
          },
        ) {
          ClawSheetActions(sheet, listOf(actions))
        }
      }
    }
  }
}
