package ai.openclaw.app.ui.chat

import ai.openclaw.app.AppearanceThemeFamily
import ai.openclaw.app.appearanceAccentPalette
import ai.openclaw.app.chat.ChatThinkingLevelOption
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawMinimumTextContrast
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.search.searchFocusBorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEffortSheetTest {
  private val options = listOf("off", "low", "medium", "high", "xhigh").map { ChatThinkingLevelOption(it, it) }

  @Test
  fun fastModeControlRequiresSupportAndAnIdleConnectedChat() {
    fun control(
      capability: Boolean? = true,
      hasOverride: Boolean = false,
      writeAuthorized: Boolean = true,
      connected: Boolean = true,
      gatewayAvailable: Boolean = true,
      loading: Boolean = false,
      sending: Boolean = false,
      activeRun: Boolean = false,
      streaming: Boolean = false,
      settingsMutationPending: Boolean = false,
    ) = chatFastModeControl(capability, hasOverride, writeAuthorized, connected, gatewayAvailable, loading, sending, activeRun, streaming, settingsMutationPending)

    assertEquals(ChatFastModeControl.Toggle, control())
    assertEquals(ChatFastModeControl.Unsupported, control(capability = false))
    assertEquals(ChatFastModeControl.Unknown, control(capability = null))
    val unsupported = control(capability = false, hasOverride = true)
    val unknown = control(capability = null, hasOverride = true)
    assertEquals("Fast mode is unavailable here. You can remove the saved setting.", unsupported.reason)
    assertEquals("The gateway hasn’t confirmed Fast mode support.", unknown.reason)
    assertEquals(ChatFastModeControl.ReadOnly, control(writeAuthorized = false))
    assertEquals(ChatFastModeControl.ReadOnly, control(capability = false, hasOverride = true, writeAuthorized = false))
    assertEquals(ChatFastModeControl.Disconnected, control(connected = false))
    assertEquals(ChatFastModeControl.GatewayUnavailable, control(gatewayAvailable = false))
    assertEquals(ChatFastModeControl.Loading, control(loading = true))
    assertEquals(ChatFastModeControl.Running, control(sending = true))
    assertEquals(ChatFastModeControl.Running, control(activeRun = true))
    assertEquals(ChatFastModeControl.Running, control(streaming = true))
    assertEquals(ChatFastModeControl.Updating, control(settingsMutationPending = true))
    assertTrue(unsupported.clearsOverride)
    assertTrue(unknown.clearsOverride)
    assertEquals(setOf(ChatFastModeControl.Toggle, unsupported, unknown), ChatFastModeControl.entries.filter { it.enabled }.toSet())
  }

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
          assertEquals(label, on.fill, on.thumb)
          if (listOf(on.thumbRing, on.track).all { contrastRatio(theme.accent, it) >= 3f }) assertEquals("$label keeps an accent that shows", theme.accent, on.fill)
          assertNotEquals(label, on.fill, off.fill)
          assertNotEquals(label, on.thumb, off.thumb)
          assertTrue("$label active label", contrastRatio(on.label, on.thumbRing) >= ClawMinimumTextContrast)
          assertControlsShow(label, theme)
        }
      }
    }
  }

  @Test
  fun accentsThatVanishOnLightPaperShiftUntilTheyShow() {
    val gold = clawColorsForTheme(dark = false, family = AppearanceThemeFamily.Manuscript, accentArgb = 0xFFFFC233)
    val goldSlider = chatEffortSliderColors(gold, enabled = true)
    assertTrue("Gold alone does not show on Manuscript paper", contrastRatio(gold.accent, goldSlider.thumbRing) < 3f)
    assertNotEquals(gold.accent, goldSlider.fill)
    assertControlsShow("Manuscript light with gold", gold)
    assertControlsShow("Dash light", clawColorsForTheme(dark = false, family = AppearanceThemeFamily.Dash, accentArgb = null))
  }

  private fun assertControlsShow(
    label: String,
    theme: ClawColors,
  ) {
    val slider = chatEffortSliderColors(theme, enabled = true)
    val focus = theme.searchFocusBorder
    val pairs =
      listOf(
        Triple("fill on track", slider.fill, slider.track),
        Triple("fill on sheet", slider.fill, slider.thumbRing),
        Triple("thumb on its ring", slider.thumb, slider.thumbRing),
        Triple("thumb on track", slider.thumb, slider.track),
        Triple("ring on fill", slider.thumbRing, slider.fill),
        Triple("unreached tick on track", slider.stop, slider.track),
        Triple("reached tick on fill", slider.reachedStop, slider.fill),
        Triple("focused Search border on field", focus, theme.canvas),
        Triple("focused Search border on dock", focus, theme.surfaceRaised),
      )
    for ((name, ink, paper) in pairs) {
      val ratio = contrastRatio(ink, paper)
      assertTrue("$label $name is $ratio:1", ratio >= 3f)
    }
  }
}
