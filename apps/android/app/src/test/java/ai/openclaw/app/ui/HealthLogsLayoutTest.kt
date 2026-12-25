package ai.openclaw.app.ui

import ai.openclaw.app.GatewayHealthLogsSummary
import ai.openclaw.app.GatewayLogEntry
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.assertEllipsizedAtLineCount
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthLogsLayoutTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun longLogPreviewEllipsizesAfterTwoLinesAndOpensTheFullEntry() {
    val message = "Gateway connection timed out. ".repeat(20)
    val entry = GatewayLogEntry(time = "12:34", level = "warn", subsystem = "network", message = message, raw = message)
    var selected: GatewayLogEntry? = null
    composeRule.setContent {
      ClawDesignTheme {
        SettingsDetailFrame(route = SettingsRoute.Health, subtitle = "", onBack = {}) {
          GatewayLogsPanel(GatewayHealthLogsSummary(entries = listOf(entry))) { selected = it }
        }
      }
    }

    composeRule.onNodeWithText(message, useUnmergedTree = true).assertEllipsizedAtLineCount(2)
    composeRule.onNodeWithText(message).performClick()
    composeRule.runOnIdle { assertEquals(entry, selected) }
  }
}
