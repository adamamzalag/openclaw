package ai.openclaw.app.ui

import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictiveBackTest {
  @get:Rule val composeRule = createComposeRule()

  private val resolver = RuntimeEnvironment.getApplication().contentResolver
  private val previousScale = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)
  private val enabled = mutableStateOf(true)
  private var backs = 0
  private lateinit var dispatcher: OnBackPressedDispatcher
  private lateinit var preview: PredictiveBackPreview

  @After
  fun restoreScale() {
    Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
  }

  @Test
  fun gestureFollowsTheFingerAndCommitsOnce() {
    show(scale = 1f)
    drag(0.5f)
    composeRule.runOnIdle {
      assertEquals(0.5f, preview.progress, 0.001f)
      assertEquals(0.96f, preview.scale, 0.001f)
      assertFalse(preview.fromLeftEdge)
      assertEquals(0, backs)
      dispatcher.onBackPressed()
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle {
      assertEquals(1, backs)
      assertEquals(0f, preview.progress, 0f)
    }
  }

  @Test
  fun cancelledGestureReturnsToRestWithoutNavigating() {
    show(scale = 1f)
    drag(0.7f)
    composeRule.runOnIdle { dispatcher.dispatchOnBackCancelled() }
    composeRule.waitForIdle()
    composeRule.runOnIdle {
      assertEquals(0, backs)
      assertEquals(0f, preview.progress, 0f)
    }
  }

  @Test
  fun reducedMotionNavigatesWithoutAPreview() {
    show(scale = 0f)
    drag(0.7f)
    composeRule.runOnIdle {
      assertEquals(0f, preview.progress, 0f)
      dispatcher.onBackPressed()
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertEquals(1, backs) }
  }

  @Test
  fun disabledHandlerLeavesBackToTheSystem() {
    show(scale = 1f)
    composeRule.runOnIdle { assertTrue(dispatcher.hasEnabledCallbacks()) }
    enabled.value = false
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertFalse(dispatcher.hasEnabledCallbacks()) }
  }

  private fun drag(progress: Float) {
    composeRule.runOnIdle {
      dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT))
      dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_RIGHT))
    }
    composeRule.waitForIdle()
  }

  private fun show(scale: Float) {
    Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    composeRule.setContent {
      dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      preview = rememberPredictiveBackPreview(enabled.value) { backs++ }
    }
    composeRule.waitForIdle()
  }
}
