package ai.openclaw.app.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val groupedRowDivider = 1.dp
private const val controlContrast = 3f

@Composable
internal fun ClawGroupedCard(
  modifier: Modifier = Modifier,
  header: String? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val colors = ClawTheme.colors
  Column(modifier = modifier.fillMaxWidth()) {
    if (header != null) {
      Text(
        text = header,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = ClawTheme.spacing.xxs).semantics { heading() },
        style = ClawTheme.type.sectionQuiet,
        color = colors.captionColor,
      )
    }
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(ClawTheme.radii.group),
      color = colors.surface,
      contentColor = colors.text,
      shadowElevation = colors.surfaceElevation,
      border = BorderStroke(1.dp, colors.hairline),
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth().layout { measurable, constraints ->
            val rows = measurable.measure(constraints)
            val hidden = groupedRowDivider.roundToPx()
            layout(rows.width, (rows.height - hidden).coerceAtLeast(0)) { rows.place(0, -hidden) }
          },
        content = content,
      )
    }
  }
}

@Composable
internal fun <T> ClawGroupedCard(
  items: List<T>,
  row: @Composable (T) -> Unit,
) {
  ClawGroupedCard { items.forEach { row(it) } }
}

@Composable
internal fun ClawGroupedRow(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  icon: ImageVector? = null,
  value: String? = null,
  titleMaxLines: Int = Int.MAX_VALUE,
  needsAttention: Boolean = false,
  enabled: Boolean = true,
  onClick: (() -> Unit)? = null,
  leading: (@Composable () -> Unit)? = null,
  trailing: (@Composable () -> Unit)? = null,
) {
  val colors = ClawTheme.colors
  val statusColor = if (needsAttention) colors.statusColorOn(colors.warning, colors.surface) else colors.captionColor
  GroupedRowFrame(
    title = title,
    subtitle = subtitle,
    titleMaxLines = titleMaxLines,
    subtitleColor = statusColor,
    icon = icon,
    leading = leading,
    enabled = enabled,
    interaction = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    modifier = modifier,
  ) {
    if (value != null || trailing != null || onClick != null) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (value != null) {
          Text(
            text = value,
            modifier = Modifier.weight(1f, fill = false),
            style = ClawTheme.type.body.tabularNumerals(),
            color = statusColor,
          )
        }
        if (trailing != null) {
          trailing()
        } else if (onClick != null) {
          ClawIcon(
            icon = ClawIcons.ChevronRight,
            contentDescription = null,
            size = ClawTheme.spacing.iconChevron,
            tint = ClawTheme.colors.captionColor,
          )
        }
      }
    }
  }
}

@Composable
internal fun ClawGroupedSelectionRow(
  title: String,
  selected: Boolean,
  subtitle: String?,
  icon: ImageVector? = null,
  value: String? = null,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  val colors = ClawTheme.colors
  ClawGroupedRow(
    title = title,
    subtitle = subtitle,
    icon = icon,
    value = value,
    enabled = enabled,
    modifier = Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    trailing = {
      Box(Modifier.size(ClawTheme.spacing.iconV3)) {
        if (selected) ClawIcon(ClawIcons.Check, contentDescription = null, tint = colors.accentInkOn(colors.surface))
      }
    },
  )
}

/** The brand accent. A custom accent too close to a card or sheet moves toward the text color until it shows. */
private fun ClawColors.switchOnTrack(): Color {
  val backgrounds = listOf(canvas, surface, surfaceRaised)
  val tones = sequenceOf(primary) + (1..9).asSequence().map { step -> lerp(primary, text, step / 10f) }
  return tones.firstOrNull { tone -> backgrounds.all { contrastRatio(tone, it) >= controlContrast } } ?: text
}

@Composable
internal fun clawSwitchColors(): SwitchColors {
  val colors = ClawTheme.colors
  val onTrack = colors.switchOnTrack()
  val onThumb = listOf(colors.primaryText, Color.White).firstOrNull { contrastRatio(it, onTrack) >= controlContrast } ?: Color.Black
  val offTrack = colors.fill.compositeOver(colors.surface)
  val offThumb = listOf(colors.textSubtle, colors.textMuted).firstOrNull { contrastRatio(it, offTrack) >= controlContrast } ?: colors.text
  return SwitchDefaults.colors(
    checkedThumbColor = onThumb,
    checkedTrackColor = onTrack,
    checkedBorderColor = onTrack,
    uncheckedThumbColor = offThumb,
    uncheckedTrackColor = offTrack,
    uncheckedBorderColor = colors.textMuted,
    disabledCheckedThumbColor = onThumb,
    disabledCheckedTrackColor = onTrack.copy(alpha = ClawDisabledAlpha),
    disabledCheckedBorderColor = Color.Transparent,
    disabledUncheckedThumbColor = offThumb.copy(alpha = ClawDisabledAlpha),
    disabledUncheckedTrackColor = offTrack,
    disabledUncheckedBorderColor = colors.textMuted.copy(alpha = ClawDisabledAlpha),
  )
}

@Composable
internal fun ClawGroupedSwitchRow(
  title: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  icon: ImageVector? = null,
  enabled: Boolean = true,
  singleLine: Boolean = false,
  leading: (@Composable () -> Unit)? = null,
) {
  val haptics = rememberClawHaptics()
  GroupedRowFrame(
    title = title,
    subtitle = subtitle,
    titleMaxLines = if (singleLine) 1 else Int.MAX_VALUE,
    subtitleMaxLines = if (singleLine) 1 else Int.MAX_VALUE,
    icon = icon,
    leading = leading,
    enabled = enabled,
    interaction =
      Modifier.toggleable(
        value = checked,
        enabled = enabled,
        role = Role.Switch,
        onValueChange = {
          haptics.select()
          onCheckedChange(it)
        },
      ),
    modifier = modifier,
  ) {
    Switch(checked = checked, onCheckedChange = null, colors = clawSwitchColors())
  }
}

@Composable
private fun GroupedRowFrame(
  title: String,
  subtitle: String?,
  titleMaxLines: Int = Int.MAX_VALUE,
  subtitleMaxLines: Int = Int.MAX_VALUE,
  subtitleColor: Color = ClawTheme.colors.captionColor,
  icon: ImageVector?,
  leading: (@Composable () -> Unit)? = null,
  enabled: Boolean,
  interaction: Modifier,
  modifier: Modifier,
  trailing: @Composable () -> Unit,
) {
  val colors = ClawTheme.colors
  val gutter = ClawTheme.spacing.sm
  val iconSize = ClawTheme.spacing.iconV3
  val leadingSize = if (leading != null) ClawTheme.spacing.iconSlot else iconSize
  val textStart = if (icon == null && leading == null) gutter else gutter + leadingSize + gutter
  val line = colors.hairline
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .drawBehind {
          val inset = textStart.toPx()
          val left = if (layoutDirection == LayoutDirection.Ltr) inset else 0f
          drawRect(line, Offset(left, 0f), Size(size.width - inset, groupedRowDivider.toPx()))
        }.padding(top = groupedRowDivider)
        .then(interaction)
        .heightIn(min = ClawTheme.spacing.row)
        .alpha(if (enabled) 1f else ClawDisabledAlpha)
        .padding(horizontal = gutter, vertical = ClawTheme.spacing.xxs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(gutter),
  ) {
    if (leading != null) {
      Box(Modifier.size(leadingSize), contentAlignment = Alignment.Center) { leading() }
    } else if (icon != null) {
      ClawIcon(icon = icon, contentDescription = null, size = iconSize, tint = colors.textMuted)
    }
    FlowRow(
      modifier = Modifier.weight(1f),
      horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs, Alignment.End),
      verticalArrangement = Arrangement.spacedBy(4.dp),
      itemVerticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = ClawTheme.type.row,
          color = colors.text,
          maxLines = titleMaxLines,
          overflow = if (titleMaxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip,
        )
        if (subtitle != null) {
          Text(
            text = subtitle,
            style = ClawTheme.type.rowCaption,
            color = subtitleColor,
            maxLines = subtitleMaxLines,
            overflow = if (subtitleMaxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip,
          )
        }
      }
      CompositionLocalProvider(LocalContentColor provides colors.text, content = trailing)
    }
  }
}
