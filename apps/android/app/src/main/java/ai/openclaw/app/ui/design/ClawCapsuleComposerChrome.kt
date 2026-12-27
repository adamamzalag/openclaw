package ai.openclaw.app.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ClawCapsuleComposerChrome(
  leading: @Composable () -> Unit,
  trailing: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  options: @Composable () -> Unit = {},
  details: (@Composable () -> Unit)? = null,
  field: @Composable () -> Unit,
) {
  val colors = ClawTheme.colors
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = colors.surface,
    contentColor = colors.text,
    border = BorderStroke(1.dp, colors.hairlineStrong),
    shadowElevation = if (colors.isDark) 0.dp else 3.dp,
  ) {
    Box {
      Column {
        Box(
          Modifier
            .weight(1f, fill = false)
            .fillMaxWidth()
            .padding(start = 14.dp, end = if (details == null) 14.dp else 48.dp, top = 12.dp, bottom = 8.dp),
          propagateMinConstraints = true,
        ) {
          field()
        }
        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 1.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          leading()
          Box(Modifier.weight(1f)) { options() }
          trailing()
        }
      }
      if (details != null) Box(Modifier.align(Alignment.TopEnd)) { details() }
    }
  }
}

@Composable
internal fun ClawChatPill(
  modifier: Modifier = Modifier,
  contentColor: Color = ClawTheme.colors.text,
  content: @Composable RowScope.() -> Unit,
) {
  val colors = ClawTheme.colors
  Box(modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
    Surface(
      color = colors.surface.copy(alpha = if (colors.isDark) 0.90f else 0.94f),
      contentColor = contentColor,
      shape = CircleShape,
      border = BorderStroke(1.dp, colors.hairlineStrong),
      shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
      Row(
        modifier = Modifier.heightIn(min = ClawTheme.spacing.control).padding(horizontal = CLAW_CHAT_PILL_PADDING, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
      )
    }
  }
}

internal val CLAW_CHAT_PILL_PADDING = 14.dp

@Immutable
internal data class ClawActivityPill(
  val key: String,
  val label: String,
  val icon: ImageVector? = null,
  val working: Boolean = false,
  /** Stands in for [label] where the row is tight; the label is still spoken. */
  val count: Int? = null,
  val onClick: () -> Unit,
)

@Composable
internal fun ClawActivityPillStrip(
  pills: List<ClawActivityPill>,
  modifier: Modifier = Modifier,
) {
  if (pills.isEmpty()) return
  ClawActivityPillStrip(modifier.padding(horizontal = ClawTheme.spacing.sm)) {
    pills.forEach { pill -> key(pill.key) { ActivityPill(pill) } }
  }
}

@Composable
internal fun ClawActivityPillStrip(
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    content()
  }
}

@Composable
internal fun ActivityPill(
  pill: ClawActivityPill,
  dense: Boolean = false,
) {
  val count = pill.count?.takeIf { dense }?.toString()
  val colors = ClawTheme.colors
  val interactionSource = remember { MutableInteractionSource() }
  ClawChatPill(
    modifier =
      Modifier.clickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.Button,
        onClick = pill.onClick,
      ),
    contentColor = colors.textMuted,
  ) {
    if (pill.working) {
      CircularProgressIndicator(
        modifier = Modifier.size(14.dp).clearAndSetSemantics { },
        color = colors.selectionMarker,
        strokeWidth = 1.67.dp,
        trackColor = Color.Transparent,
      )
    } else if (pill.icon != null) {
      ClawIcon(pill.icon, contentDescription = null, size = 16.dp)
    }
    Text(
      text = count ?: pill.label,
      style = ClawTheme.type.sectionQuiet.tabularNumerals(),
      maxLines = 1,
      modifier = Modifier.widthIn(max = 200.dp).semantics { if (count != null) contentDescription = pill.label },
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
internal fun ClawJumpToLatestPill(
  visible: Boolean,
  contentDescription: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = visible,
    modifier = modifier,
    enter = fadeIn(rememberClawMotionSpec(ClawMotion.ExpandDurationMs)),
    exit = fadeOut(rememberClawMotionSpec(ClawMotion.ExpandDurationMs)),
  ) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
      modifier =
        Modifier
          .size(48.dp)
          .clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = onClick,
          ).semantics { this.contentDescription = contentDescription },
      contentAlignment = Alignment.Center,
    ) {
      val colors = ClawTheme.colors
      Surface(
        modifier = Modifier.size(40.dp),
        color = colors.surface,
        shape = CircleShape,
        border = BorderStroke(1.dp, colors.hairlineStrong),
        shadowElevation = if (colors.isDark) 0.dp else 2.dp,
      ) {
        Box(contentAlignment = Alignment.Center) {
          ClawIcon(ClawIcons.ArrowDown, contentDescription = null, size = 20.dp, tint = colors.text)
        }
      }
    }
  }
}
