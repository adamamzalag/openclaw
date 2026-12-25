package ai.openclaw.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1000dp-mdpi")
class SessionsScreenDescendantSignalsTest : ThreadsScreenTestBase() {
  @Test
  fun aFoldedParentShowsAndSpeaksAllFiveSignalsInBothLayoutsUntilItUnfolds() =
    withThreads { _, model, runtime ->
      fun child(
        name: String,
        state: String = "",
      ) = """{"key":"agent:main:$name","agentId":"main","label":"Child $name","updatedAt":5,"parentSessionKey":"agent:main:parent"$state}"""
      // The open chat is one of the children, and each of the others holds exactly one signal.
      rosterPublisher(model, runtime)(
        listOf(
          """{"key":"agent:main:parent","agentId":"main","label":"Parent chat","updatedAt":9}""",
          child("node-screenshot"),
          child("asking"),
          child("failed", ""","status":"failed""""),
          child("running", ""","status":"running","hasActiveRun":true"""),
          child("unread", ""","unread":true"""),
        ).joinToString(),
      )
      askIn(runtime, "agent:main:asking")
      val parent = composeRule.onNode(hasText("Parent chat") and hasClickAction())

      for (layout in listOf("Detailed", "Compact")) {
        composeRule.onNodeWithContentDescription("Filter and sort").performClick()
        composeRule.onNodeWithText(layout).performClick().assertIsSelected()
        composeRule.onNodeWithText("Done").performClick()

        composeRule.onNodeWithContentDescription("Collapse child sessions").performClick()
        composeRule.onNodeWithText("Child node-screenshot").assertDoesNotExist()
        parent.assertIsDisplayed().assert(hasText("Needs attention"))
        parent.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Thread failed, Current thread, Working, Unread"))
        // The parent holds the open thread; it is not the open thread.
        parent.assertIsNotSelected()
        composeRule.onNodeWithTag("claw-session-contains-current", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("claw-session-slot-Working", useUnmergedTree = true).assertExists()

        composeRule.onNodeWithContentDescription("Expand child sessions").performClick()
        parent.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        composeRule.onNodeWithText("Needs attention").assertDoesNotExist()
        composeRule.onNodeWithTag("claw-session-contains-current", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(hasText("Child node-screenshot") and hasClickAction()).assertIsSelected()
      }
    }
}
