package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatPlanStepStatus
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatProgressRefresh
import ai.openclaw.app.chat.ChatProgressRefreshPhase
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawSheetReset
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.ui.design.statusColorOn
import ai.openclaw.app.ui.relativeSessionTime
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The full plan behind the progress pill. [onRefresh] is null when this device or Gateway cannot ask for a new one. */
@Composable
internal fun ChatProgressSheet(
  controller: ClawSheetController,
  card: ChatProgressCard,
  hasActiveRun: Boolean,
  paused: Boolean,
  refresh: ChatProgressRefresh?,
  onRefresh: (() -> Unit)?,
) {
  val steps = card.steps
  val progress = progressPosition(card, hasActiveRun)
  val activityTime = relativeSessionTime(card.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis())
  val activityLabel =
    if (progress.complete) {
      nativeString("Completed \$activityTime", activityTime)
    } else {
      nativeString("Updated \$activityTime", activityTime)
    }
  val phase = refresh?.phase
  val refreshLabel =
    when (phase) {
      ChatProgressRefreshPhase.Pending -> nativeString("Refreshing…")
      ChatProgressRefreshPhase.Failed, ChatProgressRefreshPhase.TimedOut -> nativeString("Try again")
      ChatProgressRefreshPhase.Updated, null -> nativeString("Refresh")
    }
  ClawSheetContainer(
    controller = controller,
    title = nativeString("Task progress"),
    subtitle =
      if (steps.isEmpty()) {
        activityLabel
      } else {
        nativeString("\$activityLabel \u00b7 \$progressLabel", activityLabel, progressFullLabel(card, progress))
      },
    reset = onRefresh?.let { ClawSheetReset(refreshLabel, enabled = phase != ChatProgressRefreshPhase.Pending, onReset = it) },
    doneLabel = nativeString("Close"),
    // A long plan scrolls under its title, so Refresh and Close stay within reach.
    scrollable = false,
  ) {
    ChatProgressContent(
      card = card,
      hasActiveRun = hasActiveRun,
      paused = paused,
      refreshPhase = phase.takeIf { onRefresh != null },
      modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
    )
  }
}

/** The plan itself, without a sheet around it. */
@Composable
internal fun ChatProgressContent(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
  paused: Boolean,
  refreshPhase: ChatProgressRefreshPhase?,
  modifier: Modifier = Modifier,
) {
  val steps = card.steps
  val progress = progressPosition(card, hasActiveRun)
  val surface = ClawTheme.colors.sheetBackground
  Column(
    modifier = modifier.fillMaxWidth().testTag("chat-progress-card").padding(horizontal = 20.dp, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (refreshPhase != null) ProgressRefreshStatus(refreshPhase)
    if (steps.isNotEmpty()) {
      val done = steps.count { it.status == ChatPlanStepStatus.Completed }
      val description = nativeString("\$done of \$total steps done", done, steps.size)
      LinearProgressIndicator(
        progress = { done.toFloat() / steps.size },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        color = if (progress.complete) ClawTheme.colors.success else ClawTheme.colors.selectionMarker,
        trackColor = ClawTheme.colors.fill,
        drawStopIndicator = {},
      )
    }
    card.markdown?.let { markdown ->
      CompositionLocalProvider(LocalChatMarkdownSurface provides surface) {
        ChatMarkdown(text = markdown, textColor = ClawTheme.colors.text, isStreaming = false, progressBars = true)
      }
    }
    steps.forEach { step ->
      val current = step.status == ChatPlanStepStatus.InProgress && !paused
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanStepMarker(status = step.status, paused = paused)
        Text(
          text = step.step,
          style = if (current) ClawTheme.type.body.copy(fontWeight = FontWeight.SemiBold) else ClawTheme.type.body,
          color = if (current) ClawTheme.colors.text else ClawTheme.colors.captionColorOn(surface),
        )
      }
    }
  }
}

@Composable
private fun ProgressRefreshStatus(phase: ChatProgressRefreshPhase) {
  val surface = ClawTheme.colors.sheetBackground
  val problem = phase == ChatProgressRefreshPhase.Failed || phase == ChatProgressRefreshPhase.TimedOut
  Text(
    text =
      when (phase) {
        ChatProgressRefreshPhase.Pending -> nativeString("Asking OpenClaw for the latest progress…")
        ChatProgressRefreshPhase.Updated -> nativeString("Progress is up to date.")
        ChatProgressRefreshPhase.Failed -> nativeString("Couldn’t refresh progress. Check your connection, then try again.")
        ChatProgressRefreshPhase.TimedOut -> nativeString("No update has arrived yet. Try again to check.")
      },
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    style = ClawTheme.type.rowCaption,
    color = if (problem) ClawTheme.colors.statusColorOn(ClawTheme.colors.warning, surface) else ClawTheme.colors.captionColorOn(surface),
  )
}
