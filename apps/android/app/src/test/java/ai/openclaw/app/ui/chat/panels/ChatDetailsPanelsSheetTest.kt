package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.AppearanceThemeFamily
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
import ai.openclaw.app.chat.ChatWorkspaceAccess
import ai.openclaw.app.chat.SessionDiffFile
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.sheetSelection
import android.annotation.SuppressLint
import android.app.Activity
import androidx.activity.ComponentDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowInfoTrackerDecorator
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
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
  private var current = true
  private var diffReads = 0

  /** The connection that is really there, when the sheet has not seen the change yet. */
  private var liveConnection: Long? = null
  private val refused = mutableListOf<Pair<String, Long>>()

  private fun requireLive(
    approved: Long,
    method: String,
  ) {
    if (approved == (liveConnection ?: access.connection)) return
    refused += method to approved
    throw CancellationException("The conversation's connection changed.")
  }

  private val allowed = """{"session":{"visibility":"shared","workspaceReadDisabledReason":null,"worktree":{"branch":"feat/panels","repoRoot":"/code/openclaw"}}}"""
  private var describe: suspend () -> String = { allowed }
  private val gateway =
    ChatPanelGateway(
      requester = { _, approved, method, params, _ ->
        approved?.let { requireLive(it, method) }
        asked += method to params
        when (method) {
          "sessions.describe" -> describe()
          "portal.list" -> """{"portals":[{"id":"p1","title":"Preview site","publicUrl":"https://gw.example:9000/"}]}"""
          "deep-research.view.v1.list" -> """{"jobs":[{"jobId":"j1","title":"Battery life","state":"running","summary":"Gathering"}]}"""
          "sessions.companion.state" -> """{"exchanges":[{"question":"Why?","answer":"Because.","ts":5}]}"""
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
            offered = access,
            chat = chat,
            isCurrent = { current },
            loadDiff = { approved ->
              requireLive(approved, "sessions.diff")
              diffReads += 1
              SessionDiffSnapshot(target.sessionKey, listOf(SessionDiffFile("src/App.kt", "modified", 4, 1)), 4, 1, root = "/work")
            },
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
    for (absent in listOf("Side chat", "Browser", "Desktop", "Dashboard", "Link reader")) composeRule.onNodeWithText(absent).assertDoesNotExist()
    for (explained in listOf("Portal", "Terminal", "Deep research")) {
      composeRule.onNodeWithText(explained).assertExists()
      composeRule.onNode(hasText(explained) and hasClickAction()).assertDoesNotExist()
    }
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
  fun onlyAnAnsweredPreviewSaysTheFileCannotBePreviewed() {
    val unpreviewable = "This file cannot be previewed. It may be binary or too large."
    access = access.copy(connection = 1L)
    open()
    tap("Panels")
    openPanel("Files")
    // The sheet is still drawn for connection 1 when the file is opened, so the read is cancelled.
    composeRule.runOnIdle { liveConnection = 2L }
    tap("App.kt")
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertTrue("sessions.files.get" to 1L in refused) }
    composeRule.onNodeWithText(unpreviewable).assertDoesNotExist()
    composeRule.onNodeWithText("Loading file…").assertIsDisplayed()

    // Once the sheet follows, the Gateway answers without a preview.
    composeRule.runOnIdle { access = access.copy(connection = 2L) }
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertTrue(asked.any { it.first == "sessions.files.get" }) }
    composeRule.onNodeWithText(unpreviewable).assertIsDisplayed()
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
  fun portalAndDeepResearchOpenNatively() {
    access = access.copy(canWrite = true, methods = methods + setOf("portal.list", "deep-research.view.v1.list"))
    open()
    tap("Panels")
    openPanel("Portal")
    composeRule.onNodeWithText("Preview site").assertIsDisplayed()
    back()
    openPanel("Deep research")
    composeRule.onNodeWithText("Battery life").assertIsDisplayed()
    composeRule.onNodeWithText("Running · Gathering").assertIsDisplayed()
  }

  private fun assertWorkspaceClosed() {
    composeRule.onNodeWithText("Subagents").assertExists()
    composeRule.onNodeWithText("Files").assertDoesNotExist()
    composeRule.onNodeWithText("Review").assertDoesNotExist()
    composeRule.runOnIdle {
      assertEquals(0, diffReads)
      assertTrue(asked.none { (method, _) -> method.startsWith("sessions.files") || method.startsWith("agents.workspace") })
    }
  }

  @Test
  fun filesAndReviewWaitForThePendingAnswer() {
    val answer = CompletableDeferred<String>()
    describe = { answer.await() }
    open()
    tap("Panels")
    assertWorkspaceClosed()
    composeRule.runOnIdle { answer.complete(allowed) }
    composeRule.onNodeWithText("Files").assertExists()
    composeRule.onNodeWithText("Review").assertExists()
    composeRule.runOnIdle { assertEquals(1, diffReads) }
  }

  @Test
  fun filesAndReviewStayClosedWithoutADescription() {
    access = access.copy(methods = methods - "sessions.describe")
    open()
    tap("Panels")
    assertWorkspaceClosed()
  }

  @Test
  fun filesAndReviewStayClosedForAnAbsentChat() {
    describe = { """{"session":null}""" }
    open()
    tap("Panels")
    assertWorkspaceClosed()
  }

  @Test
  fun filesAndReviewStayClosedAfterAFailedDescription() {
    describe = { error("offline") }
    open()
    tap("Panels")
    assertWorkspaceClosed()
  }

  @Test
  fun filesAndReviewStayClosedWhenDenied() {
    describe = { """{"session":{"workspaceReadDisabledReason":"sandboxed"}}""" }
    open()
    tap("Panels")
    assertWorkspaceClosed()
  }

  @Test
  fun openFilesCloseToAFailedCheckAndLeaveOnADenial() {
    open()
    tap("Panels")
    openPanel("Files")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    describe = { error("offline") }
    composeRule.runOnIdle { host.refresh() }
    composeRule.onNodeWithText("Couldn’t confirm access to this chat’s workspace.").assertIsDisplayed()
    composeRule.onNodeWithText("App.kt").assertDoesNotExist()
    describe = { allowed }
    tap("Try again")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    describe = { """{"session":{"workspaceReadDisabledReason":"sandboxed"}}""" }
    composeRule.runOnIdle { host.refresh() }
    composeRule.onNodeWithTag("chat-panels-launcher").assertIsDisplayed()
    composeRule.onNodeWithText("Files").assertDoesNotExist()
  }

  @Test
  fun aNewConnectionAsksAboutTheWorkspaceAgain() {
    open()
    composeRule.runOnIdle { assertEquals(ChatWorkspaceAccess.Allowed, host.workspaceAccess(access.connection)) }
    describe = { awaitCancellation() }
    composeRule.runOnIdle { access = access.copy(connected = false) }
    composeRule.waitForIdle()
    composeRule.runOnIdle { access = access.copy(connected = true) }
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertEquals(ChatWorkspaceAccess.Unknown, host.workspaceAccess(access.connection)) }
    composeRule.onNodeWithText("+4 −1").assertDoesNotExist()
  }

  /** Shows the counts and the files of connection 1, then moves straight to connection 2 without ever being offline. */
  private fun reconnectUnseen(nextDescribe: suspend () -> String) {
    access = access.copy(connection = 1L)
    open()
    composeRule.onNodeWithText("+4 −1").performScrollTo().assertIsDisplayed()
    tap("Panels")
    openPanel("Files")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    describe = nextDescribe
    composeRule.runOnIdle {
      assertEquals(ChatWorkspaceAccess.Allowed, host.workspaceAccess(1L))
      assertEquals(1, diffReads)
      asked.clear()
      access = access.copy(connection = 2L)
      assertEquals("Closed before anything is drawn or asked again", ChatWorkspaceAccess.Unknown, host.workspaceAccess(2L))
    }
    composeRule.waitForIdle()
  }

  private fun assertNothingOfTheWorkspaceIsLeft() {
    composeRule.onNodeWithText("App.kt").assertDoesNotExist()
    composeRule.runOnIdle {
      assertEquals(ChatWorkspaceAccess.Unknown, host.workspaceAccess(2L))
      assertEquals(null, host.files.value)
      assertEquals(null, host.diff.value)
      assertEquals(1, diffReads)
      assertEquals(listOf("sessions.describe"), asked.map { (method, _) -> method })
      host.update { it.select(ChatDetailsPanelsTab.Details) }
    }
    composeRule.onNodeWithText("feat/panels").assertExists()
    composeRule.onNodeWithText("+4 −1").assertDoesNotExist()
  }

  @Test
  fun aReconnectNobodySawClosesTheWorkspaceUntilItIsConfirmedAgain() {
    val answer = CompletableDeferred<String>()
    reconnectUnseen { answer.await() }
    composeRule.onNodeWithText("Checking access to this chat’s workspace…").assertIsDisplayed()
    assertNothingOfTheWorkspaceIsLeft()
    composeRule.runOnIdle { answer.complete(allowed) }
    composeRule.onNodeWithText("+4 −1").performScrollTo().assertIsDisplayed()
    composeRule.runOnIdle {
      assertEquals(ChatWorkspaceAccess.Allowed, host.workspaceAccess(2L))
      assertEquals(2, diffReads)
    }
    tap("Panels")
    openPanel("Files")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
  }

  @Test
  fun aReconnectNobodySawStaysClosedWhenTheNewCheckFails() {
    reconnectUnseen { error("offline") }
    composeRule.onNodeWithText("Couldn’t confirm access to this chat’s workspace.").assertIsDisplayed()
    assertNothingOfTheWorkspaceIsLeft()
  }

  @Test
  fun anAnswerFromTheOldConnectionDoesNotOpenTheNewOne() {
    val old = CompletableDeferred<String>()
    describe = { old.await() }
    access = access.copy(connection = 1L)
    open()
    tap("Panels")
    describe = { awaitCancellation() }
    composeRule.runOnIdle {
      // The old answer is in, but the new connection is known before it could be handled.
      old.complete(allowed)
      access = access.copy(connection = 2L)
    }
    composeRule.waitForIdle()
    assertWorkspaceClosed()
    composeRule.runOnIdle { assertEquals(ChatWorkspaceAccess.Unknown, host.workspaceAccess(2L)) }
  }

  @Test
  fun aSearchStillWaitingWhenTheConnectionChangesKeepsTheOldRevision() {
    access = access.copy(connection = 1L)
    open()
    tap("Panels")
    openPanel("Files")
    composeRule.onNodeWithText("App.kt").assertIsDisplayed()
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnIdle { host.filesQuery = "App" }
    composeRule.waitForIdle()
    composeRule.mainClock.advanceTimeBy(100)
    composeRule.runOnIdle {
      asked.clear()
      assertTrue(refused.isEmpty())
      // The sheet is still drawn for connection 1 when the wait ends.
      liveConnection = 2L
    }
    composeRule.mainClock.advanceTimeBy(400)
    composeRule.runOnIdle {
      assertEquals(listOf("sessions.files.list" to 1L), refused)
      assertTrue(asked.isEmpty())
    }
    composeRule.onNodeWithText("Couldn’t load files. Check your connection, then try again.").assertDoesNotExist()
  }

  @Test
  fun aDiffReadBeforeTheSheetSeesTheNewConnectionKeepsTheOldRevision() {
    access = access.copy(connection = 1L)
    open()
    composeRule.runOnIdle {
      assertEquals(1, diffReads)
      liveConnection = 2L
      host.refresh()
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle {
      assertTrue("sessions.diff" to 1L in refused)
      assertEquals(1, diffReads)
      assertFalse(host.diff.failed)
    }
  }

  @Test
  fun aSideChatButtonOfAChatNoLongerSelectedSendsNothing() {
    access = access.copy(canWrite = true, methods = methods + setOf("sessions.companion.state", "sessions.companion.ask", "sessions.companion.reset"))
    open()
    tap("Panels")
    openPanel("Side chat")
    composeRule.runOnIdle {
      host.sideChat.edit("Why?")
      current = false
    }
    composeRule.onNodeWithContentDescription("Ask").performClick()
    tap("Clear side chat")
    composeRule.runOnIdle {
      assertEquals("Why?", host.sideChat.draft)
      assertTrue(asked.none { (method, _) -> method == "sessions.companion.ask" || method == "sessions.companion.reset" })
      current = true
    }
    composeRule.onNodeWithContentDescription("Ask").performClick()
    composeRule.runOnIdle { assertTrue(asked.any { (method, _) -> method == "sessions.companion.ask" }) }
  }

  @Test
  fun tabsAndFileFiltersHaveFullTouchTargets() {
    open()
    for (label in listOf("Details", "Panels")) {
      composeRule
        .onNode(hasText(label) and hasClickAction())
        .assertHeightIsAtLeast(48.dp)
        .assertWidthIsAtLeast(48.dp)
    }
    // The outermost pixels of the tab count too, not only the painted pill.
    composeRule.onNode(hasText("Panels") and hasClickAction()).performTouchInput { click(Offset(centerX, 1f)) }
    composeRule.onNode(hasText("Panels") and hasClickAction()).assertIsSelected()
    openPanel("Files")
    for (label in listOf("All", "Changed", "Read", "Written")) {
      composeRule
        .onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("chat-files-filters")))
        .assertHeightIsAtLeast(48.dp)
        .assertWidthIsAtLeast(48.dp)
    }
  }

  @Test
  fun tabTextIsReadableOnWhatIsPaintedBehindIt() {
    for (family in AppearanceThemeFamily.entries) {
      for (dark in listOf(true, false)) {
        val colors = clawColorsForTheme(dark = dark, family = family, accentArgb = null)
        val unselected = contrastRatio(colors.sheetTabInk(selected = false), colors.sheetTabTrack)
        val selected = contrastRatio(colors.sheetTabInk(selected = true), colors.sheetSelection)
        assertTrue("$family dark=$dark unselected tab is $unselected:1", unselected >= 4.5f)
        assertTrue("$family dark=$dark selected tab is $selected:1", selected >= 4.5f)
      }
    }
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
