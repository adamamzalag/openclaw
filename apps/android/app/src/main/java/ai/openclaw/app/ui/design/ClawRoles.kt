package ai.openclaw.app.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val ClawMinimumTextContrast = 4.5f

internal val ClawColors.isDark: Boolean
  get() = canvas.luminance() < 0.5f

internal val ClawColors.fill: Color
  get() = text.copy(alpha = if (isDark) 0.07f else 0.06f)

internal val ClawColors.selection: Color
  get() = accent.copy(alpha = if (isDark) 0.14f else 0.10f)

internal val ClawColors.selectionRaised: Color
  get() = accent.copy(alpha = if (isDark) 0.12f else 0.10f)

internal val ClawColors.selectionMarker: Color
  get() = accent

internal val ClawColors.selectionBorder: Color
  get() = accent.copy(alpha = 0.70f)

internal val ClawColors.userBubble: Color
  get() = accent.copy(alpha = if (isDark) 0.16f else 0.14f).compositeOver(if (isDark) canvas else surfaceRaised)

internal val ClawColors.accentInk: Color
  get() = accentInkOn(selection.compositeOver(canvas))

internal val ClawColors.hairline: Color
  get() = hairlineOn(surface)

internal val ClawColors.hairlineStrong: Color
  get() = hairlineStrongOn(surface)

/** Lift of cards and floating controls. Dark separates layers by tone and hairline alone, where a shadow only muddies. */
internal val ClawColors.surfaceElevation: Dp
  get() = if (isDark) 0.dp else 1.5.dp

internal val ClawColors.captionColor: Color
  get() = if (contrastRatio(textSubtle, surfaceRaised) >= ClawMinimumTextContrast) textSubtle else textMuted

internal val ClawColors.drawerScrim: Color
  get() = scrimInk.copy(alpha = if (isDark) 0.50f else 0.32f)

internal val ClawColors.sheetScrim: Color
  get() = scrimInk.copy(alpha = if (isDark) 0.62f else 0.42f)

internal fun ClawColors.hairlineOn(background: Color): Color = strongerOn(background, text.copy(alpha = 0.09f), border)

internal fun ClawColors.hairlineStrongOn(background: Color): Color = strongerOn(background, text.copy(alpha = 0.15f), borderStrong)

internal fun ClawColors.rowBackground(
  surface: Color,
  selected: Boolean,
): Color = if (selected) selection.compositeOver(surface) else surface

internal fun ClawColors.accentInkOn(background: Color): Color =
  firstReadableOn(
    background,
    if (isDark) {
      listOf(accent, lerp(accent, Color.White, 0.22f))
    } else {
      listOf(accentBorder, lerp(accent, Color.Black, 0.22f), accent)
    },
  )

internal fun ClawColors.captionColorOn(background: Color): Color = firstReadableOn(background, listOf(captionColor, textMuted))

internal fun ClawColors.statusColorOn(
  tone: Color,
  background: Color,
): Color = firstReadableOn(background, listOf(tone))

internal fun contrastRatio(
  foreground: Color,
  background: Color,
): Float {
  val ink = foreground.compositeOver(background).luminance()
  val paper = background.luminance()
  return (maxOf(ink, paper) + 0.05f) / (minOf(ink, paper) + 0.05f)
}

private val ClawColors.scrimInk: Color
  get() = if (isDark) Color(0xFF05070B) else Color(0xFF101014)

private fun ClawColors.firstReadableOn(
  background: Color,
  candidates: List<Color>,
): Color = candidates.firstOrNull { contrastRatio(it, background) >= ClawMinimumTextContrast } ?: text

private fun strongerOn(
  background: Color,
  derived: Color,
  familyLine: Color,
): Color = if (contrastRatio(familyLine, background) > contrastRatio(derived, background)) familyLine else derived
