package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatPlanStepStatus
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ActivityPill
import ai.openclaw.app.ui.design.CLAW_CHAT_PILL_PADDING
import ai.openclaw.app.ui.design.ClawActivityPill
import ai.openclaw.app.ui.design.ClawChatPill
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineStrongOn
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val ATTACHMENT_PILL_MAX_WIDTH = 240.dp
private val PILL_TEXT_MAX_WIDTH = 200.dp
private const val PROGRESS_PILL_SHARED_FRACTION = 0.5f

/** Beside other pills the count comes first; below this width the step's name would be cut to a letter or two. */
private val PROGRESS_PILL_STEP_MIN_WIDTH = 200.dp

/** What a dense row keeps for the other pills: one icon with a two-digit count. */
private val DENSE_PILLS_MIN_WIDTH = 64.dp

internal fun chatComposerStripVisible(
  attachments: List<PendingAttachment>,
  dictationState: ChatDictationState,
  preparingAttachments: Boolean,
  queuingMessage: Boolean,
  progressCard: ChatProgressCard?,
): Boolean = attachments.isNotEmpty() || dictationState.isActive || preparingAttachments || queuingMessage || progressCard != null

/**
 * The one row above the composer: what will be sent, what is being captured, and what the run is doing. [dense] shares
 * that row with a reply, so pills keep their counts whole, drop the rest and take no more width than that needs.
 */
@Composable
internal fun ChatComposerPillStrip(
  attachments: List<PendingAttachment>,
  onRemoveAttachment: (String) -> Unit,
  activity: ChatComposerActivityState?,
  pills: List<ClawActivityPill>,
  progressCard: ChatProgressCard?,
  hasActiveRun: Boolean,
  progressCardPaused: Boolean,
  progressOpen: Boolean,
  onOpenProgress: () -> Unit,
  dense: Boolean = false,
) {
  BoxWithConstraints(if (dense) Modifier else Modifier.fillMaxWidth()) {
    // Capture the composer width before horizontal scrolling makes the row unbounded.
    val pillMaxWidth = minOf(ATTACHMENT_PILL_MAX_WIDTH, maxWidth)
    val scrollingPills = attachments.isNotEmpty() || activity?.visible == true || pills.isNotEmpty()
    // Progress sits outside the scrolling part, so no number of other pills can push it off screen.
    val progressMaxWidth =
      when {
        !scrollingPills -> maxWidth
        dense -> maxWidth - DENSE_PILLS_MIN_WIDTH - ClawTheme.spacing.xxs
        else -> maxWidth * PROGRESS_PILL_SHARED_FRACTION
      }
    val showStep = !dense && (!scrollingPills || progressMaxWidth >= PROGRESS_PILL_STEP_MIN_WIDTH * LocalDensity.current.fontScale)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs)) {
      if (scrollingPills) {
        Row(
          modifier = Modifier.weight(1f, fill = false).testTag("chat-activity-strip").horizontalScroll(rememberScrollState()),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
        ) {
          attachments.forEach { attachment ->
            key(attachment.id) { AttachmentPill(attachment, pillMaxWidth, onRemove = { onRemoveAttachment(attachment.id) }) }
          }
          activity?.let { ActivityPills(it) }
          pills.forEach { pill -> key(pill.key) { ActivityPill(pill, dense) } }
        }
      }
      progressCard?.let { card ->
        ProgressPill(card, hasActiveRun, progressCardPaused, progressOpen, progressMaxWidth, onOpenProgress, dense, showStep)
      }
    }
  }
}

internal data class ChatComposerActivityState(
  val dictation: ChatDictationState,
  val partialTranscript: String,
  val preparingAttachments: Boolean,
  val queuingMessage: Boolean,
) {
  val visible: Boolean get() = dictation.isActive || preparingAttachments || queuingMessage
}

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

internal data class ProgressPosition(
  val complete: Boolean,
  val step: ai.openclaw.app.chat.ChatPlanStep?,
  val position: Int,
)

internal fun progressPosition(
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

/** The short form counts the step being worked on; a finished plan has none, so it reads as a plain total. */
internal fun progressStepLabel(
  card: ChatProgressCard,
  progress: ProgressPosition,
): String =
  if (progress.complete) {
    nativeString("\$done of \$total", card.steps.size, card.steps.size)
  } else {
    nativeString("Step \$currentPosition of \$total", progress.position, card.steps.size)
  }

/** The step in progress and the steps finished are different numbers, so the full form names both. */
internal fun progressFullLabel(
  card: ChatProgressCard,
  progress: ProgressPosition,
): String =
  if (progress.complete) {
    nativeString("\$done of \$total complete", card.steps.size, card.steps.size)
  } else {
    nativeString(
      "Step \$currentPosition of \$total \u00b7 \$done complete",
      progress.position,
      card.steps.size,
      card.steps.count { it.status == ChatPlanStepStatus.Completed },
    )
  }

@Composable
private fun ProgressPill(
  card: ChatProgressCard,
  hasActiveRun: Boolean,
  paused: Boolean,
  open: Boolean,
  maxWidth: Dp,
  onOpen: () -> Unit,
  dense: Boolean,
  showStep: Boolean,
) {
  val progress = progressPosition(card, hasActiveRun)
  // Without steps the note is all there is to show.
  val countOnly = dense && card.steps.isNotEmpty()
  val stepShown = showStep || card.steps.isEmpty()
  val openLabel = nativeString("Expand progress card")
  val interactionSource = remember { MutableInteractionSource() }
  ClawChatPill(
    modifier =
      Modifier
        .widthIn(max = maxWidth)
        .testTag("chat-progress-pill")
        .clickable(interactionSource = interactionSource, indication = null, onClickLabel = openLabel.takeIf { countOnly }, role = Role.Button, onClick = onOpen),
    contentColor = ClawTheme.colors.captionColorOn(ClawTheme.colors.surface),
  ) {
    if (!countOnly) {
      when {
        progress.complete -> ClawIcon(ClawIcons.Check, contentDescription = nativeString("Completed"), tint = ClawTheme.colors.success, size = 14.dp)
        progress.step != null -> PlanStepMarker(progress.step.status, paused = paused, announcePause = !open)
      }
    }
    if (stepShown) {
      Text(
        text = progress.step?.step ?: nativeString("Progress note"),
        modifier = Modifier.weight(1f, fill = false).widthIn(max = PILL_TEXT_MAX_WIDTH),
        style = ClawTheme.type.sectionQuiet,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (card.steps.isNotEmpty()) {
      val full = progressFullLabel(card, progress)
      val unseen = listOfNotNull(nativeString("Paused").takeIf { paused && countOnly }, progress.step?.step?.takeUnless { stepShown })
      val spoken = (unseen + full).joinToString(" \u00b7 ")
      val style = ClawTheme.type.rowCaption.tabularNumerals()
      val label = progressStepLabel(card, progress)
      // An ellipsis would eat the numbers, so where the words do not fit only the numbers stay.
      val fits = !countOnly || rememberTextMeasurer().measure(label, style, maxLines = 1).size.width <= with(LocalDensity.current) { (maxWidth - CLAW_CHAT_PILL_PADDING * 2).roundToPx() }
      Text(
        text = if (fits) label else "${progress.position}/${card.steps.size}",
        modifier = Modifier.semantics { contentDescription = spoken },
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (!countOnly) ClawIcon(ChatIcons.ChevronUp, contentDescription = openLabel, size = ClawTheme.spacing.iconChevron)
  }
}

@Composable
internal fun PlanStepMarker(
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
