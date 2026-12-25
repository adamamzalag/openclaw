package ai.openclaw.app.ui.search

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.assertCompleteText
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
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

  private fun render(
    scale: Float = 1f,
    threads: List<ChatSessionEntry> = listOf(chat, chat.copy(key = "old", label = "Release archive", archived = true)),
    search: suspend (String, Long, String) -> SessionSearchResult = { _, _, _ -> SessionSearchResult() },
  ) {
    ui.setContent {
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
        ClawDesignTheme {
          GlobalSearch(threads, gateway.value, revision.value, true, false, "Ready", search, {}, {}, { key, agent -> opened = key to agent })
        }
      }
    }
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
