package ai.openclaw.app.ui.talk

import ai.openclaw.app.ui.design.ClawDesignTheme
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class TalkFullScreenTest {
  @get:Rule val ui = createComposeRule()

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
          TalkFullScreen("Call", SystemClock.elapsedRealtime(), TalkState.Muted, text, true, {}, {}, {}, {}, {})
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
