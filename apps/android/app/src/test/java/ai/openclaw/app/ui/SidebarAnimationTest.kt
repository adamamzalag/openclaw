package ai.openclaw.app.ui

import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidebarAnimationTest {
  @get:Rule val composeRule = createComposeRule()

  @Test
  fun ltrOpeningKeepsContentRigidAndStopsAtWindowEdge() = verifyOpening(LayoutDirection.Ltr, 400, 336, dark = true)

  @Test
  @Config(qualifiers = "w600dp-h800dp-xhdpi")
  fun rtlOpeningKeepsContentRigidAndStopsAtWindowEdge() = verifyOpening(LayoutDirection.Rtl, 600, 360, dark = false)

  private fun verifyOpening(
    direction: LayoutDirection,
    windowDp: Int,
    drawerDp: Int,
    dark: Boolean,
  ) {
    lateinit var state: DrawerState
    lateinit var scope: CoroutineScope
    var background = Color.Unspecified
    var contentWidth = 0
    var expectedWidth = 0
    var rootWidth = 0
    var contentX = 0f
    composeRule.setContent {
      CompositionLocalProvider(LocalLayoutDirection provides direction) {
        ClawDesignTheme(dark = dark) {
          val drawer = rememberDrawerState(DrawerValue.Closed)
          val coroutineScope = rememberCoroutineScope()
          background = if (dark) ClawTheme.colors.surface else ClawTheme.colors.canvas
          expectedWidth = with(LocalDensity.current) { drawerDp.dp.roundToPx() }
          rootWidth = with(LocalDensity.current) { windowDp.dp.roundToPx() }
          SideEffect {
            state = drawer
            scope = coroutineScope
          }
          SidebarNavigationShell(
            drawerState = drawer,
            drawerContent = {
              Box(
                Modifier.fillMaxSize().onGloballyPositioned {
                  contentWidth = it.size.width
                  contentX = it.positionInRoot().x
                },
              )
            },
            content = { Box(Modifier.fillMaxSize().background(Color.Magenta)) },
          )
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnIdle { scope.launch { state.moveSidebar(DrawerValue.Open, animationsEnabled = true) } }
    var previous = state.currentOffset
    repeat(23) {
      composeRule.mainClock.advanceTimeByFrame()
      composeRule.waitForIdle()
      if (state.currentOffset < 0f && state.currentOffset > -expectedWidth) {
        assertEquals("Drawer content must not reflow while sliding at offset ${state.currentOffset}", expectedWidth, contentWidth)
      }
      val visibleOffset = state.currentOffset.roundToInt().coerceAtMost(0)
      val expectedX = if (direction == LayoutDirection.Ltr) visibleOffset else rootWidth - expectedWidth - visibleOffset
      assertEquals("Content must translate rigidly and never pass its open anchor", expectedX.toFloat(), contentX, 1f)
      assertTrue("No bounce at the open anchor", state.currentOffset in previous..0f)
      previous = state.currentOffset
    }
    assertTrue(state.isOpen)
    assertEquals(expectedWidth, contentWidth)
    val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
    val start = if (direction == LayoutDirection.Ltr) 0 else bitmap.width - 1
    val end = bitmap.width - 1 - start
    assertEquals(background.toArgb(), bitmap.getPixel(start, bitmap.height / 2))
    val expectedScrim = if (dark) Color(0x8005070B) else Color(0x52101014)
    val actual = Color(bitmap.getPixel(end, bitmap.height / 2))
    val expected = expectedScrim.compositeOver(Color.Magenta)
    assertEquals(expected.red, actual.red, 0.01f)
    assertEquals(expected.green, actual.green, 0.01f)
    assertEquals(expected.blue, actual.blue, 0.01f)
    composeRule.mainClock.autoAdvance = true
    composeRule.onRoot().performTouchInput { click(Offset(if (end == 0) 12f else end - 12f, center.y)) }
    composeRule.runOnIdle { assertTrue(state.isClosed) }
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnIdle { scope.launch { state.moveSidebar(DrawerValue.Open, animationsEnabled = false) } }
    composeRule.runOnIdle {
      assertTrue(state.isOpen)
      assertEquals(0f, state.currentOffset, 0f)
    }
  }
}
