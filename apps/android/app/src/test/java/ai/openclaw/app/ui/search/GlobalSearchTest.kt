package ai.openclaw.app.ui.search

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.assertCompleteText
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class GlobalSearchTest {
  @get:Rule val ui = createComposeRule()
  private val gateway = mutableStateOf("A")
  private val revision = mutableStateOf(1L)
  private val chat = ChatSessionEntry("key", 42L, ownerAgentId = "agent", label = "Release notes")
  private var opened: Pair<String, String?>? = null
  private lateinit var view: View

  private fun render(
    scale: Float = 1f,
    threads: List<ChatSessionEntry> = listOf(chat, chat.copy(key = "old", label = "Release archive", archived = true)),
    search: suspend (String, Long, String) -> SessionSearchResult = { _, _, _ -> SessionSearchResult() },
  ) {
    ui.setContent {
      val activity = checkNotNull(LocalActivity.current)
      val localView = LocalView.current
      SideEffect {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        view = localView
      }
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
        ClawDesignTheme {
          GlobalSearch(threads, gateway.value, revision.value, true, false, "Ready", search, {}, {}, { key, agent -> opened = key to agent })
        }
      }
    }
  }

  /** Records what each way out does, in order. The host keeps search mounted until [open] says otherwise. */
  private val events = mutableListOf<String>()
  private val open = mutableStateOf(true)
  private lateinit var dispatcher: OnBackPressedDispatcher

  private fun renderExits(onDismiss: () -> Unit = {}) {
    val keyboard =
      object : SoftwareKeyboardController {
        override fun show() {
          events += "show"
        }

        override fun hide() {
          events += "hide"
        }
      }
    ui.setContent {
      val focus = LocalFocusManager.current
      val recordingFocus =
        remember(focus) {
          object : FocusManager by focus {
            override fun clearFocus(force: Boolean) {
              events += "clear"
              focus.clearFocus(force)
            }
          }
        }
      dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard, LocalFocusManager provides recordingFocus) {
        ClawDesignTheme {
          if (open.value) {
            GlobalSearch(
              sessions = listOf(chat),
              gatewayId = "A",
              revision = 1L,
              connected = true,
              desktopObserveAvailable = false,
              providerSubtitle = "Ready",
              search = { _, _, _ -> SessionSearchResult(listOf(SessionSearchHit(chat.copy(key = "hit", label = "Conversation"), "release message"))) },
              onDismiss = {
                events += "dismiss"
                onDismiss()
              },
              onOpen = { events += "page" },
              onOpenSession = { key, _ -> events += key },
            )
          }
        }
      }
    }
    ui.waitForIdle()
  }

  private fun assertLeaves(
    destination: String,
    leave: () -> Unit,
  ) {
    ui.onNode(hasSetTextAction()).performClick().assertIsFocused()
    ui.runOnIdle { events.clear() }
    leave()
    ui.runOnIdle { assertEquals(listOf("hide", "clear", destination), events) }
    ui.onNode(hasSetTextAction()).assertIsNotFocused()
  }

  @Test
  fun everyWayOutPutsTheKeyboardAwayBeforeLeaving() {
    renderExits()
    assertLeaves("dismiss") { ui.onNodeWithContentDescription("Close search").performClick() }
    assertLeaves("dismiss") { ui.runOnIdle { dispatcher.onBackPressed() } }
    assertLeaves("key") { ui.onNodeWithText("Release notes").performClick() }
    chip("Pages").performScrollTo().performClick()
    assertLeaves("page") { ui.onNodeWithText("Open Chat").performClick() }
    type("release")
    chip("Messages").performScrollTo().performClick()
    ui.mainClock.advanceTimeBy(400)
    assertLeaves("hit") { ui.onNodeWithText("release message").performClick() }
  }

  @Test
  fun aCancelledBackKeepsTheSearchFieldReady() {
    renderExits()
    ui.runOnIdle {
      events.clear()
      dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackProgressed(BackEventCompat(120f, 400f, 0.4f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackCancelled()
    }
    ui.runOnIdle { assertTrue("A cancelled Back must not touch the keyboard: $events", events.isEmpty()) }
    ui.onNode(hasSetTextAction()).assertIsFocused()
  }

  @Test
  fun closingRightAfterOpeningEndsWithTheKeyboardAwayAndReopeningFocusesAgain() {
    open.value = false
    renderExits(onDismiss = { open.value = false })
    ui.mainClock.autoAdvance = false
    repeat(2) {
      ui.runOnUiThread {
        events.clear()
        open.value = true
        Snapshot.sendApplyNotifications()
      }
      repeat(3) { ui.mainClock.advanceTimeByFrame() }
      ui.onNode(hasSetTextAction()).assertIsFocused()
      ui.onNodeWithContentDescription("Close search").performClick()
      ui.mainClock.advanceTimeBy(500)
      ui.onNode(hasSetTextAction()).assertDoesNotExist()
      ui.runOnUiThread {
        assertTrue("Search asks for the keyboard when it opens: $events", events.indexOf("show") in 0 until events.indexOf("hide"))
        assertEquals("Nothing brings the keyboard back: $events", listOf("hide", "clear", "dismiss"), events.takeLast(3))
      }
    }
  }

  @Test
  fun theDockHoldsTheScopesAndAFullSizeFieldBelowTheResults() {
    render()
    val dock = ui.onNodeWithTag("search-dock").fetchSemanticsNode().boundsInRoot
    val results = ui.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
    val field = ui.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
    val close =
      ui
        .onNodeWithContentDescription("Close search")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .boundsInRoot
    assertTrue("Results $results end where the dock $dock starts", results.bottom <= dock.top)
    assertEquals("The dock reaches the screen edges", 360f to 800f, dock.width to dock.bottom)
    assertTrue("Field $field stays inside the dock $dock", field.top > dock.top && field.bottom < dock.bottom && field.height >= 48f)
    assertTrue("Scopes sit above the field", chip("All").fetchSemanticsNode().boundsInRoot.bottom <= field.top)
    assertTrue("Close $close stays beside the field", close.left >= field.right && close.width >= 48f && close.right <= dock.right)
  }

  @Test
  @Config(qualifiers = "en-rUS-w800dp-h360dp-mdpi")
  fun aSideNavigationBarNeverCoversTheResults() {
    render()
    val gutter = 8f

    fun assertResults(
      left: Float,
      right: Float,
    ) {
      val results = ui.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
      val dock = ui.onNodeWithTag("search-dock").fetchSemanticsNode().boundsInRoot
      val row = ui.onNode(hasText("Release notes") and hasClickAction()).fetchSemanticsNode().boundsInRoot
      assertEquals(left + gutter to 800f - right - gutter, results.left to results.right)
      assertEquals(results.left to results.right, row.left to row.right)
      assertEquals("The dock alone clears the bottom", dock.top, results.bottom, 0.5f)
    }
    applyInsets(navigation = Insets.of(0, 0, 48, 0))
    assertResults(left = 0f, right = 48f)
    applyInsets(navigation = Insets.of(48, 0, 0, 0))
    assertResults(left = 48f, right = 0f)
    applyInsets(navigation = Insets.of(0, 0, 48, 0), cutout = Insets.of(30, 0, 0, 0))
    assertResults(left = 30f, right = 48f)
    applyInsets(navigation = Insets.of(0, 0, 48, 0), cutout = Insets.of(0, 0, 30, 0))
    assertResults(left = 0f, right = 48f)
    applyInsets(navigation = Insets.of(0, 0, 0, 24))
    assertResults(left = 0f, right = 0f)
  }

  private fun applyInsets(
    navigation: Insets,
    cutout: Insets = Insets.NONE,
  ) {
    ui.runOnIdle {
      ViewCompat.dispatchApplyWindowInsets(
        view,
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.navigationBars(), navigation)
          .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
          .build(),
      )
    }
    ui.waitForIdle()
  }

  private fun chip(label: String) = ui.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))

  private fun type(value: String) = ui.onNode(hasSetTextAction()).performTextReplacement(value)

  @Test
  fun blankRecentJumpsToChatAndScopesFilterPagesThreadsAndMessages() {
    val calls = mutableListOf<String>()
    render { _, _, query ->
      calls += query
      SessionSearchResult(listOf(SessionSearchHit(chat.copy(key = "result", archived = true, label = "Conversation"), "release message")))
    }
    ui.onNodeWithText("Recent chats").assertIsDisplayed()
    ui.onNodeWithText("Release notes").performClick()
    assertEquals("key" to "agent", opened)
    ui.onNodeWithText("Release archive").assertDoesNotExist()
    chip("Pages").performScrollTo().performClick().assertIsSelected()
    ui.onNodeWithText("Open Chat").assertIsDisplayed()
    ui.onNodeWithText("Recent chats").assertDoesNotExist()
    chip("Threads").performClick()
    type("release")
    ui.onNodeWithText("Archived").assertIsDisplayed()
    ui.onNodeWithText("release message").assertDoesNotExist()
    chip("Messages").performClick()
    type(" a ")
    ui.mainClock.advanceTimeBy(400)
    assertTrue(calls.isEmpty())
    type("ab")
    type(" release ")
    ui.mainClock.advanceTimeBy(400)
    assertEquals(listOf("release"), calls)
    ui.onNodeWithText("Release notes").assertDoesNotExist()
    ui.onNodeWithText("Archived").assertIsDisplayed()
    ui.onNodeWithText("release message").performClick()
    assertEquals("result" to "agent", opened)
    chip("All").performScrollTo().performClick()
    ui.onNodeWithText("Release notes").assertIsDisplayed()
    ui.onNodeWithText("release message").assertIsDisplayed()
  }

  @Test
  fun threadRowsAddASecondLineOnlyForRealInformation() {
    val plain = chat.copy(key = "agent:main:plain", label = "Release plain")
    render(
      threads =
        listOf(
          plain,
          plain.copy(key = "agent:main:filed", label = "Release filed", category = "Work"),
          plain.copy(key = "agent:main:discord:channel:1", label = "Release channel"),
          plain.copy(key = "agent:main:slack:channel:1", label = "Release both", category = "Launch"),
          plain.copy(key = "agent:main:busy", label = "Release busy", category = "Work", status = "running", hasActiveRun = true),
        ),
    ) { _, _, _ -> SessionSearchResult(listOf(SessionSearchHit(plain.copy(key = "agent:main:old", displayName = "Release old", archived = true), "the release shipped"))) }

    fun lines(title: String) =
      ui
        .onNode(hasText(title) and hasClickAction())
        .fetchSemanticsNode()
        .config[SemanticsProperties.Text]
        .map { it.text }

    fun assertRows() {
      assertEquals(listOf("Release plain"), lines("Release plain"))
      assertEquals(listOf("Release filed", "Work"), lines("Release filed"))
      assertEquals(listOf("Release channel", "Discord"), lines("Release channel"))
      assertEquals(listOf("Release both", "Launch · Slack"), lines("Release both"))
      assertEquals(listOf("Release busy", "Assistant working"), lines("Release busy"))
      ui.onNode(hasText("OpenClaw thread", substring = true), useUnmergedTree = true).assertDoesNotExist()
      ui.onNode(hasText("OpenClaw"), useUnmergedTree = true).assertDoesNotExist()
    }
    assertRows()
    chip("Threads").performClick()
    type("release")
    ui.mainClock.advanceTimeBy(400)
    assertRows()
    chip("Messages").performClick()
    ui.mainClock.advanceTimeBy(400)
    assertEquals(listOf("Release old", "the release shipped", "Archived"), lines("Release old"))
    ui.onNode(hasText("OpenClaw thread", substring = true), useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun unsupportedSearchPreservesLocalTitlesAndDoesNotClaimEmptyResults() {
    render { _, _, _ -> SessionSearchResult(unavailable = true) }
    type("Release")
    ui.mainClock.advanceTimeBy(400)
    ui.onNodeWithText("Release notes").assertIsDisplayed()
    ui.onNodeWithText("Message search unavailable").assertIsDisplayed()
    chip("Messages").performClick()
    ui.onNodeWithText("Message search unavailable").assertIsDisplayed()
    ui.onNodeWithText("No results").assertDoesNotExist()
  }

  @Test
  fun staleNonCooperativeRepliesCannotSurviveQueryGatewayOrRevisionChanges() {
    val replies = mutableListOf<CompletableDeferred<Unit>>()
    render { id, epoch, term ->
      val wait = CompletableDeferred<Unit>()
      replies += wait
      withContext(NonCancellable) { wait.await() }
      SessionSearchResult(listOf(SessionSearchHit(chat, "$id-$epoch-$term")))
    }
    type("first")
    ui.mainClock.advanceTimeBy(400)
    type("second")
    ui.mainClock.advanceTimeBy(400)
    ui.runOnIdle { gateway.value = "B" }
    ui.mainClock.advanceTimeBy(400)
    ui.runOnIdle { revision.value++ }
    ui.mainClock.advanceTimeBy(400)
    assertEquals(4, replies.size)
    replies.last().complete(Unit)
    ui.onNodeWithText("B-2-second").assertIsDisplayed()
    replies.reversed().forEach { it.complete(Unit) }
    ui.mainClock.advanceTimeBy(100)
    for (stale in listOf("A-1-first", "A-1-second", "B-1-second")) ui.onNodeWithText(stale).assertDoesNotExist()
    ui.onNodeWithText("B-2-second").assertIsDisplayed()
    ui.runOnIdle { gateway.value = "A" }
    ui.onNodeWithText("B-2-second").assertDoesNotExist()
    type("")
    replies.forEach { it.complete(Unit) }
  }

  @Test
  @Config(qualifiers = "en-rUS-w640dp-h360dp-mdpi")
  fun doubleScaleDockStaysBelowResultsAndRpcFailureKeepsLocalRows() {
    render(2f) { _, _, _ -> error("unsupported") }
    type("Release")
    ui.mainClock.advanceTimeBy(400)
    ui.onNodeWithText("Release notes").assertIsDisplayed()
    val list = ui.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
    val field =
      ui
        .onNode(hasSetTextAction())
        .assertIsDisplayed()
        .assertIsFocused()
        .fetchSemanticsNode()
        .boundsInRoot
    assertTrue(list.height > 0 && list.bottom <= field.top && field.bottom <= 360f)
    for (label in listOf("All", "Threads", "Messages", "Pages")) {
      val chip = chip(label).performScrollTo().assertIsDisplayed()
      assertTrue(chip.fetchSemanticsNode().boundsInRoot.bottom <= field.top)
      ui.onNode(hasText(label) and hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)), useUnmergedTree = true).assertCompleteText(label)
    }
    ui.onNodeWithContentDescription("Close search").assertIsDisplayed()
  }
}
