package ai.openclaw.app.ui.design

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val ClawDisabledAlpha = 0.45f

internal enum class ClawDot {
  Attention,
  Online,
  Applied,
}

@Composable
internal fun ClawCircleIconButton(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  filled: Boolean = false,
  dot: ClawDot? = null,
  dotDescription: String? = null,
  dotRing: Color = ClawTheme.colors.canvas,
) {
  val colors = ClawTheme.colors
  val interactionSource = remember { MutableInteractionSource() }
  Box(
    modifier =
      modifier
        .size(ClawTheme.spacing.touchTarget)
        .clickable(
          interactionSource = interactionSource,
          indication = null,
          enabled = enabled,
          role = Role.Button,
          onClick = onClick,
        ).semantics { if (dot != null && dotDescription != null) stateDescription = dotDescription },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier
          .size(ClawTheme.spacing.control)
          .clip(CircleShape)
          .background(if (filled) colors.fill else Color.Transparent)
          .indication(interactionSource, LocalIndication.current)
          .alpha(if (enabled) 1f else ClawDisabledAlpha),
      contentAlignment = Alignment.Center,
    ) {
      ClawIcon(icon = icon, contentDescription = contentDescription, tint = colors.text)
      if (dot != null) {
        ClawStatusDot(
          color =
            when (dot) {
              ClawDot.Attention -> colors.accent
              ClawDot.Online -> colors.success
              ClawDot.Applied -> colors.appliedDotColorOn(dotRing)
            },
          modifier =
            Modifier
              .align(Alignment.TopEnd)
              .padding(top = 4.dp, end = 3.dp)
              .background(dotRing, CircleShape)
              .padding(2.dp),
          size = 7.dp,
        )
      }
    }
  }
}

@Composable
internal fun ClawStatusDot(
  color: Color,
  modifier: Modifier = Modifier,
  size: Dp = 8.dp,
) {
  Box(modifier.size(size).background(color, CircleShape))
}

/** Keeps the applied-filter marker in the accent whenever it meets 3:1 against its ring, shifting toward text otherwise. */
internal fun ClawColors.appliedDotColorOn(background: Color): Color {
  val tones = sequenceOf(selectionMarker, accentBorder) + (1..9).asSequence().map { step -> lerp(selectionMarker, text, step / 10f) }
  return tones.firstOrNull { contrastRatio(it, background) >= 3f } ?: text
}

@Composable
internal fun ClawPillFrame(
  interactionSource: MutableInteractionSource,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  color: Color = Color.Transparent,
  contentColor: Color = ClawTheme.colors.text,
  borderColor: Color = Color.Transparent,
  content: @Composable RowScope.() -> Unit,
) {
  val shape = RoundedCornerShape(ClawTheme.radii.pill)
  Box(
    modifier = modifier.sizeIn(minWidth = ClawTheme.spacing.touchTarget, minHeight = ClawTheme.spacing.touchTarget),
    contentAlignment = Alignment.Center,
  ) {
    CompositionLocalProvider(LocalContentColor provides contentColor) {
      Row(
        modifier =
          Modifier
            .alpha(if (enabled) 1f else ClawDisabledAlpha)
            .heightIn(min = ClawTheme.spacing.control)
            .clip(shape)
            .background(color)
            .border(1.dp, borderColor, shape)
            .indication(interactionSource, LocalIndication.current)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
      )
    }
  }
}
