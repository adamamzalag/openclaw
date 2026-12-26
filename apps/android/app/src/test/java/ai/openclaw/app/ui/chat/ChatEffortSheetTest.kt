package ai.openclaw.app.ui.chat

import ai.openclaw.app.AppearanceThemeFamily
import ai.openclaw.app.appearanceAccentPalette
import ai.openclaw.app.chat.ChatThinkingLevelOption
import ai.openclaw.app.ui.design.ClawMinimumTextContrast
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEffortSheetTest {
  private val options = listOf("off", "low", "medium", "high", "xhigh").map { ChatThinkingLevelOption(it, it) }

  @Test
  fun everyStopUpToTheSelectedLevelIsReached() {
    for ((index, option) in options.withIndex()) {
      val position = resolveChatEffortPosition(option.id.uppercase(), options)
      assertEquals(index, position.optionIndex)
      val stops = chatEffortStops(options.size, checkNotNull(position.fraction))
      assertEquals(option.id, List(options.size) { it <= index }, stops.map { it.reached })
      assertEquals(0f to 1f, stops.first().fraction to stops.last().fraction)
    }
  }

  @Test
  fun anUnknownLevelHasNoPlaceOnTheTrack() {
    val position = resolveChatEffortPosition("future", options)
    assertEquals(-1, position.optionIndex)
    assertEquals(false, position.anchored)
    assertTrue(chatEffortStops(0, 0f).isEmpty())
  }

  @Test
  fun theSelectedLevelUsesTheThemeAccentAndADisabledSliderDoesNot() {
    for (family in AppearanceThemeFamily.entries) {
      for (dark in listOf(false, true)) {
        for (accent in listOf(null) + appearanceAccentPalette) {
          val theme = clawColorsForTheme(dark = dark, family = family, accentArgb = accent)
          val label = "$family dark=$dark accent=${accent?.toString(16)}"
          val on = chatEffortSliderColors(theme, enabled = true)
          val off = chatEffortSliderColors(theme, enabled = false)
          assertEquals(label, theme.accent to theme.accent, on.fill to on.thumb)
          assertNotEquals(label, on.fill, off.fill)
          assertNotEquals(label, on.thumb, off.thumb)
          assertTrue("$label active label", contrastRatio(on.label, on.thumbRing) >= ClawMinimumTextContrast)
          assertTrue("$label reached tick", contrastRatio(on.reachedStop, on.fill) >= 3f)
          assertTrue("$label open tick", contrastRatio(on.stop, on.track) >= 2f)
        }
      }
    }
  }
}
