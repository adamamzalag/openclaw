package ai.openclaw.app.ui.design

import ai.openclaw.app.AppearanceThemeFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClawRolesTest {
  private data class Palette(
    val family: AppearanceThemeFamily,
    val dark: Boolean,
  ) {
    val colors = clawColorsForTheme(dark = dark, family = family, accentArgb = null)
    val surfaces = mapOf("canvas" to colors.canvas, "surface" to colors.surface, "raised" to colors.surfaceRaised)
    val drawer = if (dark) colors.surface else colors.canvas

    override fun toString() = "$family ${if (dark) "dark" else "light"}"
  }

  private val palettes = AppearanceThemeFamily.entries.flatMap { listOf(Palette(it, dark = true), Palette(it, dark = false)) }

  private fun palette(
    family: AppearanceThemeFamily,
    dark: Boolean,
  ) = palettes.single { it.family == family && it.dark == dark }

  @Test
  fun contrastRatioMatchesWcagReferenceValues() {
    assertEquals(21f, contrastRatio(Color.White, Color.Black), 0.01f)
    assertEquals(4.48f, contrastRatio(Color(0xFF777777), Color.White), 0.01f)
    assertEquals(1f, contrastRatio(Color.Transparent, Color.White), 0.001f)
  }

  @Test
  fun captionsStayReadableOnEverySurfaceOfEveryFamily() {
    assertEquals(22, palettes.size)
    for (palette in palettes) {
      for ((name, surface) in palette.surfaces) {
        assertReadable("$palette caption on $name", palette.colors.captionColor, surface)
      }
    }
    assertEquals(7.22f, contrastRatio(palette(AppearanceThemeFamily.Claw, dark = false).colors.captionColor, Color(0xFFF7F7F9)), 0.01f)
  }

  @Test
  fun selectedRowTextStaysReadableOverTheNeutralFill() {
    for (palette in palettes) {
      val colors = palette.colors
      for (base in listOf(colors.canvas, palette.drawer)) {
        val selected = colors.fill.compositeOver(base)
        assertReadable("$palette selected title", colors.text, selected)
        assertReadable("$palette selected caption", colors.textMuted, selected)
      }
    }
  }

  @Test
  fun statusWordsStayReadableAtRestAndWhenSelected() {
    for (palette in palettes) {
      val colors = palette.colors
      for (tone in listOf(colors.warning, colors.danger)) {
        for (base in listOf(colors.canvas, colors.surface)) {
          assertReadable("$palette status", colors.statusTextColor(tone), base)
          assertReadable("$palette selected status", colors.statusTextColor(tone, onFill = true), colors.fill.compositeOver(base))
        }
      }
    }
    val claw = palette(AppearanceThemeFamily.Claw, dark = true).colors
    assertEquals("Legible tones keep their status color", claw.warning, claw.statusTextColor(claw.warning))
  }

  @Test
  fun derivedLinesAreNeverWeakerThanTheFamilyBorder() {
    for (palette in palettes) {
      val colors = palette.colors
      for ((name, surface) in palette.surfaces) {
        assertTrue(
          "$palette hairline on $name",
          contrastRatio(colors.hairlineOn(surface), surface) >= contrastRatio(colors.border, surface),
        )
        assertTrue(
          "$palette strong hairline on $name",
          contrastRatio(colors.hairlineStrongOn(surface), surface) >= contrastRatio(colors.borderStrong, surface),
        )
      }
    }
  }

  @Test
  fun beaconKeepsItsHighContrastLinesWhileDarkClawDividersBecomeVisible() {
    for (dark in listOf(true, false)) {
      val beacon = palette(AppearanceThemeFamily.Beacon, dark).colors
      assertEquals(beacon.border, beacon.hairline)
      assertEquals(beacon.borderStrong, beacon.hairlineStrong)
    }
    val claw = palette(AppearanceThemeFamily.Claw, dark = true).colors
    assertEquals(1.08f, contrastRatio(claw.border, claw.surface), 0.01f)
    assertEquals(1.27f, contrastRatio(claw.hairline, claw.surface), 0.01f)
  }

  private fun assertReadable(
    label: String,
    foreground: Color,
    background: Color,
  ) {
    val ratio = contrastRatio(foreground, background)
    assertTrue("$label is $ratio:1", ratio >= 4.5f)
  }
}
