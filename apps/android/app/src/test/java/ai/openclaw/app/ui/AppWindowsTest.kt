package ai.openclaw.app.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

  @Test
  fun openDialogFollowsBothThemeChanges() = assertBarChanges(sheet = false)

  @Test
  fun openSheetFollowsBothThemeChanges() = assertBarChanges(sheet = true)

  private fun assertBarChanges(sheet: Boolean) {
    val dark = mutableStateOf(true)
    ui.setContent {
      CompositionLocalProvider(LocalResolvedAppearanceIsDark provides dark.value) {
        if (sheet) {
          AppModalBottomSheet(
            onDismissRequest = {},
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = if (dark.value) Color.Black else Color.White,
            contentColor = if (dark.value) Color.White else Color.Black,
          ) { Text("Sheet") }
        } else {
          AppDialog(onDismissRequest = {}) { Text("Dialog") }
        }
      }
    }
    val window = ui.runOnIdle { checkNotNull(ShadowDialog.getLatestDialog().window) }
    for (isDark in listOf(true, false, true)) {
      ui.runOnIdle { dark.value = isDark }
      ui.runOnIdle {
        assertSame(window, ShadowDialog.getLatestDialog().window)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals("Status dark=$isDark", !isDark, bars.isAppearanceLightStatusBars)
        assertEquals("Navigation dark=$isDark", !isDark, bars.isAppearanceLightNavigationBars)
      }
    }
  }
}
