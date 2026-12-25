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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.dp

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
    get() = attention ?: failure ?: working ?: channel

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
) {
  val colors = ClawTheme.colors
  val background = colors.rowBackground(surface, state.selected)
  val caption = colors.captionColorOn(background)
  val detail = state.detail
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = ClawTheme.spacing.xxs)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .background(if (state.selected) colors.fill else Color.Transparent)
        .combinedClickable(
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
        }.heightIn(min = if (detail == null) ClawTheme.spacing.row else 56.dp)
        .padding(start = ClawTheme.spacing.xs + startInset, end = ClawTheme.spacing.xs, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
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
    if (state.time != null) {
      Text(
        text = state.time,
        style = ClawTheme.type.rowCaption.tabularNumerals(),
        color = caption,
        maxLines = 1,
      )
    }
    SessionSlot(state.slot, caption)
  }
}

@Composable
private fun SessionSlot(
  slot: ClawSessionSlot?,
  spinnerColor: Color,
) {
  val colors = ClawTheme.colors
  Box(
    modifier = Modifier.size(16.dp).clearAndSetSemantics { },
    contentAlignment = Alignment.Center,
  ) {
    val tag = Modifier.testTag("claw-session-slot-${slot?.name}")
    when (slot) {
      ClawSessionSlot.Working -> {
        CircularProgressIndicator(
          modifier = tag.size(14.dp),
          color = spinnerColor,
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
        ClawStatusDot(colors.accent, modifier = tag)
      }

      null -> {}
    }
  }
}
