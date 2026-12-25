package ai.openclaw.app.ui.design

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal class RecordingHaptics : HapticFeedback {
  val performed = mutableListOf<HapticFeedbackType>()

  override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
    performed += hapticFeedbackType
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class ClawHapticsTest {
  @get:Rule val composeRule = createComposeRule()

  @Test
  fun committedActionsAndChoicesUseDistinctFeedback() {
    val recorder = RecordingHaptics()
    val haptics = ClawHaptics(recorder)
    haptics.commit()
    haptics.select()
    assertEquals(listOf(HapticFeedbackType.Confirm, HapticFeedbackType.ContextClick), recorder.performed)
  }

  @Test
  fun sharedRowBuzzesOnceForLongPressAndNeverForTap() {
    val recorder = RecordingHaptics()
    var menus = 0
    composeRule.setContent {
      CompositionLocalProvider(LocalHapticFeedback provides recorder) {
        ClawDesignTheme {
          ClawSessionRow(ClawSessionRowState(title = "Thread"), ClawTheme.colors.canvas, onClick = {}, onLongClick = { menus++ })
        }
      }
    }
    composeRule.onNodeWithText("Thread").performClick()
    composeRule.runOnIdle { assertEquals(emptyList<HapticFeedbackType>(), recorder.performed) }
    composeRule.onNodeWithText("Thread").performTouchInput { longClick() }
    composeRule.runOnIdle {
      assertEquals(1, menus)
      assertEquals(listOf(HapticFeedbackType.LongPress), recorder.performed)
    }
  }
}
