package ai.openclaw.app.ui.design

import ai.openclaw.app.AppearanceThemeFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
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
    assertEquals(7.05f, contrastRatio(palette(AppearanceThemeFamily.Claw, dark = false).colors.captionColor, Color(0xFFF6F4F3)), 0.02f)
  }

  @Test
  fun rowTextStaysReadableAtRestAndSelectedOnEverySurfaceOfEveryFamily() {
    assertEquals(22, palettes.size)
    for (palette in palettes) {
      val colors = palette.colors
      for ((name, surface) in palette.surfaces) {
        for ((state, background) in mapOf("resting" to surface, "selected" to colors.rowBackground(surface, selected = true))) {
          val label = "$palette $state on $name"
          assertReadable("$label title", colors.text, background)
          assertReadable("$label caption", colors.captionColorOn(background), background)
          assertReadable("$label accentInk", colors.accentInkOn(background), background)
          assertReadable("$label warning", colors.statusColorOn(colors.warning, background), background)
          assertReadable("$label danger", colors.statusColorOn(colors.danger, background), background)
        }
      }
    }
    for (dark in listOf(true, false)) {
      val claw = palette(AppearanceThemeFamily.Claw, dark).colors
      for (surface in listOf(claw.canvas, claw.surface, claw.surfaceRaised)) {
        for (tone in listOf(claw.warning, claw.danger, claw.success)) {
          assertEquals("Legible tones keep their status color", tone, claw.statusColorOn(tone, surface))
        }
      }
    }
  }

  @Test
  fun clawLayersSeparateAndOnlyLightCardsCastAShadow() {
    val light = palette(AppearanceThemeFamily.Claw, dark = false).colors
    assertEquals(Color(0xFFF6F4F3), light.canvas)
    assertEquals(Color.White, light.surface)
    assertEquals(Color.White, light.surfaceRaised)
    val dark = palette(AppearanceThemeFamily.Claw, dark = true).colors
    val layers = listOf(dark.canvas, dark.surface, dark.surfaceRaised, dark.surfacePressed).map { it.luminance() }
    assertEquals("Each dark layer is lighter than the one beneath it", layers.sorted().distinct(), layers)
    for (palette in palettes) assertEquals("$palette", if (palette.dark) 0.dp else 1.5.dp, palette.colors.surfaceElevation)
  }

  @Test
  fun accentSelectionAndUserBubbleRolesStayReadableAcrossFamiliesAndCustomAccents() {
    for (palette in palettes) {
      val colors = palette.colors
      assertReadable("$palette text on userBubble", colors.text, colors.userBubble)
      assertReadable("$palette accentInk on selected canvas", colors.accentInk, colors.selection.compositeOver(colors.canvas))
      assertReadable("$palette accentInkOn raised selection", colors.accentInkOn(colors.selectionRaised.compositeOver(colors.surface)), colors.selectionRaised.compositeOver(colors.surface))
    }
    for (dark in listOf(true, false)) {
      for (custom in listOf(0xFFE53935L, 0xFFFACC15L, 0xFF2563EBL)) {
        val colors = clawColorsForTheme(dark = dark, family = AppearanceThemeFamily.Claw, accentArgb = custom)
        assertReadable("custom $custom dark=$dark text on userBubble", colors.text, colors.userBubble)
        assertReadable("custom $custom dark=$dark accentInk", colors.accentInk, colors.selection.compositeOver(colors.canvas))
      }
    }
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
    assertEquals(1.18f, contrastRatio(claw.border, claw.surface), 0.01f)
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
