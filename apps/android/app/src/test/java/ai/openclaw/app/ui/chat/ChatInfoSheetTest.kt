package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.capturePolishProof
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.height
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatInfoSheetTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun aLongGoalStaysOnItsLabelsLineLikeTheRowsAroundIt() {
    val dark = mutableStateOf(false)
    lateinit var sheet: ClawSheetController
    val objective = "Ship the release notes and tell everyone about them"
    composeRule.setContent {
      ClawDesignTheme(dark = dark.value) {
        sheet = rememberClawSheetController()
        ChatInfoSheet(
          controller = sheet,
          info = chatInfo(ChatInfoGoal(objective = objective, canSet = true, onOpen = {})),
        )
      }
    }
    composeRule.runOnIdle { assertTrue(sheet.open()) }

    fun row(label: String) = composeRule.onNode(hasText(label) and hasClickAction()).getUnclippedBoundsInRoot()

    fun text(value: String): SemanticsNodeInteraction = composeRule.onNodeWithText(value, useUnmergedTree = true)

    for (mode in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = mode }
      composeRule.waitForIdle()
      capturePolishProof(composeRule.onNode(isDialog()), "chat-info-goal-${if (mode) "dark" else "light"}")
      val label = text("Goal").getUnclippedBoundsInRoot()
      val value = text(chatGoalSummary(objective))
      val bounds = value.getUnclippedBoundsInRoot()
      assertEquals("The goal is as tall as its neighbours", row("Model").height.value, row("Goal").height.value, 1f)
      assertEquals("The goal sits on its label's line", (label.top + label.bottom).value / 2, (bounds.top + bounds.bottom).value / 2, 1f)
      assertTrue("The goal never reaches its label", bounds.left > label.left)
      assertEquals("Values share a trailing edge", text("Work").getUnclippedBoundsInRoot().right.value, bounds.right.value, 2f)
      val layouts = mutableListOf<TextLayoutResult>()
      value.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      assertEquals(1, layouts.single().lineCount)
    }
  }

  @Test
  fun aBlankGoalReadsAsUnset() {
    val canSet = mutableStateOf(true)
    lateinit var sheet: ClawSheetController
    composeRule.setContent {
      ClawDesignTheme {
        sheet = rememberClawSheetController()
        ChatInfoSheet(controller = sheet, info = chatInfo(ChatInfoGoal(objective = " \n ", canSet = canSet.value, onOpen = {})))
      }
    }
    composeRule.runOnIdle { assertTrue(sheet.open()) }
    composeRule.onNodeWithText("Set goal", useUnmergedTree = true).assertExists()
    composeRule.runOnIdle { canSet.value = false }
    composeRule.onNodeWithText("None", useUnmergedTree = true).assertExists()
  }

  private fun chatInfo(goal: ChatInfoGoal) =
    ChatInfo(
      title = "Release planning",
      model = "Claude Opus 5.6",
      onChooseModel = {},
      stored = true,
      folder = "Work",
      onMoveToFolder = {},
      context = "25%",
      onOpenContext = {},
      compact = null,
      alertsMuted = false,
      onMuteAlerts = {},
      manage = emptyList(),
      onOpenManage = {},
      onManage = {},
      goal = goal,
    )
}
