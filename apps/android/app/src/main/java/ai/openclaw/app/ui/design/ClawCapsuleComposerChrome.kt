package ai.openclaw.app.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp

private const val ComposerDropEnd = 0.5f

@Composable
internal fun ClawCapsuleComposerChrome(
  expanded: Boolean,
  leading: @Composable () -> Unit,
  trailing: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  options: @Composable () -> Unit = {},
  field: @Composable () -> Unit,
) {
  val progress by animateFloatAsState(
    targetValue = if (expanded) 1f else 0f,
    animationSpec = rememberClawMotionSpec(ClawMotion.ExpandDurationMs),
  )
  val drop = (progress / ComposerDropEnd).coerceIn(0f, 1f)
  val reveal = ((progress - ComposerDropEnd) / (1f - ComposerDropEnd)).coerceIn(0f, 1f)
  val shape = RoundedCornerShape(lerp(27.dp, ClawTheme.radii.sheetV3, progress))
  Layout(
    contents =
      listOf(
        { ComposerSlot { leading() } },
        { ComposerSlot(propagateMinConstraints = true) { field() } },
        { ComposerSlot { trailing() } },
        {
          ComposerSlot(Modifier.graphicsLayer { alpha = reveal }) {
            if (reveal > 0f) options()
          }
        },
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .clip(shape)
        .background(ClawTheme.colors.surface)
        .border(1.dp, ClawTheme.colors.hairlineStrong, shape),
  ) { (leadingSlot, fieldSlot, trailingSlot, optionSlot), constraints ->
    val width = constraints.maxWidth
    val inset = 3.dp.roundToPx()
    val fieldInset = 14.dp.roundToPx()
    val fieldTop = 13.dp.roundToPx()
    val fieldGap = 5.dp.roundToPx()

    val controls = Constraints(maxWidth = (width - 2 * inset).coerceAtLeast(0))
    val leadingItem = leadingSlot.single().measure(controls)
    val trailingItem = trailingSlot.single().measure(controls)
    val between = (controls.maxWidth - leadingItem.width - trailingItem.width).coerceAtLeast(0)
    val optionItem = optionSlot.single().measure(Constraints(maxWidth = between))
    val controlHeight = maxOf(48.dp.roundToPx(), leadingItem.height, trailingItem.height, optionItem.height)

    val fieldWidth = lerp(between, (width - 2 * fieldInset).coerceAtLeast(0), reveal)
    val chromeHeight = lerp(2 * inset, fieldTop + fieldGap + controlHeight + inset, drop)
    val fieldMaxHeight =
      if (constraints.hasBoundedHeight) (constraints.maxHeight - chromeHeight).coerceAtLeast(0) else Constraints.Infinity
    val fieldItem =
      fieldSlot.single().measure(Constraints(minWidth = fieldWidth, maxWidth = fieldWidth, maxHeight = fieldMaxHeight))

    val restingHeight = maxOf(54.dp.roundToPx(), maxOf(fieldItem.height, controlHeight) + 2 * inset)
    val openHeight = fieldTop + fieldItem.height + fieldGap + controlHeight + inset
    val height = constraints.constrainHeight(lerp(restingHeight, openHeight, drop))
    val controlTop = height - inset - controlHeight

    layout(width, height) {
      leadingItem.placeRelative(inset, controlTop + (controlHeight - leadingItem.height) / 2)
      optionItem.placeRelative(inset + leadingItem.width, controlTop + (controlHeight - optionItem.height) / 2)
      trailingItem.placeRelative(width - inset - trailingItem.width, controlTop + (controlHeight - trailingItem.height) / 2)
      fieldItem.placeRelative(
        lerp(inset + leadingItem.width, fieldInset, reveal),
        lerp((restingHeight - fieldItem.height) / 2, fieldTop, drop),
      )
    }
  }
}

@Composable
private fun ComposerSlot(
  modifier: Modifier = Modifier,
  propagateMinConstraints: Boolean = false,
  content: @Composable () -> Unit,
) {
  Box(modifier = modifier, propagateMinConstraints = propagateMinConstraints) {
    CompositionLocalProvider(LocalContentColor provides ClawTheme.colors.text, content = content)
  }
}

@Immutable
internal data class ClawActivityPill(
  val key: String,
  val label: String,
  val icon: ImageVector? = null,
  val working: Boolean = false,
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
internal fun ActivityPill(pill: ClawActivityPill) {
  val colors = ClawTheme.colors
  val interactionSource = remember { MutableInteractionSource() }
  ClawPillFrame(
    interactionSource = interactionSource,
    modifier =
      Modifier.clickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.Button,
        onClick = pill.onClick,
      ),
    color = colors.canvas,
    contentColor = colors.textMuted,
    borderColor = colors.hairlineStrongOn(colors.canvas),
  ) {
    if (pill.working) {
      CircularProgressIndicator(
        modifier = Modifier.size(14.dp).clearAndSetSemantics { },
        color = colors.captionColor,
        strokeWidth = 1.67.dp,
        trackColor = Color.Transparent,
      )
    } else if (pill.icon != null) {
      ClawIcon(pill.icon, contentDescription = null, size = 16.dp)
    }
    Text(text = pill.label, style = ClawTheme.type.sectionQuiet.tabularNumerals(), maxLines = 1, modifier = Modifier.widthIn(max = 200.dp), overflow = TextOverflow.Ellipsis)
  }
}

@Composable
internal fun ClawJumpToLatestPill(
  visible: Boolean,
  contentDescription: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  label: String? = null,
) {
  AnimatedVisibility(
    visible = visible,
    modifier = modifier,
    enter = fadeIn(rememberClawMotionSpec(ClawMotion.ExpandDurationMs)),
    exit = fadeOut(rememberClawMotionSpec(ClawMotion.ExpandDurationMs)),
  ) {
    val colors = ClawTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    ClawPillFrame(
      interactionSource = interactionSource,
      modifier =
        Modifier
          .clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = onClick,
          ).semantics { this.contentDescription = contentDescription },
      color = colors.surfaceRaised,
      borderColor = colors.hairlineStrongOn(colors.canvas),
    ) {
      ClawIcon(ClawIcons.ArrowDown, contentDescription = null, size = 16.dp)
      if (label != null) Text(text = label, style = ClawTheme.type.sectionQuiet.tabularNumerals(), maxLines = 1)
    }
  }
}
