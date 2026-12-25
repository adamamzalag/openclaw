package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatPlanStepStatus
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ActivityPill
import ai.openclaw.app.ui.design.ClawActivityPill
import ai.openclaw.app.ui.design.ClawActivityPillStrip
import ai.openclaw.app.ui.design.ClawChatPill
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineOn
import ai.openclaw.app.ui.design.hairlineStrongOn
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.design.tabularNumerals
import ai.openclaw.app.ui.relativeSessionTime
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val ATTACHMENT_PILL_MAX_WIDTH = 240.dp
private val PILL_TEXT_MAX_WIDTH = 200.dp

internal fun chatComposerStripVisible(
  attachments: List<PendingAttachment>,
  dictationState: ChatDictationState,
  preparingAttachments: Boolean,
  queuingMessage: Boolean,
  progressCard: ChatProgressCard?,
): Boolean = attachments.isNotEmpty() || dictationState.isActive || preparingAttachments || queuingMessage || progressCard != null

/** The one row above the composer: what will be sent, what is being captured, and what the run is doing. */
@Composable
internal fun ChatComposerPillStrip(
  attachments: List<PendingAttachment>,
  onRemoveAttachment: (String) -> Unit,
  activity: ChatComposerActivityState?,
  pills: List<ClawActivityPill>,
  progressCard: ChatProgressCard?,
  hasActiveRun: Boolean,
  progressCardPaused: Boolean,
  progressExpanded: Boolean,
  onProgressExpandedChange: (Boolean) -> Unit,
) {
  BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Capture the composer width before horizontal scrolling makes the row unbounded.
    val pillMaxWidth = minOf(ATTACHMENT_PILL_MAX_WIDTH, maxWidth)
    ClawActivityPillStrip(Modifier.testTag("chat-activity-strip")) {
      attachments.forEach { attachment ->
        key(attachment.id) { AttachmentPill(attachment, pillMaxWidth, onRemove = { onRemoveAttachment(attachment.id) }) }
      }
      activity?.let { ActivityPills(it) }
      pills.forEach { pill -> key(pill.key) { ActivityPill(pill) } }
      progressCard?.let { card -> ProgressPill(card, hasActiveRun, progressCardPaused, progressExpanded) { onProgressExpandedChange(!progressExpanded) } }
    }
  }
}

internal data class ChatComposerActivityState(
  val dictation: ChatDictationState,
  val partialTranscript: String,
  val preparingAttachments: Boolean,
  val queuingMessage: Boolean,
)

@Composable
private fun ActivityPills(activity: ChatComposerActivityState) {
  chatDictationLabel(activity.dictation)?.let { label ->
    StatusPill(label, listening = activity.dictation is ChatDictationState.Listening, detail = activity.partialTranscript)
  }
  if (activity.preparingAttachments) StatusPill(nativeString("Preparing attachments…"))
  if (activity.queuingMessage) StatusPill(nativeString("Queuing message…"))
}

@Composable
private fun StatusPill(
  label: String,
  listening: Boolean = false,
  detail: String = "",
) {
  ClawChatPill(
    contentColor = ClawTheme.colors.captionColorOn(ClawTheme.colors.surface),
  ) {
    ChatComposerActivityRow(label, listening)
    if (detail.isNotEmpty()) {
      // One line, keeping the words just spoken in view.
      Text(
        text = detail,
        modifier = Modifier.widthIn(max = PILL_TEXT_MAX_WIDTH),
        style = ClawTheme.type.rowCaption,
        color = ClawTheme.colors.text,
        maxLines = 1,
        overflow = TextOverflow.StartEllipsis,
      )
    }
  }
}

@Composable
internal fun chatDictationLabel(state: ChatDictationState): String? =
  when (state) {
    ChatDictationState.Starting -> nativeString("Starting dictation…")
    ChatDictationState.Listening -> nativeString("Listening…")
    ChatDictationState.Transcribing -> nativeString("Transcribing…")
    else -> null
  }

@Composable
internal fun ChatComposerActivityRow(
  label: String,
  listening: Boolean = false,
) {
  val quiet = ClawTheme.colors.captionColorOn(ClawTheme.colors.canvas)
  Row(
    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    if (listening) {
      ClawIcon(ClawIcons.Mic, contentDescription = null, tint = ClawTheme.colors.text, size = 14.dp)
    } else {
      CircularProgressIndicator(modifier = Modifier.size(14.dp), color = ClawTheme.colors.selectionMarker, strokeWidth = 1.67.dp)
    }
    Text(text = label, style = ClawTheme.type.sectionQuiet, color = quiet, maxLines = 1)
  }
}

@Composable
private fun AttachmentPill(
  attachment: PendingAttachment,
  maxWidth: Dp,
  onRemove: () -> Unit,
) {
  val surface = ClawTheme.colors.surface
  val quiet = ClawTheme.colors.captionColorOn(surface)
  val shape = RoundedCornerShape(ClawTheme.radii.pill)
  // The painted capsule is 36dp; the row keeps full 48dp targets for preview and remove.
  Box(Modifier.widthIn(max = maxWidth).height(ClawTheme.spacing.touchTarget)) {
    Box(
      Modifier
        .matchParentSize()
        .padding(vertical = 6.dp)
        .clip(shape)
        .background(surface)
        .border(1.dp, ClawTheme.colors.hairlineStrongOn(ClawTheme.colors.canvas), shape),
    )
    Row(Modifier.height(ClawTheme.spacing.touchTarget), verticalAlignment = Alignment.CenterVertically) {
      AttachmentPillLeading(attachment)
      Text(
        text =
          attachment.durationMs?.let { duration -> nativeString("Voice note · \${formatVoiceNoteDuration(duration)}", formatVoiceNoteDuration(duration)) }
            ?: attachment.fileName,
        modifier = Modifier.weight(1f, fill = false),
        style = ClawTheme.type.rowCaption,
        color = quiet,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      ChatRoundButton(onRemove, contentColor = ClawTheme.colors.text, background = ClawTheme.colors.fill) {
        ClawIcon(ClawIcons.Close, contentDescription = nativeString("Remove attachment"), size = 13.dp)
      }
    }
  }
}

@Composable
private fun AttachmentPillLeading(attachment: PendingAttachment) {
  val quiet = ClawTheme.colors.captionColorOn(ClawTheme.colors.surface)
  if (attachment.mimeType.startsWith("image/")) {
    val image = rememberBase64ImageState(attachment.base64, Base64ImageSource.Composer).image
    if (image != null) {
      var previewVisible by rememberSaveable(attachment.id) { mutableStateOf(false) }
      Box(
        Modifier
          .size(width = 44.dp, height = ClawTheme.spacing.touchTarget)
          .clickable(role = Role.Button, onClickLabel = nativeString("Open image preview")) { previewVisible = true },
        contentAlignment = Alignment.Center,
      ) {
        AttachmentThumbnail(image, attachment.mimeType)
      }
      if (previewVisible) ChatImageViewer(image = image, onDismiss = { previewVisible = false })
      return
    }
  }
  val videoThumbnail = remember(attachment.videoThumbnailBase64) { attachment.videoThumbnailBase64?.let(::decodeBase64Bitmap)?.asImageBitmap() }
  Box(Modifier.width(if (videoThumbnail == null) 38.dp else 44.dp), contentAlignment = Alignment.Center) {
    when {
      attachment.mimeType.startsWith("audio/") -> ClawIcon(ClawIcons.Mic, contentDescription = null, tint = quiet, size = 16.dp)
      videoThumbnail != null -> AttachmentThumbnail(videoThumbnail, null)
      attachment.mimeType.startsWith("video/") -> ClawIcon(ChatIcons.Video, contentDescription = null, tint = quiet, size = 16.dp)
      attachment.mimeType.startsWith("image/") -> ClawIcon(ChatIcons.Image, contentDescription = null, tint = quiet, size = 16.dp)
      else -> ClawIcon(ChatIcons.FileText, contentDescription = null, tint = quiet, size = 16.dp)
    }
  }
}

@Composable
private fun AttachmentThumbnail(
  image: ImageBitmap,
  description: String?,
) {
  Image(
    bitmap = image,
    contentDescription = description,
    contentScale = ContentScale.Crop,
    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(ClawTheme.radii.row)),
  )
}

internal fun progressCardIsComplete(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
): Boolean =
  if (card.steps.isEmpty()) {
    !hasActiveRun
  } else {
    card.steps.all { it.status == ChatPlanStepStatus.Completed }
  }

internal fun progressCardIsPaused(
  card: ChatProgressCard,
  activeRunCount: Int,
  session: ChatSessionEntry?,
): Boolean =
  card.steps.any { it.status == ChatPlanStepStatus.InProgress } &&
    activeRunCount == 0 &&
    session?.hasActiveSubagentRun != true

private data class ProgressPosition(
  val complete: Boolean,
  val step: ai.openclaw.app.chat.ChatPlanStep?,
  val position: Int,
)

private fun progressPosition(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
): ProgressPosition {
  val steps = card.steps
  val current =
    steps.firstOrNull { it.status == ChatPlanStepStatus.InProgress }
      ?: steps.firstOrNull { it.status == ChatPlanStepStatus.Pending }
      ?: steps.lastOrNull { it.status == ChatPlanStepStatus.Completed }
  val complete = progressCardIsComplete(card, hasActiveRun)
  return ProgressPosition(complete, current, if (complete) steps.size else (steps.indexOf(current) + 1).coerceAtLeast(1))
}

@Composable
private fun ProgressPill(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
  paused: Boolean,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  val progress = progressPosition(card, hasActiveRun)
  val interactionSource = remember { MutableInteractionSource() }
  ClawChatPill(
    modifier =
      Modifier
        .testTag("chat-progress-pill")
        .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onToggle),
    contentColor = ClawTheme.colors.captionColorOn(ClawTheme.colors.surface),
  ) {
    when {
      progress.complete -> ClawIcon(ClawIcons.Check, contentDescription = nativeString("Completed"), tint = ClawTheme.colors.success, size = 14.dp)
      progress.step != null -> PlanStepMarker(progress.step.status, paused = paused, announcePause = !expanded)
    }
    Text(
      text = progress.step?.step ?: nativeString("Progress note"),
      modifier = Modifier.widthIn(max = PILL_TEXT_MAX_WIDTH),
      style = ClawTheme.type.sectionQuiet,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    if (card.steps.isNotEmpty()) {
      Text(
        text = nativeString("\$currentPosition/\${steps.size}", progress.position, card.steps.size),
        style = ClawTheme.type.rowCaption.tabularNumerals(),
        maxLines = 1,
      )
    }
    ClawIcon(
      if (expanded) ClawIcons.ChevronDown else ChatIcons.ChevronUp,
      contentDescription = if (expanded) nativeString("Collapse progress card") else nativeString("Expand progress card"),
      size = ClawTheme.spacing.iconChevron,
    )
  }
}

/** Full plan behind the progress pill. It grows upward, so the composer never moves. */
@Composable
internal fun ChatProgressPanel(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
  paused: Boolean,
  modifier: Modifier = Modifier,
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
  val surface = ClawTheme.colors.surface
  val shape = RoundedCornerShape(ClawTheme.radii.group)
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(max = 240.dp)
        .testTag("chat-progress-card")
        .clip(shape)
        .background(surface)
        .border(1.dp, ClawTheme.colors.hairlineOn(surface), shape),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = nativeString("Task progress"),
        modifier = Modifier.weight(1f),
        style = ClawTheme.type.sectionQuiet,
        color = ClawTheme.colors.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text =
          if (steps.isEmpty()) {
            activityLabel
          } else {
            nativeString("\$activityLabel \u00b7 \$currentPosition/\${steps.size}", activityLabel, progress.position, steps.size)
          },
        style = ClawTheme.type.caption.tabularNumerals(),
        color = ClawTheme.colors.captionColorOn(surface),
        maxLines = 1,
      )
    }
    Column(
      modifier =
        Modifier
          .weight(1f, fill = false)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
            style = if (current) ClawTheme.type.rowCaption.copy(fontWeight = FontWeight.SemiBold) else ClawTheme.type.rowCaption,
            color = if (current) ClawTheme.colors.text else ClawTheme.colors.captionColorOn(surface),
          )
        }
      }
    }
  }
}

@Composable
private fun PlanStepMarker(
  status: ChatPlanStepStatus,
  paused: Boolean,
  announcePause: Boolean = true,
) {
  Box(modifier = Modifier.width(14.dp), contentAlignment = Alignment.Center) {
    if (status == ChatPlanStepStatus.Completed) {
      ClawIcon(ClawIcons.Check, contentDescription = null, tint = ClawTheme.colors.success, size = 14.dp)
    } else if (status == ChatPlanStepStatus.InProgress && paused) {
      ClawIcon(
        ChatIcons.Pause,
        contentDescription = if (announcePause) nativeString("Paused") else null,
        tint = ClawTheme.colors.captionColorOn(ClawTheme.colors.surface),
        size = 14.dp,
      )
    } else {
      Box(modifier = Modifier.size(8.dp).background(if (status == ChatPlanStepStatus.InProgress) ClawTheme.colors.text else ClawTheme.colors.textSubtle, CircleShape))
    }
  }
}
