package ai.openclaw.app.ui.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

internal enum class ClawTopBarTitleAlignment {
  Start,
  Center,
}

@Composable
internal fun ClawTopBar(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  titleStyle: TextStyle = ClawTheme.type.title,
  wrapTitle: Boolean = false,
  titleAlignment: ClawTopBarTitleAlignment = ClawTopBarTitleAlignment.Start,
  onTitleClick: (() -> Unit)? = null,
  titleClickLabel: String? = null,
  showHairline: Boolean = false,
  navigation: @Composable () -> Unit = {},
  actions: @Composable RowScope.() -> Unit = {},
) {
  val line = ClawTheme.colors.hairlineOn(ClawTheme.colors.canvas)
  Layout(
    contents =
      listOf(
        {
          Box {
            CompositionLocalProvider(LocalContentColor provides ClawTheme.colors.text, content = navigation)
          }
        },
        {
          TopBarTitle(
            title = title,
            subtitle = subtitle,
            style = titleStyle,
            wrapTitle = wrapTitle,
            alignment = titleAlignment,
            onClick = onTitleClick,
            clickLabel = titleClickLabel,
          )
        },
        {
          Row(verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides ClawTheme.colors.text) { actions() }
          }
        },
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .drawBehind {
          if (showHairline) {
            val stroke = 1.dp.toPx()
            drawRect(line, Offset(0f, size.height - stroke), Size(size.width, stroke))
          }
        }.padding(horizontal = 4.dp),
  ) { (navigationSlot, titleSlot, actionSlot), constraints ->
    val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
    val navigationItem = navigationSlot.single().measure(loose)
    val actionItem = actionSlot.single().measure(loose)
    val symmetricReserved = 2 * maxOf(navigationItem.width, actionItem.width)
    val centered =
      titleAlignment == ClawTopBarTitleAlignment.Center &&
        constraints.maxWidth - symmetricReserved >= ClawTheme.spacing.touchTarget.roundToPx()
    val reserved =
      if (centered) {
        symmetricReserved
      } else {
        navigationItem.width + actionItem.width
      }
    val titleItem = titleSlot.single().measure(loose.copy(maxWidth = (constraints.maxWidth - reserved).coerceAtLeast(0)))
    val height = maxOf(constraints.minHeight, navigationItem.height, titleItem.height, actionItem.height)
    layout(constraints.maxWidth, height) {
      navigationItem.placeRelative(0, (height - navigationItem.height) / 2)
      titleItem.placeRelative(
        if (centered) (constraints.maxWidth - titleItem.width) / 2 else navigationItem.width,
        (height - titleItem.height) / 2,
      )
      actionItem.placeRelative(constraints.maxWidth - actionItem.width, (height - actionItem.height) / 2)
    }
  }
}

@Composable
private fun TopBarTitle(
  title: String,
  subtitle: String?,
  style: TextStyle,
  wrapTitle: Boolean,
  alignment: ClawTopBarTitleAlignment,
  onClick: (() -> Unit)?,
  clickLabel: String?,
) {
  val colors = ClawTheme.colors
  val interaction =
    if (onClick == null) {
      Modifier.semantics(mergeDescendants = true) { heading() }
    } else {
      Modifier
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
        .semantics { heading() }
        .sizeIn(minWidth = ClawTheme.spacing.touchTarget, minHeight = ClawTheme.spacing.touchTarget)
    }
  val centered = alignment == ClawTopBarTitleAlignment.Center
  Box(
    modifier = interaction.padding(horizontal = 8.dp),
    contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
  ) {
    Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = title,
          modifier = Modifier.weight(1f, fill = false),
          style = style,
          color = colors.text,
          maxLines = if (wrapTitle) Int.MAX_VALUE else 1,
          overflow = if (wrapTitle) TextOverflow.Clip else TextOverflow.Ellipsis,
        )
        if (onClick != null) {
          ClawIcon(
            icon = ClawIcons.ChevronDown,
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp),
            size = ClawTheme.spacing.iconChevron,
            tint = colors.captionColor,
          )
        }
      }
      if (subtitle != null) {
        Text(
          text = subtitle,
          style = ClawTheme.type.caption,
          color = colors.captionColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
