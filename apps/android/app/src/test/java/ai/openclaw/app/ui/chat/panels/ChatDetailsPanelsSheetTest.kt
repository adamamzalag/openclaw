package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.ChatPlanStep
import ai.openclaw.app.chat.ChatPlanStepStatus
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatSessionDetails
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatWorker
import ai.openclaw.app.chat.ChatWorkerState
import ai.openclaw.app.chat.ChatWorkers
import ai.openclaw.app.chat.SessionDiffFile
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.annotation.SuppressLint
import android.app.Activity
import androidx.activity.ComponentDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowInfoTrackerDecorator
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatDetailsPanelsSheetTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val methods =
    setOf("sessions.describe", "sessions.diff", "sessions.list", "sessions.files.list", "sessions.files.get", "sessions.processes.list")
  private var access by mutableStateOf(ChatPanelAccess(connected = true, methods = methods, canRead = true))
  private var chat by mutableStateOf(ChatDetailsChat())
  private var target by mutableStateOf(ChatPanelTarget("gateway-a", "chat-a", "main"))
  private lateinit var host: ChatDetailsPanelsHost
  private val asked = mutableListOf<Pair<String, String>>()
  private var versionsOpened = 0
  private val gateway =
    ChatPanelGateway(
      requester = { _, method, params, _ ->
        asked += method to params
        when (method) {
          "sessions.describe" -> """{"session":{"visibility":"shared","worktree":{"branch":"feat/panels","repoRoot":"/code/openclaw"}}}"""
          "sessions.files.list" -> """{"root":"/work","files":[{"path":"src/App.kt","name":"App.kt","kind":"modified","missing":false},{"path":"notes.md","name":"notes.md","kind":"read","missing":false}]}"""
          else -> "{}"
        }
      },
      pullRequestEvents = emptyFlow(),
    )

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

  private fun worker(
    key: String,
    title: String,
  ) = ChatWorker(ChatSessionEntry(key = key, updatedAtMs = 1L, displayName = title), ChatWorkerState.Running, stopRunId = null)

  private fun open() {
    composeRule.setContent {
      ClawDesignTheme {
        key(target) {
          host = rememberChatDetailsPanelsHost()
          ChatDetailsPanelsSheet(
            host = host,
            target = target,
            gateway = gateway,
            access = access,
            chat = chat,
            loadDiff = { SessionDiffSnapshot(target.sessionKey, listOf(SessionDiffFile("src/App.kt", "modified", 4, 1)), 4, 1, root = "/work") },
            onRefreshProgress = null,
            onOpenVersions = { versionsOpened += 1 },
            onReference = {},
            workersPanel = { selected, _ -> Text("workers:${selected ?: "list"}") },
            webPanel = { Text("web:$it") },
          )
        }
      }
    }
    show()
  }

  private fun show() {
    composeRule.runOnIdle { assertTrue(host.controller.open()) }
    composeRule.waitForIdle()
  }

  private fun back() {
    composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    composeRule.waitForIdle()
  }

  private fun tap(label: String) = composeRule.onNode(hasText(label) and hasClickAction()).performClick()

  private fun openPanel(label: String) = composeRule.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("chat-panels-launcher"))).performScrollTo().performClick()

  @Test
  fun detailsShowsOnlySectionsWithSomethingInThem() {
    open()
    composeRule.onNodeWithText("feat/panels").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("+4 −1").performScrollTo().assertIsDisplayed()
    for (absent in listOf("Task progress", "Subagents", "Pull requests", "Outputs", "Versions")) composeRule.onNodeWithText(absent).assertDoesNotExist()
  }

  @Test
  fun detailsFollowsLiveProgressAndWorkers() {
    open()
    composeRule.runOnIdle {
      chat =
        ChatDetailsChat(
          running = true,
          progress = ChatProgressCard(1, 1L, null, listOf(ChatPlanStep("Read the code", ChatPlanStepStatus.Completed), ChatPlanStep("Write the sheet", ChatPlanStepStatus.InProgress))),
          workers = ChatWorkers(all = listOf(worker("worker-1", "Test writer")), working = 1),
        )
    }
    composeRule.onNodeWithText("Write the sheet").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("2/2").assertExists()
    composeRule.onNodeWithText("Test writer").performScrollTo().performClick()
    composeRule.onNodeWithText("workers:worker-1").assertIsDisplayed()
    back()
    composeRule.onNodeWithText("workers:list").assertIsDisplayed()
    back()
    composeRule.onNodeWithTag("chat-details-tab").assertIsDisplayed()
    composeRule.runOnIdle { chat = ChatDetailsChat() }
    composeRule.onNodeWithText("Test writer").assertDoesNotExist()
    composeRule.onNodeWithText("Write the sheet").assertDoesNotExist()
  }

  @Test
  fun theLauncherListsOnlyWorkingPanels() {
    open()
    tap("Panels")
    for (shown in listOf("Files", "Review", "Subagents", "Processes")) composeRule.onNodeWithText(shown).assertExists()
    for (absent in listOf("Side chat", "Browser", "Desktop", "Dashboard", "Terminal", "Portal", "Link reader", "Deep research")) composeRule.onNodeWithText(absent).assertDoesNotExist()
    composeRule.runOnIdle { access = access.copy(connected = false) }
    composeRule.onNodeWithText("Files").assertDoesNotExist()
    composeRule.onNodeWithText("Offline. Reconnect to your Gateway to open panels.").assertIsDisplayed()
  }

  @Test
  fun severalPanelsStayOpenAndCloseOneByOne() {
    open()
    tap("Panels")
    openPanel("Files")
    back()
    composeRule.onNodeWithTag("chat-panels-launcher").assertIsDisplayed()
    openPanel("Subagents")
    composeRule.onNodeWithText("workers:list").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Close Files panel").performClick()
    composeRule.onNodeWithText("workers:list").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Close Files panel").assertDoesNotExist()
    composeRule.onNodeWithContentDescription("Close Subagents panel").performClick()
    composeRule.onNodeWithTag("chat-panels-launcher").assertIsDisplayed()
    composeRule.onAllNodesWithTag("chat-open-panels").assertCountEquals(0)
    composeRule.runOnIdle { assertTrue("Closing panels never closes the sheet", host.controller.isOpen) }
    back()
    composeRule.runOnIdle { assertFalse(host.controller.isOpen) }
  }

  @Test
  fun filesFilterAndSearch() {
    open()
    tap("Panels")
    openPanel("Files")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    composeRule.onNodeWithText("notes.md").assertIsDisplayed()
    tap("Written")
    composeRule.onNodeWithText("notes.md").assertDoesNotExist()
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    tap("Read")
    composeRule.onNodeWithText("App.kt").assertDoesNotExist()
    composeRule.onNodeWithText("notes.md").assertIsDisplayed()
  }

  @Test
  fun closingTheSheetKeepsItsPlaceAndAnotherChatStartsFresh() {
    open()
    tap("Panels")
    openPanel("Subagents")
    composeRule.runOnIdle { host.controller.close() }
    composeRule.waitForIdle()
    show()
    composeRule.onNodeWithText("workers:list").assertIsDisplayed()
    composeRule.runOnIdle { target = ChatPanelTarget("gateway-b", "chat-b", "main") }
    composeRule.waitForIdle()
    composeRule.runOnIdle {
      assertFalse("The sheet does not follow into another chat", host.controller.isOpen)
      assertEquals(ChatDetailsPanelsState(), host.state)
    }
    asked.clear()
    show()
    composeRule.onNode(hasText("Details") and hasClickAction()).assertIsSelected()
    assertTrue(asked.isNotEmpty() && asked.all { (_, params) -> "chat-b" in params })
  }

  @Test
  fun aRevokedPanelClosesWhileAnOfflineOneWaits() {
    open()
    tap("Panels")
    openPanel("Subagents")
    composeRule.runOnIdle { access = access.copy(connected = false) }
    composeRule.onNodeWithText("Offline. Reconnect to your Gateway to continue here.").assertIsDisplayed()
    composeRule.runOnIdle { access = access.copy(connected = true) }
    composeRule.onNodeWithText("workers:list").assertIsDisplayed()
    composeRule.runOnIdle { access = access.copy(methods = methods - "sessions.list") }
    composeRule.onNodeWithTag("chat-panels-launcher").assertIsDisplayed()
    composeRule.onNodeWithText("Subagents").assertDoesNotExist()
  }

  @Test
  fun versionsAppearOnlyWhenThereIsAChoice() {
    chat = ChatDetailsChat(versions = 3)
    open()
    composeRule.onNodeWithText("Versions").performScrollTo().performClick()
    assertEquals(1, versionsOpened)
  }

  @Test
  fun sectionsNeedRealData() {
    assertTrue(chatDetailsSections(ChatDetailsChat(), ChatSessionDetails(), null, null, null).isEmpty())
    assertTrue(chatDetailsSections(ChatDetailsChat(versions = 1), null, null, null, emptyList()).isEmpty())
  }
}
