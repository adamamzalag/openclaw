package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatDisplayPreferences
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class ChatAdvancedSheetTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun displaySwitchesStayOpenAndUnavailableGatewayActionsAreAbsent() {
    val prefs = mutableStateOf(ChatDisplayPreferences())
    lateinit var controller: ClawSheetController
    composeRule.setContent {
      ClawDesignTheme(dark = false) {
        controller = rememberClawSheetController()
        ChatAdvancedSheet(
          controller = controller,
          display = prefs.value,
          onChange = { change -> prefs.value = change(prefs.value) },
          onAppearance = null,
          forkLastCompleted = false,
          onFork = null,
        )
      }
    }
    composeRule.runOnIdle { assertTrue(controller.open()) }
    for (label in listOf("Reasoning", "Tool calls", "Keep commentary", "Speech bubbles")) {
      composeRule
        .onNodeWithText(label)
        .performScrollTo()
        .assertIsOn()
        .performClick()
    }
    composeRule.runOnIdle { assertEquals(ChatDisplayPreferences(false, false, false, false), prefs.value) }
    composeRule.onNodeWithText("Icon & color").assertDoesNotExist()
    composeRule.onNodeWithText("Fork session").assertDoesNotExist()
  }
}
