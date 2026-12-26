package ai.openclaw.app.ui.automations

import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h860dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CronAddSheetTest {
  @get:Rule
  val ui = createComposeRule()

  @Test
  fun validatesThenRetainsTheDraftAfterRejectionAndClosesOnlyOnSuccess() {
    lateinit var sheet: ClawSheetController
    val submissions = mutableListOf<JsonObject>()
    val response = CompletableDeferred<Unit>()
    var created = 0
    ui.setContent {
      ClawDesignTheme {
        sheet = rememberClawSheetController()
        CronAddSheet(
          controller = sheet,
          agents = listOf(GatewayAgentSummary("one", "First", null), GatewayAgentSummary("two", "Second", null)),
          defaultAgentId = "two",
          onCreate = {
            submissions.add(it)
            if (submissions.size == 1) error("Schedule rejected")
            response.await()
          },
          onCreated = { created++ },
        )
      }
    }
    ui.runOnIdle { assertTrue(sheet.open()) }
    // The label names the field; the hint shows an example rather than repeating it.
    ui.onNodeWithContentDescription("Name").assertTextContains("e.g. Morning briefing")
    ui.onAllNodesWithText("Name", useUnmergedTree = true).assertCountEquals(1)

    fun submit() = ui.onNodeWithText("Create automation").performScrollTo().performClick()
    submit()
    ui.onNodeWithText("Enter a name.").assertExists()
    assertTrue(submissions.isEmpty())
    ui.onNodeWithContentDescription("Name").performScrollTo().performTextInput("News")
    ui.onNodeWithContentDescription("Instruction").performScrollTo().performTextInput("Summarize headlines")
    ui.onNodeWithText("Second").assertIsSelected()
    ui.onNodeWithText("First").performScrollTo().performClick()
    ui.onNodeWithText("Enabled").performScrollTo().performClick()
    submit()
    ui.onNodeWithText("Schedule rejected").assertExists()
    ui.onNodeWithText("News").assertExists()
    ui.onNodeWithText("Summarize headlines").assertExists()
    ui.onNodeWithText("First").assertIsSelected()
    ui.onNodeWithText("Enabled").assertIsOff()
    assertEquals(0, created)
    submit()
    ui.onNodeWithText("Create automation").assertIsNotEnabled()
    assertEquals(2, submissions.size)
    assertEquals(submissions.first(), submissions.last())
    assertEquals(
      "one",
      submissions
        .last()
        .getValue("agentId")
        .jsonPrimitive.content,
    )
    assertEquals(
      "false",
      submissions
        .last()
        .getValue("enabled")
        .jsonPrimitive.content,
    )
    response.complete(Unit)
    ui.waitForIdle()
    assertFalse(sheet.isOpen)
    assertEquals(1, created)
  }
}
