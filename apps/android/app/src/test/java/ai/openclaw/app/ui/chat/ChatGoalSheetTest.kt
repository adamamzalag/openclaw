package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatGoalAction
import ai.openclaw.app.chat.ChatGoalStatus
import ai.openclaw.app.chat.ChatSessionGoal
import ai.openclaw.app.chat.SESSION_GOAL_MAX_CHARS
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawSheetController
import android.annotation.SuppressLint
import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowInfoTrackerDecorator
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatGoalSheetTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val goal = ChatSessionGoal("goal-1", "Ship it", ChatGoalStatus.Active, updatedAt = 10, tokensUsed = 184_000, tokenBudget = 500_000, note = "Tests are green")
  private var info by mutableStateOf(ChatGoalInfo(goal, canEdit = true, canStart = true, canClear = true, busy = false, saving = null, error = null))
  private lateinit var controller: ClawSheetController
  private val submitted = mutableListOf<ChatGoalAction>()
  private val done = mutableListOf<ChatGoalAction>()
  private var result = CompletableDeferred<Boolean>()
  private var dismissedErrors = 0

  @Before
  @SuppressLint("RestrictedApi")
  fun installTracker() {
    WindowInfoTracker.overrideDecorator(
      object : WindowInfoTrackerDecorator {
        override fun decorate(tracker: WindowInfoTracker): WindowInfoTracker =
          object : WindowInfoTracker by tracker {
            override fun windowLayoutInfo(activity: Activity): Flow<WindowLayoutInfo> = MutableStateFlow(WindowLayoutInfo(emptyList()))
          }
      },
    )
  }

  @After
  @SuppressLint("RestrictedApi")
  fun resetTracker() = WindowInfoTracker.reset()

  private fun open(initial: ChatGoalInfo = info) {
    info = initial
    composeRule.setContent {
      ClawDesignTheme {
        controller = rememberClawSheetController()
        ChatGoalSheet(
          controller = controller,
          info = info,
          submit = { action ->
            submitted += action
            result = CompletableDeferred()
            info = info.copy(saving = action, error = null)
            result
          },
          onDismissError = { dismissedErrors += 1 },
          onDone = { done += it },
        )
      }
    }
    composeRule.runOnIdle { assertTrue(controller.open()) }
    composeRule.waitForIdle()
  }

  private fun finish(
    succeeded: Boolean,
    error: String? = null,
  ) {
    composeRule.runOnIdle {
      info = info.copy(saving = null, error = error)
      result.complete(succeeded)
    }
    composeRule.waitForIdle()
  }

  private fun update(change: (ChatGoalInfo) -> ChatGoalInfo) {
    composeRule.runOnIdle { info = change(info) }
    composeRule.waitForIdle()
  }

  private fun editor() = composeRule.onNodeWithTag("chat-goal-objective")

  private fun button(label: String) = composeRule.onNode(hasText(label) and hasClickAction())

  @Test
  fun showsTheGoalAndSavesAnEdit() {
    open()
    editor().assertTextContains("Ship it")
    for (detail in listOf("Active", "184k/500k", "Tests are green")) composeRule.onNodeWithText(detail).performScrollTo().assertIsDisplayed()
    button("Save").performScrollTo().assertIsNotEnabled()
    editor().performTextReplacement("   ")
    button("Save").assertIsNotEnabled()
    editor().performTextReplacement(" Ship it today ")
    button("Save").performScrollTo().assertIsEnabled().performClick()
    val edit = ChatGoalAction.Edit("goal-1", "Ship it today")
    assertEquals(listOf<ChatGoalAction>(edit), submitted)
    editor().assertIsNotEnabled()
    assertTrue(done.isEmpty())
    finish(succeeded = true)
    assertEquals(listOf<ChatGoalAction>(edit), done)
    composeRule.runOnIdle { assertFalse(controller.isOpen) }
  }

  @Test
  fun aFailureKeepsTheEditAndSaysWhy() {
    open()
    editor().performTextReplacement("Ship it today")
    button("Save").performScrollTo().performClick()
    finish(succeeded = false, error = "goal changed; refresh and retry")
    composeRule.runOnIdle { assertTrue(controller.isOpen) }
    composeRule.onNodeWithText("goal changed; refresh and retry").performScrollTo().assertIsDisplayed()
    editor().assertTextContains("Ship it today")
    button("Save").performScrollTo().assertIsEnabled().performClick()
    assertEquals(2, submitted.size)
    finish(succeeded = false, error = "still no")
    assertTrue(done.isEmpty())
    assertEquals(0, dismissedErrors)
    composeRule.runOnIdle { controller.close() }
    composeRule.waitForIdle()
    assertEquals("Leaving the sheet leaves its error behind", 1, dismissedErrors)
  }

  @Test
  fun clearingAsksFirst() {
    open()
    button("Clear goal").performScrollTo().performClick()
    composeRule.onNodeWithText("Clear this goal?").assertIsDisplayed()
    button("Cancel").performClick()
    composeRule.onNodeWithText("Clear this goal?").assertDoesNotExist()
    assertTrue(submitted.isEmpty())
    button("Clear goal").performScrollTo().performClick()
    button("Clear").performClick()
    assertEquals(listOf<ChatGoalAction>(ChatGoalAction.Clear("goal-1")), submitted)
    finish(succeeded = true)
    assertEquals(submitted, done)
  }

  @Test
  fun aChatWithoutAGoalCanBeGivenOneOnceItIsIdle() {
    open(info.copy(goal = null, busy = true))
    button("Clear goal").assertDoesNotExist()
    editor().performTextReplacement("Ship it")
    composeRule.onNodeWithText("Wait for this reply to finish before setting a goal.").performScrollTo().assertIsDisplayed()
    button("Set goal").performScrollTo().assertIsNotEnabled()
    update { it.copy(busy = false) }
    button("Set goal").performScrollTo().assertIsEnabled().performClick()
    assertEquals(listOf<ChatGoalAction>(ChatGoalAction.Start("Ship it")), submitted)
  }

  @Test
  fun anAchievedGoalIsShownAndReplacedRatherThanEdited() {
    val achieved = goal.copy(status = ChatGoalStatus.Complete)
    open(info.copy(goal = achieved))
    composeRule.onNodeWithText("Ship it").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Achieved").performScrollTo().assertIsDisplayed()
    editor().performScrollTo().performTextReplacement("Write the notes")
    button("Set goal").performScrollTo().performClick()
    assertEquals(listOf<ChatGoalAction>(ChatGoalAction.Start("Write the notes", completed = achieved)), submitted)
  }

  @Test
  fun aChangeFromElsewhereNeverOverwritesAnUnsavedEdit() {
    open()
    update { it.copy(goal = goal.copy(objective = "From the web", updatedAt = 11)) }
    editor().assertTextContains("From the web")

    editor().performTextReplacement("Mine")
    update { it.copy(goal = goal.copy(objective = "From the web again", updatedAt = 12)) }
    editor().assertTextContains("Mine")
    composeRule.onNodeWithText("This goal changed somewhere else while you were editing.").performScrollTo().assertIsDisplayed()
    button("Save").performScrollTo().assertIsNotEnabled()
    button("Show the latest goal").performScrollTo().performClick()
    editor().assertTextContains("From the web again")

    // Progress on the same objective is not a conflict.
    editor().performTextReplacement("Mine")
    update { it.copy(goal = it.goal?.copy(tokensUsed = 200_000, updatedAt = 13)) }
    button("Save").performScrollTo().assertIsEnabled()
  }

  @Test
  fun readOnlyAccessShowsTheGoalWithoutControls() {
    open(info.copy(canEdit = false, canStart = false, canClear = false))
    composeRule.onNodeWithText("Ship it").assertIsDisplayed()
    editor().assertDoesNotExist()
    for (label in listOf("Save", "Set goal", "Clear goal")) button(label).assertDoesNotExist()
    update { it.copy(goal = null) }
    composeRule.onNodeWithText("No goal").assertIsDisplayed()
  }

  @Test
  fun losingAccessKeepsAnUnsavedEditInView() {
    open()
    editor().performTextReplacement("Mine")
    update { it.copy(canEdit = false, canStart = false, canClear = false) }
    editor().assertTextContains("Mine")
    button("Save").performScrollTo().assertIsNotEnabled()
  }

  @Test
  fun anObjectiveOverTheGatewaysLimitCannotBeSent() {
    open(info.copy(goal = null))
    editor().performTextReplacement("a".repeat(SESSION_GOAL_MAX_CHARS + 1))
    composeRule.onNodeWithText("Shorten the goal to 16,000 characters or fewer.").performScrollTo().assertIsDisplayed()
    button("Set goal").performScrollTo().assertIsNotEnabled()
  }

  @Test
  fun aGrowingEditOrErrorNeverPushesTheActionsOutOfReach() {
    open(info.copy(goal = null))
    editor().performTextReplacement((1..12).joinToString("\n") { "Step $it" })
    button("Set goal").performScrollTo().assertIsDisplayed()
    update { it.copy(error = "The gateway said no. ".repeat(20).trim()) }
    button("Set goal").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("The gateway said no.", substring = true).performScrollTo().assertIsDisplayed()
  }

  @Test
  fun theInfoRowShowsAShortFirstLine() {
    assertEquals("Ship it", chatGoalSummary("  Ship it\n"))
    assertEquals("Ship it…", chatGoalSummary("Ship it\nThen rest"))
    assertEquals("a".repeat(40), chatGoalSummary("a".repeat(40)))
    assertEquals("a".repeat(40) + "…", chatGoalSummary("a".repeat(41)))
    assertEquals("A surrogate pair is never split", "a".repeat(39) + "…", chatGoalSummary("a".repeat(39) + "😀b"))
  }
}
