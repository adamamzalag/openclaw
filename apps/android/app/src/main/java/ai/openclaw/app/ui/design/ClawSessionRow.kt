package ai.openclaw.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Least height of a thread row that has a second line. */
internal val ClawTwoLineRowHeight = 52.dp

internal enum class ClawSessionSlot {
  Working,
  Attention,
  Failure,
  Unread,
}

@Immutable
internal data class ClawSessionRowState(
  val title: String,
  val time: String? = null,
  val selected: Boolean = false,
  val working: String? = null,
  val attention: String? = null,
  val failure: String? = null,
  val channel: String? = null,
  val unread: String? = null,
  /** Says the open thread is folded inside this row. It has its own mark, so no layout or other status can hide it. */
  val containsCurrent: String? = null,
  /** [working] only repeats what the spinner shows, so it is announced but takes no second line. */
  val plainWorking: Boolean = false,
) {
  val slot: ClawSessionSlot?
    get() =
      when {
        working != null -> ClawSessionSlot.Working
        attention != null -> ClawSessionSlot.Attention
        failure != null -> ClawSessionSlot.Failure
        unread != null -> ClawSessionSlot.Unread
        else -> null
      }

  val detail: String?
    get() = attention ?: failure ?: working?.takeUnless { plainWorking } ?: channel

  val unseenStatus: String?
    get() =
      listOfNotNull(attention, failure, containsCurrent, working, unread)
        .filter { it != detail }
        .joinToString(", ")
        .ifEmpty { null }
}

@Immutable
internal data class ClawRowAction(
  val label: String,
  val onAction: () -> Unit,
)

/** Separates neighbouring rows: no line after a section's last row, whose next is null, and none touching a selected row. */
internal fun sessionRowNeedsDivider(
  selected: Boolean,
  nextSelected: Boolean?,
): Boolean = !selected && nextSelected == false

/** Draws the line between two rows, from this row's title to its trailing edge, without adding height. */
internal fun Modifier.sessionRowDivider(
  color: Color?,
  start: Dp,
): Modifier =
  if (color == null) {
    this
  } else {
    drawBehind {
      val thickness = 1.dp.toPx()
      val inset = start.toPx()
      drawRect(
        color = color,
        topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) 0f else inset, size.height - thickness),
        size = Size(size.width - inset, thickness),
      )
    }
  }

@Composable
internal fun ClawSessionRow(
  state: ClawSessionRowState,
  surface: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  onLongClick: (() -> Unit)? = null,
  longClickLabel: String? = null,
  accessibilityActions: List<ClawRowAction> = emptyList(),
  startInset: Dp = 0.dp,
  /** The thread's own colour. It owns the leading edge, so a selected row that has one skips the selection bar. */
  stripeColor: Color? = null,
  /** See [sessionRowNeedsDivider]. */
  showDivider: Boolean = false,
  /** Space beside the selection tint. */
  edgeInset: Dp = ClawTheme.spacing.xxs,
) {
  val colors = ClawTheme.colors
  val background = colors.rowBackground(surface, state.selected)
  val marker = colors.selectionMarkerOn(background)
  val caption = colors.captionColorOn(background)
  val detail = state.detail
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .sessionRowDivider(if (showDivider) colors.hairlineOn(surface) else null, start = edgeInset + ClawTheme.spacing.xs + startInset)
        .padding(horizontal = edgeInset)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .background(if (state.selected) colors.selection else Color.Transparent)
        .sessionColorStripe(stripeColor ?: marker.takeIf { state.selected })
        .combinedClickable(
          interactionSource = null,
          indication = ripple(color = marker),
          role = Role.Button,
          onLongClickLabel = longClickLabel,
          onLongClick = onLongClick,
          onClick = onClick,
        ).semantics {
          selected = state.selected
          state.unseenStatus?.let { stateDescription = it }
          if (accessibilityActions.isNotEmpty()) {
            customActions =
              accessibilityActions.map { action ->
                CustomAccessibilityAction(action.label) {
                  action.onAction()
                  true
                }
              }
          }
        }.heightIn(min = if (detail == null) ClawTheme.spacing.row else ClawTwoLineRowHeight)
        .padding(start = ClawTheme.spacing.xs + startInset, end = ClawTheme.spacing.xs, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = state.title,
        style = ClawTheme.type.row,
        fontWeight = if (state.selected || state.unread != null) FontWeight.SemiBold else null,
        color = colors.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (detail != null) {
        val needsAction = state.attention != null || state.failure != null
        Text(
          text = detail,
          style = ClawTheme.type.rowCaption,
          fontWeight = if (needsAction) FontWeight.SemiBold else null,
          color =
            when {
              state.attention != null -> colors.statusColorOn(colors.warning, background)
              state.failure != null -> colors.statusColorOn(colors.danger, background)
              else -> caption
            },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    if (state.containsCurrent != null) {
      // The row's state description, or its second line, already says this.
      ClawIcon(ClawIcons.Chat, contentDescription = null, modifier = Modifier.testTag("claw-session-contains-current"), size = 16.dp, tint = colors.text)
    }
    // Status sits before the time, so every time ends on the row's edge.
    state.slot?.let { SessionSlot(it, marker) }
    if (state.time != null) {
      Text(
        text = state.time,
        style = ClawTheme.type.rowCaption.tabularNumerals(),
        color = if (state.unread != null) colors.accentInkOn(background) else caption,
        maxLines = 1,
      )
    }
  }
}

/** Keeps accent markers (selection bar, working spinner, unread dot) at >= 3:1 against the supplied row background(s). */
internal fun ClawColors.selectionMarkerOn(
  background: Color,
  secondaryBackground: Color? = null,
): Color {
  val tones = sequenceOf(selectionMarker, accentBorder) + (1..9).asSequence().map { step -> lerp(selectionMarker, text, step / 10f) }
  return tones.firstOrNull { tone ->
    contrastRatio(tone, background) >= 3f && (secondaryBackground == null || contrastRatio(tone, secondaryBackground) >= 3f)
  } ?: text
}

@Composable
private fun SessionSlot(
  slot: ClawSessionSlot,
  marker: Color,
) {
  val colors = ClawTheme.colors
  Box(
    modifier = Modifier.size(16.dp).clearAndSetSemantics { },
    contentAlignment = Alignment.Center,
  ) {
    val tag = Modifier.testTag("claw-session-slot-${slot.name}")
    when (slot) {
      ClawSessionSlot.Working -> {
        CircularProgressIndicator(
          modifier = tag.size(14.dp),
          color = marker,
          strokeWidth = 1.67.dp,
          trackColor = Color.Transparent,
        )
      }

      ClawSessionSlot.Attention -> {
        ClawIcon(ClawIcons.AlertCircle, contentDescription = null, modifier = tag, size = 16.dp, tint = colors.warning)
      }

      ClawSessionSlot.Failure -> {
        ClawIcon(ClawIcons.AlertCircle, contentDescription = null, modifier = tag, size = 16.dp, tint = colors.danger)
      }

      ClawSessionSlot.Unread -> {
        ClawStatusDot(marker, modifier = tag)
      }
    }
  }
}
