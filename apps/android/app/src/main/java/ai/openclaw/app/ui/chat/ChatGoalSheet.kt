package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatGoalAction
import ai.openclaw.app.chat.ChatGoalStatus
import ai.openclaw.app.chat.ChatSessionGoal
import ai.openclaw.app.chat.SESSION_GOAL_MAX_CHARS
import ai.openclaw.app.chat.formatGoalUsage
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppAlertDialog
import ai.openclaw.app.ui.design.ClawDisabledAlpha
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.ui.design.statusColorOn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch

/** The open chat's Goal as its sheet shows it. */
@Immutable
internal data class ChatGoalInfo(
  /** The chat's live session; null while its row is unknown. A reset replaces it under the same chat. */
  val sessionId: String?,
  val goal: ChatSessionGoal?,
  /** An unfinished Goal can be reworded. */
  val canEdit: Boolean,
  /** A chat without an unfinished Goal can be given one. */
  val canStart: Boolean,
  val canClear: Boolean,
  /** Starting a Goal starts a turn, so it waits for the current reply. */
  val busy: Boolean,
  val saving: ChatGoalAction?,
  val error: String?,
) {
  val canWrite: Boolean get() = if (goal.isUnfinished) canEdit else canStart
}

private val ChatSessionGoal?.isUnfinished: Boolean
  get() = this != null && status != ChatGoalStatus.Complete

/** An achieved Goal cannot be reworded, so its editor starts empty for the next one. */
private val ChatSessionGoal?.editableObjective: String
  get() = this?.objective?.takeIf { isUnfinished }.orEmpty()

@Composable
internal fun chatGoalPillLabel(status: ChatGoalStatus): String =
  when (status) {
    ChatGoalStatus.Active -> nativeString("Goal active")
    ChatGoalStatus.Paused -> nativeString("Goal paused")
    ChatGoalStatus.Blocked -> nativeString("Goal blocked")
    ChatGoalStatus.UsageLimited -> nativeString("Goal usage limit")
    ChatGoalStatus.BudgetLimited -> nativeString("Goal budget reached")
    ChatGoalStatus.Complete -> nativeString("Goal achieved")
  }

@Composable
private fun chatGoalStatusLabel(status: ChatGoalStatus): String =
  when (status) {
    ChatGoalStatus.Active -> nativeString("Active")
    ChatGoalStatus.Paused -> nativeString("Paused")
    ChatGoalStatus.Blocked -> nativeString("Blocked")
    ChatGoalStatus.UsageLimited -> nativeString("Usage limit reached")
    ChatGoalStatus.BudgetLimited -> nativeString("Budget reached")
    ChatGoalStatus.Complete -> nativeString("Achieved")
  }

/**
 * [expectedSessionId] is the session this sheet was opened for. What is written here belongs to it alone, so a
 * reset closes the sheet. [submit] outlives the sheet; [onDone] runs only while the sheet that asked is still open.
 */
@Composable
internal fun ChatGoalSheet(
  controller: ClawSheetController,
  expectedSessionId: String?,
  info: ChatGoalInfo,
  submit: (expectedSessionId: String, action: ChatGoalAction) -> Deferred<Boolean>,
  onDismissError: () -> Unit,
  onDone: (ChatGoalAction) -> Unit,
) {
  // An open sheet keeps its place when its content grows, so this one fills the height and scrolls inside:
  // a longer goal or a new error can never push Save out of reach.
  ClawSheetContainer(controller = controller, title = nativeString("Goal"), scrollable = false) { sheet ->
    val scope = rememberCoroutineScope()
    val live = info.goal
    var base by remember { mutableStateOf(live) }
    var draft by remember { mutableStateOf(live.editableObjective) }
    // A sheet opened before its session is known has no editor yet, so it can take the first one it sees.
    var targetSessionId by remember { mutableStateOf(expectedSessionId) }
    val sessionReplaced = targetSessionId != null && info.sessionId != null && info.sessionId != targetSessionId
    LaunchedEffect(info.sessionId, sessionReplaced) {
      if (sessionReplaced) controller.close()
      if (targetSessionId == null) targetSessionId = info.sessionId
    }
    var confirmClearGoalId by remember { mutableStateOf<String?>(null) }
    // The confirmation names one Goal. If that Goal goes away, so does the question.
    LaunchedEffect(live?.id) {
      if (confirmClearGoalId != live?.id) confirmClearGoalId = null
    }
    val objective = draft.trim()
    val edited = objective != base.editableObjective.trim()
    val moved = live?.id != base?.id || live.editableObjective != base.editableObjective
    // Someone else changed the Goal under an unsaved edit. The words stay until the user chooses.
    val conflict = moved && edited && objective != live.editableObjective.trim() && info.saving == null
    LaunchedEffect(live, moved, edited, conflict, info.saving) {
      if (live == base || conflict || info.saving != null) return@LaunchedEffect
      base = live
      if (moved) draft = live.editableObjective
    }
    val shownError by rememberUpdatedState(info.error)
    val dismissError by rememberUpdatedState(onDismissError)
    DisposableEffect(Unit) {
      onDispose { if (shownError != null) dismissError() }
    }

    fun perform(action: ChatGoalAction) =
      sheet.update {
        val sessionId = targetSessionId?.takeUnless { sessionReplaced } ?: return@update
        val result = submit(sessionId, action)
        scope.launch {
          if (result.await()) {
            sheet.update {
              controller.close()
              onDone(action)
            }
          }
        }
      }

    val unfinished = base.isUnfinished
    val enabled = info.saving == null && !sessionReplaced
    val tooLong = objective.length > SESSION_GOAL_MAX_CHARS
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ClawTheme.spacing.sm),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
    ) {
      // A dropped connection withdraws write access; an unsaved edit stays in view until it returns.
      if (info.canWrite || edited) {
        ClawTextField(
          value = draft,
          onValueChange = { draft = it },
          placeholder = nativeString("What should OpenClaw work toward?"),
          modifier = Modifier.testTag("chat-goal-objective"),
          minLines = 3,
          maxLines = 8,
          enabled = enabled,
        )
      }
      if (live != null || !(info.canWrite || edited)) ChatGoalDetails(live, showObjective = !(live.isUnfinished && (info.canWrite || edited)))
      if (!unfinished && info.canStart) GoalNote(nativeString("OpenClaw starts working on the goal right away and keeps going until it is done or blocked."))
      if (!unfinished && info.canStart && info.busy) GoalNote(nativeString("Wait for this reply to finish before setting a goal."))
      if (tooLong) GoalNote(nativeString("Shorten the goal to 16,000 characters or fewer."), error = true)
      if (conflict) {
        GoalNote(nativeString("This goal changed somewhere else while you were editing."), error = true)
        ClawSecondaryButton(
          text = nativeString("Show the latest goal"),
          onClick = {
            base = live
            draft = live.editableObjective
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
      info.error?.let { GoalNote(it, error = true) }
      if (info.canWrite || edited) {
        ClawPrimaryButton(
          text = if (unfinished) nativeString("Save") else nativeString("Set goal"),
          onClick = { perform(base?.takeIf { unfinished }?.let { ChatGoalAction.Edit(it.id, objective) } ?: ChatGoalAction.Start(objective, completed = base)) },
          modifier = Modifier.fillMaxWidth(),
          enabled = enabled && info.canWrite && edited && objective.isNotEmpty() && !tooLong && !conflict && (unfinished || !info.busy),
          loading = info.saving != null && info.saving !is ChatGoalAction.Clear,
        )
      }
      if (live != null && info.canClear) {
        ClawGroupedCard { ClearGoalRow(enabled = enabled, onClick = { sheet.update { confirmClearGoalId = live.id } }) }
      }
    }
    confirmClearGoalId?.takeIf { it == live?.id && !sessionReplaced }?.let { goalId ->
      ClearGoalDialog(
        onDismiss = { confirmClearGoalId = null },
        onConfirm = {
          confirmClearGoalId = null
          perform(ChatGoalAction.Clear(goalId))
        },
      )
    }
  }
}

@Composable
private fun ChatGoalDetails(
  goal: ChatSessionGoal?,
  showObjective: Boolean,
) {
  ClawGroupedCard {
    if (goal == null) {
      ClawGroupedRow(title = nativeString("No goal"), icon = ChatIcons.Target)
      return@ClawGroupedCard
    }
    if (showObjective) ClawGroupedRow(title = goal.objective, icon = ChatIcons.Target)
    ClawGroupedRow(
      title = nativeString("Status"),
      icon = ClawIcons.Health,
      value = chatGoalStatusLabel(goal.status),
      needsAttention = goal.status in setOf(ChatGoalStatus.Blocked, ChatGoalStatus.UsageLimited, ChatGoalStatus.BudgetLimited),
    )
    formatGoalUsage(goal)?.let { usage ->
      ClawGroupedRow(title = nativeString("Tokens used"), icon = ClawIcons.Usage, value = usage)
    }
    goal.note?.let { note -> ClawGroupedRow(title = nativeString("Latest note"), icon = ClawIcons.File, subtitle = note) }
  }
}

@Composable
private fun GoalNote(
  text: String,
  error: Boolean = false,
) {
  val colors = ClawTheme.colors
  Text(
    text = text,
    modifier =
      Modifier
        .padding(horizontal = ClawTheme.spacing.xxs)
        .then(if (error) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
    style = ClawTheme.type.rowCaption,
    color = if (error) colors.statusColorOn(colors.danger, colors.sheetBackground) else colors.captionColor,
  )
}

@Composable
private fun ClearGoalRow(
  enabled: Boolean,
  onClick: () -> Unit,
) {
  val danger = ClawTheme.colors.statusColorOn(ClawTheme.colors.danger, ClawTheme.colors.surface)
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = ClawTheme.spacing.row)
        .alpha(if (enabled) 1f else ClawDisabledAlpha)
        .padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xxs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
  ) {
    ClawIcon(ClawIcons.Trash, contentDescription = null, size = ClawTheme.spacing.iconV3, tint = danger)
    Text(text = nativeString("Clear goal"), style = ClawTheme.type.row, color = danger)
  }
}

@Composable
private fun ClearGoalDialog(
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  val colors = ClawTheme.colors
  AppAlertDialog(
    onDismissRequest = onDismiss,
    containerColor = colors.surfaceRaised,
    title = { Text(nativeString("Clear this goal?"), style = ClawTheme.type.section, color = colors.text) },
    text = {
      Text(
        nativeString("OpenClaw stops working toward it. The conversation stays."),
        style = ClawTheme.type.body,
        color = colors.textMuted,
      )
    },
    confirmButton = { GoalDialogButton(nativeString("Clear"), colors.statusColorOn(colors.danger, colors.surfaceRaised), onConfirm) },
    dismissButton = { GoalDialogButton(nativeString("Cancel"), colors.text, onDismiss) },
  )
}

@Composable
private fun GoalDialogButton(
  text: String,
  color: Color,
  onClick: () -> Unit,
) {
  TextButton(onClick = onClick) { Text(text, style = ClawTheme.type.label, color = color) }
}
