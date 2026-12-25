package ai.openclaw.app.ui

import ai.openclaw.app.ui.design.ClawDesignTheme
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntRect
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h800dp-mdpi")
class SidebarDrawerInsetsTest {
  @get:Rule val composeRule = createComposeRule()

  private lateinit var view: View
  private var observedTop = -1

  @Test
  fun theDrawerPanelStartsBelowTheStatusBarAndPadsItsContentOnce() {
    show()
    assertEquals(STATUS_BAR.toFloat(), bounds("sidebar-drawer").top, 0.5f)
    assertEquals(800f, bounds("sidebar-drawer").bottom, 0.5f)
    assertEquals("The panel already cleared the status bar", STATUS_BAR.toFloat(), bounds("drawer-content").top, 0.5f)
  }

  @Test
  fun aBandBelowTheStatusBarIsNotPushedDownFurther() {
    show(band = IntRect(0, 400, 1000, 800))
    assertEquals(400f, bounds("sidebar-drawer").top, 0.5f)
    assertEquals(400f, bounds("drawer-content").top, 0.5f)
  }

  @Test
  fun aBandUnderTheStatusBarStillClearsIt() {
    show(band = IntRect(0, 0, 1000, 400))
    assertEquals(STATUS_BAR.toFloat(), bounds("sidebar-drawer").top, 0.5f)
    assertEquals(400f, bounds("sidebar-drawer").bottom, 0.5f)
    assertEquals(STATUS_BAR.toFloat(), bounds("drawer-content").top, 0.5f)
  }

  @Test
  fun thePermanentSidebarKeepsTheFullHeight() {
    show(panes = SidebarPaneBounds(start = IntRect(0, 0, 360, 800), end = IntRect(360, 0, 1000, 800)))
    val panel = bounds("sidebar-permanent")
    assertEquals(0f, panel.top, 0.5f)
    assertEquals(800f, panel.bottom, 0.5f)
    assertEquals("Its content pads itself once", STATUS_BAR.toFloat(), bounds("drawer-content").top, 0.5f)
  }

  private fun bounds(tag: String): Rect = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

  private fun show(
    band: IntRect? = null,
    panes: SidebarPaneBounds? = null,
  ) {
    composeRule.setContent {
      val activity = requireNotNull(LocalActivity.current)
      val localView = LocalView.current
      val top = WindowInsets.safeDrawing.getTop(LocalDensity.current)
      LaunchedEffect(activity) { WindowCompat.setDecorFitsSystemWindows(activity.window, false) }
      SideEffect {
        view = localView
        observedTop = top
      }
      ClawDesignTheme {
        SidebarNavigationShell(
          drawerState = rememberDrawerState(DrawerValue.Open),
          sidebarPanes = panes,
          sidebarBand = band,
          drawerContent = {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { Box(Modifier.fillMaxSize().testTag("drawer-content")) }
          },
        ) {}
      }
    }
    composeRule.runOnIdle {
      ViewCompat.dispatchApplyWindowInsets(
        view,
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
          .setVisible(WindowInsetsCompat.Type.statusBars(), true)
          .build(),
      )
    }
    composeRule.waitForIdle()
    assertEquals("Compose must observe platform insets before judging layout", STATUS_BAR, observedTop)
  }

  private companion object {
    const val STATUS_BAR = 40
  }
}
