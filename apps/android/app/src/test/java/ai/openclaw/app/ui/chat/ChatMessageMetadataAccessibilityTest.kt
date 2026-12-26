package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.widget.Magnifier
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class ChatMessageMetadataAccessibilityTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun footerOffersOnlyAvailableActionsAndReturnsUnquotedText() {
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
      assertEquals(listOf("Answer", "listen", "react"), calls)
      available.value = false
    }
    composeRule.onNodeWithContentDescription("Listen").assertDoesNotExist()
    composeRule.onNodeWithContentDescription("Add reaction").assertDoesNotExist()
  }

  @Test
  fun onlyLatestReplyShowsInlineButtonsAndOlderReplyRetainsAccessibleActions() {
    val calls = mutableListOf<String>()
    val labels = listOf("Reply", "Copy", "Listen", "Add reaction")
    composeRule.setContent {
      ClawDesignTheme {
        Column {
          for (answer in listOf("Older", "Latest")) {
            val reply: (String) -> Unit = { calls += it }
            val listen: () -> Unit = { calls += "listen" }
            val react: () -> Unit = { calls += "react" }
            ChatMessageActionHost(
              text = answer,
              onReply = reply,
              modifier = Modifier.testTag(answer),
              onToggleListen = listen,
              onAddReaction = react,
            ) {
              ChatAssistantFooter(
                agentName = answer,
                showInlineActions = answer == "Latest",
                timestampMs = System.currentTimeMillis() - 720_000,
                metadata = listOf("Model" to "example-model"),
                text = answer,
                onReply = reply,
                onToggleListen = listen,
                listenActive = false,
                onAddReaction = react,
              )
            }
          }
        }
      }
    }
    for (label in labels) {
      composeRule.onNodeWithContentDescription(label).assertIsDisplayed().assert(hasAnyAncestor(hasTestTag("Latest")))
    }
    val older = composeRule.onNodeWithTag("Older")
    val bounds = older.getUnclippedBoundsInRoot()
    assertTrue(bounds.bottom - bounds.top >= 48.dp)
    val actions = older.fetchSemanticsNode().config[SemanticsActions.CustomActions].associateBy { it.label }
    composeRule.runOnIdle {
      for (label in labels) assertTrue(actions.getValue(label).action())
      assertEquals(listOf("Older", "listen", "react"), calls)
    }
    older.performSemanticsAction(SemanticsActions.OnLongClick)
    for (label in labels) composeRule.onNodeWithText(label).assertIsDisplayed()
  }

  @Test
  @Config(shadows = [ChatSelectionMagnifier::class])
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun renderedLongPressDoesNotOpenTheRawMessageMenuAndOlderFooterStillOpensInfo() {
    val source = "Rendered **answer** here"
    val metadata = listOf("Model" to "earlier-model")
    composeRule.setContent {
      ClawDesignTheme {
        ChatMessageActionHost(text = source, onReply = {}, selectableProse = true, infoMetadata = metadata) {
          Column {
            ChatMessageTextSurface(user = false, assistantAnswer = true) {
              SelectableChatProse(enabled = true, onReply = {}, onRead = null) {
                ChatMarkdown(text = source, textColor = androidx.compose.ui.graphics.Color.Black)
              }
            }
            ChatAssistantFooter(
              agentName = "Earlier",
              showInlineActions = false,
              timestampMs = null,
              metadata = metadata,
              text = source,
              onReply = {},
              onToggleListen = null,
              listenActive = false,
              onAddReaction = null,
            )
          }
        }
      }
    }
    composeRule.onNodeWithText("Rendered answer here", useUnmergedTree = true).performTouchInput { longClick(center) }
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertTrue("Native selection handles should appear", composeRule.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty())
    composeRule.onNodeWithContentDescription("Message actions").performClick()
    composeRule.onNodeWithText("Select raw text").assertIsDisplayed()
    composeRule.onNodeWithText("Copy").assertIsDisplayed()
    composeRule.onNodeWithText("Copy as markdown").assertDoesNotExist()
    composeRule.onNode(hasAnyAncestor(isDialog()) and hasText("Message info")).performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithText("Model: earlier-model").assertIsDisplayed()
  }

  @Test
  fun timestampAnnouncesInlineStateAcrossOpeningCollapseAndReopening() {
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

    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithText("ⓘ").assertDoesNotExist()
    timestamp.performClick()
    composeRule.waitForIdle()
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Collapsed")))
    composeRule.onNodeWithText("Model: example-model").assertDoesNotExist()

    timestamp.performClick()
    composeRule.waitForIdle()
    timestamp.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Expanded")))
    composeRule.onNodeWithText("Model: example-model").assertIsDisplayed()
  }

  @Test
  fun removingMetadataRetiresInlineStateAndRestoringMetadataStartsCollapsed() {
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

@Implements(Magnifier::class)
class ChatSelectionMagnifier {
  @Implementation
  fun show(
    x: Float,
    y: Float,
  ) {
    check(x.isFinite() && y.isFinite())
  }

  @Implementation
  fun show(
    x: Float,
    y: Float,
    lensX: Float,
    lensY: Float,
  ) {
    show(x, y)
    check(lensX.isFinite() && lensY.isFinite())
  }
}
