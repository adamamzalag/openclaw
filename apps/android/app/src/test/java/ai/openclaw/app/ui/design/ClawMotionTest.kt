package ai.openclaw.app.ui.design

import android.provider.Settings
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class ClawMotionTest {
  @get:Rule val composeRule = createComposeRule()

  private val resolver = RuntimeEnvironment.getApplication().contentResolver
  private val previousScale = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)

  @After
  fun restoreScale() {
    Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
  }

  @Test
  fun specsUseTheSharedCurveOnlyWhileAnimationsAreOn() {
    val expand = ClawMotion.spec<Float>(ClawMotion.ExpandDurationMs, animationsEnabled = true) as TweenSpec<Float>
    assertEquals(240, expand.durationMillis)
    assertEquals(ClawMotion.StandardEasing, expand.easing)
    assertEquals(320, (ClawMotion.spec<Float>(ClawMotion.DrawerDurationMs, true) as TweenSpec<Float>).durationMillis)
    assertTrue(ClawMotion.spec<Float>(ClawMotion.ExpandDurationMs, animationsEnabled = false) is SnapSpec<Float>)
    assertEquals(240, (ClawMotion.itemSpec<Float>(true) as TweenSpec<Float>).durationMillis)
    assertNull(ClawMotion.itemSpec<Float>(false))
  }

  @Test
  fun expandableGrowsThenShrinksOverTheExpandDuration() {
    val expanded = showExpandable(animationsEnabled = true)
    composeRule.runOnIdle { expanded.value = true }
    val opening = sampleFooter()
    assertTrue("Opening must grow smoothly, saw $opening", opening.count { it in 1f..99f } >= 5 && opening == opening.sorted())
    assertEquals("Opening saw $opening", 100f, opening.last(), 0.5f)

    composeRule.runOnIdle { expanded.value = false }
    val closing = sampleFooter()
    assertTrue("Closing must shrink smoothly, saw $closing", closing.count { it in 1f..99f } >= 5 && closing == closing.sortedDescending())
    assertEquals("Closing saw $closing", 0f, closing.last(), 0.5f)
    composeRule.onNodeWithTag("body").assertDoesNotExist()
  }

  @Test
  fun expandableSnapsWhenSystemAnimationsAreOff() {
    val expanded = showExpandable(animationsEnabled = false)
    composeRule.runOnIdle { expanded.value = true }
    repeat(2) {
      composeRule.mainClock.advanceTimeByFrame()
      assertTrue("No partial height is allowed, was ${footerTop()}", footerTop() == 0f || footerTop() == 100f)
    }
    assertEquals(100f, footerTop(), 0.5f)

    composeRule.runOnIdle { expanded.value = false }
    repeat(3) {
      composeRule.mainClock.advanceTimeByFrame()
      assertTrue("No partial height is allowed, was ${footerTop()}", footerTop() == 0f || footerTop() == 100f)
    }
    assertEquals(0f, footerTop(), 0.5f)
  }

  @Test
  fun transcriptRevealTakesItsFullHeightAtOnce() {
    val visible = mutableStateOf(false)
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClawDesignTheme {
        Column {
          ClawReveal(visible.value, animationsEnabled = true) { Box(Modifier.fillMaxWidth().height(100.dp).testTag("body")) }
          Box(Modifier.testTag("footer"))
        }
      }
    }
    composeRule.runOnIdle { visible.value = true }
    val opening = sampleFooter()
    assertTrue("The height must never animate, saw $opening", opening.all { it == 0f || it == 100f })
    assertTrue("The full height must arrive at once, saw $opening", opening.indexOf(100f) in 0..2)
    composeRule.runOnIdle { visible.value = false }
    val closing = sampleFooter()
    assertTrue("Closing must be instant, saw $closing", closing.all { it == 0f || it == 100f } && closing.indexOf(0f) in 0..2)
  }

  private fun sampleFooter(): List<Float> =
    List(24) {
      composeRule.mainClock.advanceTimeByFrame()
      footerTop()
    }

  private fun footerTop() =
    composeRule
      .onNodeWithTag("footer")
      .getUnclippedBoundsInRoot()
      .top.value

  private fun showExpandable(animationsEnabled: Boolean) =
    mutableStateOf(false).also { expanded ->
      composeRule.mainClock.autoAdvance = false
      composeRule.setContent {
        ClawDesignTheme {
          Column {
            ClawExpandable(expanded.value, animationsEnabled) { Box(Modifier.fillMaxWidth().height(100.dp).testTag("body")) }
            Box(Modifier.testTag("footer"))
          }
        }
      }
    }
}
