package ai.openclaw.app.ui

import ai.openclaw.app.ui.design.ClawDesignTheme
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class SidebarDrawerGestureTest {
  @get:Rule val composeRule = createComposeRule()

  private lateinit var drawer: DrawerState
  private lateinit var table: ScrollState

  @Test
  fun plainContentSwipeOpensTheDrawer() {
    show()
    swipe("plain", 200f)
    assertDrawer(DrawerValue.Open)
  }

  @Test
  fun tableAtItsLeadingEdgeLetsTheSwipeOpenTheDrawer() {
    show()
    swipe("table", 200f)
    assertDrawer(DrawerValue.Open)
  }

  @Test
  fun rtlTableAtItsLeadingEdgeOpensTowardTheOtherSide() {
    show(direction = LayoutDirection.Rtl)
    swipe("table", -200f)
    assertDrawer(DrawerValue.Open)
  }

  @Test
  fun scrolledTableKeepsTheWholeSwipeEvenPastItsEdge() {
    show()
    composeRule.runOnIdle { runBlocking { table.scrollTo(60) } }
    swipe("table", 250f)
    composeRule.runOnIdle { assertEquals(0, table.value) }
    assertDrawer(DrawerValue.Closed)
    swipe("table", 200f)
    assertDrawer(DrawerValue.Open)
  }

  @Test
  fun forwardAndShortSwipesLeaveTheDrawerClosed() {
    show()
    swipe("table", -200f)
    composeRule.runOnIdle { assertTrue(table.value > 0) }
    assertDrawer(DrawerValue.Closed)
    composeRule.runOnIdle { runBlocking { table.scrollTo(0) } }
    swipe("table", 40f)
    assertDrawer(DrawerValue.Closed)
  }

  @Test
  fun verticalScrollAndHeldRowsNeverOpenTheDrawer() {
    show()
    composeRule.onNodeWithTag("table").performTouchInput { swipe(center, center + Offset(10f, -200f), 200) }
    assertDrawer(DrawerValue.Closed)
  }

  @Test
  fun disabledGesturesStayDisabledOverTables() {
    show(gesturesEnabled = false)
    swipe("table", 200f)
    assertDrawer(DrawerValue.Closed)
  }

  private fun swipe(
    tag: String,
    dx: Float,
  ) {
    composeRule.onNodeWithTag(tag).performTouchInput {
      val start = Offset(if (dx > 0f) 60f else 340f, 50f)
      swipe(start, start + Offset(dx, 0f), 300)
    }
    composeRule.waitForIdle()
  }

  private fun assertDrawer(expected: DrawerValue) {
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertEquals(expected, drawer.currentValue) }
  }

  private fun show(
    direction: LayoutDirection = LayoutDirection.Ltr,
    gesturesEnabled: Boolean = true,
  ) {
    composeRule.setContent {
      CompositionLocalProvider(LocalLayoutDirection provides direction) {
        ClawDesignTheme {
          drawer = rememberDrawerState(DrawerValue.Closed)
          table = rememberScrollState()
          SidebarNavigationShell(
            drawerState = drawer,
            gesturesEnabled = gesturesEnabled,
            drawerContent = { Box(Modifier.fillMaxSize()) },
          ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
              Box(
                Modifier
                  .fillMaxWidth()
                  .height(100.dp)
                  .testTag("table")
                  .horizontalScroll(table),
              ) {
                Box(Modifier.width(1200.dp).height(100.dp).background(Color.Gray))
              }
              Box(Modifier.fillMaxWidth().height(1200.dp).testTag("plain"))
            }
          }
        }
      }
    }
    composeRule.waitForIdle()
  }
}
