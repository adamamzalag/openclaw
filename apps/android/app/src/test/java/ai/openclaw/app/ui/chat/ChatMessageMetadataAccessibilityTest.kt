package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawDesignTheme
import androidx.activity.ComponentDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class ChatMessageMetadataAccessibilityTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun footerOffersOnlyAvailableActionsAndQuotesTheDisplayedText() {
    val available = mutableStateOf(true)
    val calls = mutableListOf<String>()
    composeRule.setContent {
      ClawDesignTheme {
        ChatAssistantFooter(
          agentName = "Molty",
          timestampMs = System.currentTimeMillis() - 720_000,
          metadata = emptyList(),
          text = "Answer",
          onReply = { calls += it },
          onToggleListen = if (available.value) ({ calls += "listen" }) else null,
          listenActive = false,
          onAddReaction = if (available.value) ({ calls += "react" }) else null,
        )
      }
    }
    composeRule.onNodeWithText("Molty").assertIsDisplayed()
    composeRule.onNodeWithText("12m").assertIsDisplayed()
    for (label in listOf("Reply", "Copy", "Listen", "Add reaction")) {
      composeRule.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
    }
    composeRule.runOnIdle {
      assertEquals(listOf(quoteChatMessage("Answer"), "listen", "react"), calls)
      available.value = false
    }
    composeRule.onNodeWithContentDescription("Listen").assertDoesNotExist()
    composeRule.onNodeWithContentDescription("Add reaction").assertDoesNotExist()
  }

  @Test
  fun timestampAnnouncesSheetStateAcrossOpeningDismissalAndReopening() {
    composeRule.setContent {
      ClawDesignTheme {
        ChatMessageTimestamp(1_789_776_060_000, listOf("Model" to "example-model"))
      }
    }
    val timestamp = composeRule.onNode(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Collapsed")))
    composeRule.onNodeWithText("Model: example-model").assertDoesNotExist()

    timestamp.performClick()
    composeRule.waitForIdle()
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Expanded")))
    composeRule.onNodeWithText("Model: example-model").assertIsDisplayed()

    composeRule.runOnIdle {
      (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
    }
    composeRule.waitForIdle()
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Collapsed")))
    composeRule.onNodeWithText("Model: example-model").assertDoesNotExist()

    timestamp.performClick()
    composeRule.waitForIdle()
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Expanded")))
    composeRule.onNodeWithText("Model: example-model").assertIsDisplayed()
  }

  @Test
  fun removingMetadataRetiresSheetStateAndRestoringMetadataStartsCollapsed() {
    val metadata = mutableStateOf(listOf("Model" to "example-model"))
    composeRule.setContent {
      ClawDesignTheme {
        ChatMessageTimestamp(1_789_776_060_000, metadata.value)
      }
    }
    composeRule.onNode(hasClickAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Model: example-model").assertIsDisplayed()
    val stateful = SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)
    composeRule.onNode(stateful).assert(
      SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Expanded")),
    )

    composeRule.runOnIdle { metadata.value = emptyList() }
    composeRule.onNodeWithText("Model: example-model").assertDoesNotExist()
    composeRule.onNode(hasClickAction()).assertDoesNotExist()
    composeRule.onNode(stateful).assertDoesNotExist()

    composeRule.runOnIdle { metadata.value = listOf("Model" to "replacement-model") }
    composeRule.onNode(hasClickAction()).assert(
      SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Collapsed")),
    )
    composeRule.onNodeWithText("Model: replacement-model").assertDoesNotExist()
    composeRule.onNode(hasClickAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Model: replacement-model").assertIsDisplayed()
  }
}
