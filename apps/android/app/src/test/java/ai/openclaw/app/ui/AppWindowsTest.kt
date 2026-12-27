package ai.openclaw.app.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalMaterial3Api::class)
class AppWindowsTest {
  @get:Rule
  val ui = createComposeRule()

  private val fullscreen = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

  @Test
  fun openDialogFollowsBothThemeChanges() =
    assertBarChanges {
      AppDialog(onDismissRequest = {}) { Text("Dialog") }
    }

  @Test
  fun edgeToEdgeDialogFollowsBothThemeChanges() =
    assertBarChanges {
      AppDialog(onDismissRequest = {}, properties = fullscreen) { Text("Fullscreen") }
    }

  @Test
  fun openSheetFollowsBothThemeChanges() =
    assertBarChanges {
      val dark = LocalResolvedAppearanceIsDark.current
      AppModalBottomSheet(
        onDismissRequest = {},
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (dark) Color.Black else Color.White,
        contentColor = if (dark) Color.White else Color.Black,
      ) { Text("Sheet") }
    }

  @Test
  fun cameraDialogKeepsItsOwnBarAppearanceAcrossThemeChanges() =
    assertBarChanges(expectSync = false) {
      AppDialog(onDismissRequest = {}, properties = fullscreen, syncSystemBars = false) { Text("Camera") }
    }

  private fun assertBarChanges(
    expectSync: Boolean = true,
    content: @Composable () -> Unit,
  ) {
    val dark = mutableStateOf(true)
    ui.setContent {
      CompositionLocalProvider(LocalResolvedAppearanceIsDark provides dark.value, content = content)
    }
    val window = ui.runOnIdle { checkNotNull(ShadowDialog.getLatestDialog().window) }
    if (!expectSync) {
      ui.runOnIdle {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = true
        bars.isAppearanceLightNavigationBars = false
      }
    }
    for (isDark in listOf(true, false, true)) {
      ui.runOnIdle { dark.value = isDark }
      ui.runOnIdle {
        assertSame(window, ShadowDialog.getLatestDialog().window)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals("Status dark=$isDark", if (expectSync) !isDark else true, bars.isAppearanceLightStatusBars)
        assertEquals("Navigation dark=$isDark", if (expectSync) !isDark else false, bars.isAppearanceLightNavigationBars)
      }
    }
  }
}
