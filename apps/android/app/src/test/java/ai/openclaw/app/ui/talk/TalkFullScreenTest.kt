package ai.openclaw.app.ui.talk

import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.fill
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class TalkFullScreenTest {
  @get:Rule val ui = createComposeRule()

  @Test
  fun returnPillTimerIsReadableInDarkAndLight() {
    val dark = mutableStateOf(true)
    val started = SystemClock.elapsedRealtime()
    ui.setContent {
      ClawDesignTheme(dark = dark.value) {
        TalkReturnPill(TalkState.Listening, started, {}, {})
      }
    }
    for (mode in listOf(true, false)) {
      ui.runOnIdle { dark.value = mode }
      val layouts = mutableListOf<TextLayoutResult>()
      ui
        .onNodeWithTag("talk-time", useUnmergedTree = true)
        .assertIsDisplayed()
        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      val color =
        layouts
          .single()
          .layoutInput.style.color
      val colors = clawColorsForTheme(dark = mode, accentArgb = null)
      assertEquals(colors.captionColorOn(colors.fill), color)
      assertTrue(contrastRatio(color, colors.fill.compositeOver(colors.canvas)) >= 4.5f)
    }
  }

  @Test
  fun statePriorityAndTimer() {
    assertEquals(TalkState.Muted, talkState(true, true, true, true))
    assertEquals(TalkState.Speaking, talkState(false, true, true, true))
    assertEquals(TalkState.Thinking, talkState(false, false, true, true))
    assertEquals(TalkState.Listening, talkState(false, false, false, true))
    assertEquals(TalkState.Connecting, talkState(false, false, false, false))
    assertEquals("2:14", talkTime(134_100))
    assertEquals("0:00", talkTime(-3))
  }

  @Test
  @Config(qualifiers = "en-rUS-w640dp-h360dp-mdpi")
  fun doubleScaleLandscapeKeepsControlsOnOneLineAndLatestWordsVisible() {
    val text = "Older words ".repeat(60) + "latest words"
    ui.setContent {
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
        ClawDesignTheme {
          TalkFullScreen("Call", SystemClock.elapsedRealtime(), TalkState.Muted, text, true, {}, {}, {}, {}, {}, voice = TalkVoiceButton("Cedar", true) {})
        }
      }
    }
    for (label in listOf("Unmute", "Speaker", "Camera", "End", "latest words")) {
      val layouts = mutableListOf<TextLayoutResult>()
      ui.onNodeWithText(label, substring = label == "latest words", useUnmergedTree = true).assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      val layout = layouts.single()
      if (label == "latest words") {
        val visible = layout.layoutInput.text.text
        assertTrue(visible.endsWith(label))
        assertTrue(layout.lineCount <= 2)
        assertTrue(!layout.hasVisualOverflow)
      } else {
        assertEquals(1, layout.lineCount)
        assertTrue(label, !layout.isLineEllipsized(0))
      }
    }
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun everyControlRendersAtItsSizeWithoutOverlap() = verifyLayout()

  @Test
  @Config(qualifiers = "en-rUS-w412dp-h915dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun everyControlRendersAtItsSizeWithoutOverlapOnALargePhone() = verifyLayout()

  private fun verifyLayout() {
    val dark = mutableStateOf(true)
    val words = "The drawer and Threads changes are in. Next I will check search on the phone."
    ui.setContent {
      ClawDesignTheme(dark = dark.value) {
        TalkFullScreen("Android v3 Visual Redesign", SystemClock.elapsedRealtime() - 134_000, TalkState.Speaking, words, true, {}, {}, {}, {}, {}, voice = TalkVoiceButton("Cedar", true) {})
      }
    }
    for (mode in listOf(true, false)) {
      ui.runOnIdle { dark.value = mode }
      val screen = ui.onNodeWithTag("talk-full-screen").fetchSemanticsNode().boundsInRoot
      val parts =
        mapOf(
          "title" to ui.onNodeWithText("Android v3 Visual Redesign"),
          "time" to ui.onNodeWithTag("talk-time"),
          "Show chat" to ui.onNodeWithText("Show chat").assertHasClickAction(),
          "voice" to ui.onNodeWithTag("talk-voice-pill").assertHasClickAction(),
          "waveform" to ui.onNode(hasTestTag("talk-wave") or hasTestTag("talk-wave-static")),
          "state" to ui.onNodeWithText("Speaking"),
          "last words" to ui.onNodeWithText(words),
          "Mute" to ui.onNodeWithText("Mute").assertHasClickAction(),
          "Speaker" to ui.onNodeWithText("Speaker").assertHasClickAction().assertIsOn(),
          "Camera" to ui.onNodeWithText("Camera").assertHasClickAction(),
          "End" to ui.onNodeWithContentDescription("End Talk").assertHasClickAction(),
        ).mapValues { (name, node) ->
          val bounds = node.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
          assertEquals("$name must stay on screen", bounds, screen.intersect(bounds))
          bounds
        }
      val entries = parts.entries.toList()
      entries.forEachIndexed { index, (name, bounds) ->
        for ((other, otherBounds) in entries.drop(index + 1)) assertFalse("$name overlaps $other", bounds.overlaps(otherBounds))
      }
      val circles = ui.onAllNodesWithTag("talk-control-circle", useUnmergedTree = true).fetchSemanticsNodes()
      assertEquals(List(3) { 60 to 60 }, circles.map { it.size.width to it.size.height })
      assertEquals("The circles share one line", 1, circles.map { it.boundsInRoot.top }.distinct().size)
      val end = parts.getValue("End")
      assertEquals(60f, end.height, 0.01f)
      assertTrue("End is a wide pill: $end", end.width >= 84f)
      assertTrue("Show chat keeps a full target", parts.getValue("Show chat").height >= 48f)
      assertTrue("Voice keeps a full target", parts.getValue("voice").height >= 48f)
      val pill = ui.onNodeWithContentDescription("End Talk").captureToImage().toPixelMap()
      assertEquals(clawColorsForTheme(dark = mode, accentArgb = null).primary, pill[pill.width / 2, 4])
    }
  }

  @Test
  fun voicePillOpensThePickerOnlyWhenItCan() {
    var opened = 0
    val voice = mutableStateOf<TalkVoiceButton?>(TalkVoiceButton("Cedar", true) { opened++ })
    ui.setContent {
      ClawDesignTheme {
        TalkFullScreen("Launch", SystemClock.elapsedRealtime(), TalkState.Listening, null, null, {}, {}, {}, {}, {}, voice = voice.value)
      }
    }
    ui
      .onNodeWithContentDescription("Talk voice")
      .assertIsDisplayed()
      .assert(hasStateDescription("Cedar"))
      .performClick()
    assertEquals(1, opened)
    ui.runOnIdle { voice.value = TalkVoiceButton("Cedar", false) { opened++ } }
    ui.onNodeWithTag("talk-voice-pill").assertIsNotEnabled().performClick()
    assertEquals(1, opened)
    ui.runOnIdle { voice.value = null }
    ui.onNodeWithTag("talk-voice-pill").assertDoesNotExist()
  }

  @Test
  fun problemsStayOnScreenWithAWayForward() {
    val dark = mutableStateOf(true)
    val calls = mutableListOf<String>()

    fun problem(
      ended: Boolean,
      canRetry: Boolean,
    ) = TalkProblem("Speak failed: Voice unavailable", ended, canRetry, { calls += "retry" }, { calls += "dismiss" })
    val problem = mutableStateOf(problem(ended = false, canRetry = true))
    ui.setContent {
      ClawDesignTheme(dark = dark.value) {
        TalkFullScreen("Launch", SystemClock.elapsedRealtime(), TalkState.Listening, "All clear", true, { calls += "chat" }, {}, {}, {}, {}, problem = problem.value)
      }
    }
    for (mode in listOf(true, false)) {
      ui.runOnIdle {
        dark.value = mode
        problem.value = problem(ended = false, canRetry = true)
      }
      ui.onNodeWithText("Speak failed: Voice unavailable").assertIsDisplayed()
      ui.onNodeWithText("Listening").assertIsDisplayed()
      ui.onNodeWithText("Mute").assertIsDisplayed()
      ui.onNodeWithContentDescription("Dismiss").performClick()

      ui.runOnIdle { problem.value = problem(ended = true, canRetry = false) }
      ui.onNodeWithText("Talk stopped").assertIsDisplayed()
      val layouts = mutableListOf<TextLayoutResult>()
      ui
        .onNodeWithText("Speak failed: Voice unavailable")
        .assertIsDisplayed()
        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      val colors = clawColorsForTheme(dark = mode, accentArgb = null)
      assertTrue(
        contrastRatio(
          layouts
            .single()
            .layoutInput.style.color,
          colors.canvas,
        ) >= 4.5f,
      )
      for (gone in listOf("Listening", "Mute", "Camera", "End")) ui.onNodeWithText(gone).assertDoesNotExist()
      ui.onNodeWithText("Reconnect to the Gateway to continue.").assertIsDisplayed()
      ui.onNodeWithText("Try again").assertIsNotEnabled().performClick()

      ui.runOnIdle { problem.value = problem(ended = true, canRetry = true) }
      ui.onNodeWithText("Reconnect to the Gateway to continue.").assertDoesNotExist()
      ui.onNodeWithText("Try again").performClick()
      ui.onNodeWithText("Close").performClick()
      ui.onNodeWithText("Show chat").performClick()
    }
    assertEquals(List(2) { listOf("dismiss", "retry", "dismiss", "chat") }.flatten(), calls)
  }

  @Test
  fun reducedMotionCallControlsAndTranscriptReturn() {
    val resolver = RuntimeEnvironment.getApplication().contentResolver
    val original = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    try {
      val state = mutableStateOf(TalkState.Listening)
      val speaker = mutableStateOf<Boolean?>(null)
      val expanded = mutableStateOf(true)
      val started = SystemClock.elapsedRealtime()
      var camera = 0
      var ended = 0
      ui.setContent {
        ClawDesignTheme {
          if (expanded.value) {
            TalkFullScreen(
              "Launch",
              started,
              state.value,
              "All clear",
              speaker.value,
              { expanded.value = false },
              { state.value = TalkState.Muted },
              { speaker.value = !checkNotNull(speaker.value) },
              { camera++ },
              { ended++ },
            )
          } else {
            TalkReturnPill(state.value, started, { expanded.value = true }, { ended++ })
          }
        }
      }
      ui.onNodeWithText("Launch").assertIsDisplayed()
      ui.onNodeWithText("All clear").assertIsDisplayed()
      val layouts = mutableListOf<TextLayoutResult>()
      ui.onNodeWithTag("talk-time").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      assertEquals(
        "tnum",
        layouts
          .single()
          .layoutInput.style.fontFeatureSettings,
      )
      for (phase in TalkState.entries) {
        ui.runOnIdle { state.value = phase }
        ui.onNodeWithText(phase.label()).assertIsDisplayed()
        ui.onNodeWithTag("talk-wave-static").assertIsDisplayed()
        ui.onNodeWithTag("talk-wave").assertDoesNotExist()
      }
      ui.runOnIdle { state.value = TalkState.Listening }
      ui.onNodeWithText("Mute").performClick()
      ui.onNodeWithText("Unmute").assertIsOn()
      ui.onNodeWithText("Speaker").assertDoesNotExist()
      ui.runOnIdle { speaker.value = false }
      ui.onNodeWithText("Speaker").performClick().assertIsOn()
      ui.onNodeWithText("Camera").performClick()
      assertEquals(1, camera)
      ui.onNodeWithText("Show chat").performClick()
      ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
      ui.onNodeWithText("Muted").assertIsDisplayed()
      assertEquals(0, ended)
      ui.onNodeWithTag("return-to-talk").performClick()
      ui.onNodeWithContentDescription("End Talk").performClick()
      assertEquals(1, ended)
      ui.onNodeWithText("Show chat").performClick()
      ui.onNodeWithTag("talk-pill-end").performClick()
      assertEquals(2, ended)
    } finally {
      Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, original)
    }
  }
}
