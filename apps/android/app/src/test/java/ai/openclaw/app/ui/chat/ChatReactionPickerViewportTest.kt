package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatPlanStep
import ai.openclaw.app.chat.ChatPlanStepStatus
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatReactionSummary
import ai.openclaw.app.gateway.MessageReactionSummaryIdentitiesItem
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.rememberClawSheetController
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class ChatReactionPickerViewportTest {
  @get:Rule val composeRule = createComposeRule()

  @Test
  @Config(qualifiers = "en-rUS-w640dp-h320dp-land-mdpi")
  fun customReactionActionsRemainReachableInAShortWindowWithLargeText() {
    val actions = showMessage(fontScale = 2f)
    composeRule.onNodeWithContentDescription("Add reaction").performClick()
    composeRule.onNodeWithText("More…").assertIsDisplayed()
    composeRule.onNodeWithText("More…").performTouchInput { click() }
    composeRule.onNode(hasSetTextAction()).performTextReplacement("not an emoji")

    val submit = composeRule.onNode(hasText("Add reaction") and hasClickAction())
    submit.performScrollTo()
    submit.assertIsDisplayed()
    submit.performTouchInput { click() }
    composeRule.onNodeWithText("Reactions are a single emoji.").assertIsDisplayed()
    assertTrue(actions.isEmpty())

    composeRule.onNode(hasSetTextAction()).performTextReplacement("👩🏽‍💻")
    assertEquals(listOf(Triple("saved-reply", "👩🏽‍💻", false)), actions)
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  fun roomyPickerStillTogglesAnExistingReactionAndReturnsFromCustomEntry() {
    val actions = showMessage(fontScale = 1f)
    composeRule.onNodeWithContentDescription("Add reaction").performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithContentDescription("More…").performTouchInput { click() }
    composeRule.onNodeWithText("Back to quick reactions").performTouchInput { click() }
    composeRule.onNodeWithContentDescription("Quick reactions").assertIsDisplayed()
    assertTrue(actions.isEmpty())
    composeRule.onNodeWithText("👍").performTouchInput { click() }
    assertEquals(listOf(Triple("saved-reply", "👍", true)), actions)
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  fun reactionsAndInfoFloatWithoutMovingAnyMessage() {
    val rows = listOf("older" to "assistant", "mine" to "user", "latest" to "assistant")
    composeRule.setContent {
      ClawDesignTheme {
        Column {
          for ((id, role) in rows) Message(id, role, inline = id == "latest", timestampMs = 1_789_776_060_000, metadata = listOf("Model" to "example-model")) { _, _, _ -> }
          Text("Below")
        }
      }
    }
    val timestamps = composeRule.onAllNodes(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

    fun geometry() =
      (rows.map { "${it.first} text" } + "Below").map { composeRule.onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot() } +
        composeRule.onNodeWithContentDescription("Reply").getUnclippedBoundsInRoot()
    val before = geometry()

    for ((id, _) in rows) {
      val text = hasText("$id text")
      val host = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and (text or hasAnyDescendant(text)))
      val react = host.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Add reaction" }
      composeRule.runOnIdle { react.action() }
      composeRule.onNodeWithContentDescription("Quick reactions").assertIsDisplayed()
      assertEquals("Opening reactions on $id moves nothing", before, geometry())
      composeRule.onNodeWithText("🎉").performTouchInput { click() }
      composeRule.onNodeWithContentDescription("Quick reactions").assertDoesNotExist()
      assertEquals("Closing reactions on $id moves nothing", before, geometry())
    }
    val closed = timestamps.fetchSemanticsNodes().size
    assertEquals("Every message offers its info", rows.size, closed)
    for (index in 0 until closed) {
      timestamps[index].performClick()
      composeRule.onNodeWithTag("chat-message-info").assertIsDisplayed()
      assertEquals("Opening info moves nothing", before, geometry())
      composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded")).performClick()
      composeRule.onNodeWithTag("chat-message-info").assertDoesNotExist()
      assertEquals("Closing info moves nothing", before, geometry())
    }
  }

  @Test
  fun overlayStaysClearOfTheEdgesTheStatusBarAndTheKeyboard() {
    val window = IntSize(360, 800)
    val content = IntSize(200, 60)
    val open = ChatOverlayPosition(gap = 4, margin = 8, statusBar = 24, safeBottom = Int.MAX_VALUE)

    fun place(
      anchor: IntRect,
      position: ChatOverlayPosition = open,
      size: IntSize = content,
    ) = position.calculatePosition(anchor, window, LayoutDirection.Ltr, size)
    assertEquals("Above and centered when there is room", IntOffset(80, 336), place(IntRect(170, 400, 190, 448)))
    assertEquals("Below a trigger at the top", IntOffset(80, 92), place(IntRect(170, 40, 190, 88)))
    assertEquals("Inside the left edge", 8, place(IntRect(0, 400, 48, 448)).x)
    assertEquals("Inside the right edge", 152, place(IntRect(312, 400, 360, 448)).x)
    val typing = open.copy(safeBottom = 500)
    assertEquals("Over the keyboard", 432, place(IntRect(170, 60, 190, 480), typing).y)
    val tall = IntSize(200, minOf(700, typing.maxContentHeight))
    for (anchor in listOf(IntRect(170, 40, 190, 88), IntRect(170, 300, 190, 348), IntRect(170, 440, 190, 488))) {
      val top = place(anchor, typing, tall).y
      assertTrue("Tall content stays under the status bar: $top", top >= 24 + 8)
      assertTrue("Tall content ends over the keyboard: ${top + tall.height}", top + tall.height <= 500 - 8)
    }
  }

  @Test
  fun tallMessageInfoScrollsBetweenTheStatusBarAndTheKeyboard() {
    lateinit var host: View
    composeRule.setContent {
      host = LocalView.current
      ClawDesignTheme {
        Column(Modifier.padding(top = 300.dp)) {
          Message("tall", "assistant", timestampMs = 1_789_776_060_000, metadata = List(60) { "Fact $it" to "value" }) { _, _, _ -> }
        }
      }
    }
    composeRule.onNode(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performClick()
    val info = composeRule.onNodeWithTag("chat-message-info")

    fun bounds(): IntRange {
      val node = info.assertIsDisplayed().fetchSemanticsNode()
      val window = (node.root as ViewRootForTest).view.rootView.layoutParams as WindowManager.LayoutParams
      return (window.y + node.boundsInRoot.top.toInt())..(window.y + node.boundsInRoot.bottom.toInt())
    }
    val before = bounds()
    composeRule.runOnIdle {
      val insets =
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
          .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 300))
          .setVisible(WindowInsetsCompat.Type.ime(), true)
          .build()
      ViewCompat.dispatchApplyWindowInsets(host, insets)
    }
    composeRule.waitForIdle()
    val safeTop = 24
    val safeBottom = host.rootView.height - 300
    val after = bounds()
    assertTrue("The info was tall enough to reach the keyboard: $before", before.last > safeBottom)
    assertTrue("Info starts under the status bar: $after", after.first >= safeTop)
    assertTrue("Info ends over the keyboard: $after, keyboard at $safeBottom", after.last <= safeBottom)
    composeRule.onNodeWithText("Fact 59: value").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun overlaysOpenedFromAScrolledTranscriptDoNotShiftIt() {
    lateinit var state: LazyListState
    val reaction = listOf(ChatReactionSummary("👍", 1, listOf(MessageReactionSummaryIdentitiesItem("viewer", "Viewer"))))
    composeRule.setContent {
      state = rememberLazyListState()
      ClawDesignTheme {
        LazyColumn(Modifier.size(360.dp, 640.dp), state = state, reverseLayout = true) {
          items(List(30) { "row$it" }, key = { it }) { id ->
            Message(id, "user", inline = false, timestampMs = 1_789_776_060_000, metadata = listOf("Model" to "example-model"), reactions = reaction) { _, _, _ -> }
          }
        }
      }
    }
    composeRule.runOnIdle { runBlocking { state.scrollToItem(9, 23) } }

    fun geometry() = composeRule.runOnIdle { Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, state.layoutInfo.visibleItemsInfo.map { Triple(it.key, it.offset, it.size) }) }
    val before = geometry()
    assertEquals("The transcript starts away from its latest message", 9 to 23, before.first to before.second)

    fun whole(matcher: SemanticsMatcher): SemanticsNodeInteraction {
      val nodes = composeRule.onAllNodes(matcher)
      val index = nodes.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top >= 200f && it.boundsInRoot.bottom <= 600f && it.boundsInRoot.height >= 40f }
      assertTrue("A whole trigger is in view", index >= 0)
      return nodes[index]
    }
    whole(hasContentDescription("Add reaction") and hasClickAction()).performTouchInput { click() }
    composeRule.onNodeWithContentDescription("Quick reactions").assertIsDisplayed()
    assertEquals("Opening reactions shifts nothing", before, geometry())
    composeRule.onNodeWithText("🎉").performTouchInput { click() }
    composeRule.onNodeWithContentDescription("Quick reactions").assertDoesNotExist()
    assertEquals("Closing reactions shifts nothing", before, geometry())

    whole(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performTouchInput { click() }
    composeRule.onNodeWithTag("chat-message-info").assertIsDisplayed()
    assertEquals("Opening info shifts nothing", before, geometry())
    composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded")).performClick()
    composeRule.onNodeWithTag("chat-message-info").assertDoesNotExist()
    assertEquals("Closing info shifts nothing", before, geometry())
  }

  @Test
  fun refreshAndCloseStayInReachOnALongPlan() {
    var refreshes = 0
    composeRule.setContent {
      ClawDesignTheme {
        val controller = rememberClawSheetController()
        LaunchedEffect(controller) { controller.openWhenReady() }
        val steps = List(60) { ChatPlanStep("Planned item ${it + 1}", if (it == 0) ChatPlanStepStatus.InProgress else ChatPlanStepStatus.Pending) }
        ChatProgressSheet(controller, ChatProgressCard(1, 1_789_776_060_000, null, steps), hasActiveRun = true, paused = false, refresh = null, onRefresh = { refreshes++ })
      }
    }
    val refresh = composeRule.onNode(hasText("Refresh") and hasClickAction())
    val close = composeRule.onNode(hasText("Close") and hasClickAction())
    val before = listOf(refresh, close).map { it.assertIsDisplayed().getUnclippedBoundsInRoot() }
    refresh.performTouchInput { click() }
    assertEquals(1, refreshes)
    composeRule.onNodeWithText("Planned item 60").performScrollTo().assertIsDisplayed()
    assertEquals("Neither moves while the plan scrolls", before, listOf(refresh, close).map { it.assertIsDisplayed().getUnclippedBoundsInRoot() })
    refresh.performTouchInput { click() }
    assertEquals(2, refreshes)
    close.performTouchInput { click() }
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  private fun showMessage(fontScale: Float): MutableList<Triple<String, String, Boolean>> {
    val actions = mutableListOf<Triple<String, String, Boolean>>()
    composeRule.setContent {
      CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        ClawDesignTheme {
          Message(
            id = "saved-reply",
            role = "assistant",
            reactions =
              listOf(
                ChatReactionSummary(
                  "👍",
                  1,
                  listOf(MessageReactionSummaryIdentitiesItem("viewer", "Viewer")),
                ),
              ),
            onReact = { id, emoji, remove -> actions += Triple(id, emoji, remove) },
          )
        }
      }
    }
    return actions
  }

  @Composable
  private fun Message(
    id: String,
    role: String,
    inline: Boolean = true,
    timestampMs: Long? = null,
    metadata: List<Pair<String, String>> = emptyList(),
    reactions: List<ChatReactionSummary> = emptyList(),
    onReact: (String, String, Boolean) -> Unit,
  ) {
    ChatBubble(
      messageId = "local-$id",
      entryId = id,
      role = role,
      live = false,
      content = listOf(ChatMessageContent(text = "$id text")),
      timestampMs = timestampMs,
      metadata = metadata,
      showInlineActions = inline,
      onReplyMessage = {},
      sessionActionsEnabled = false,
      onRewindMessage = {},
      onForkMessage = {},
      speechState = null,
      onToggleListen = { _, _ -> },
      inlineMediaPlaybackBlocked = false,
      inlineWidgetResolverReady = false,
      resolveInlineWidgetResource = { _, _ -> null },
      loadImageArtifact = { null },
      loadMediaArtifact = { _, _, _ -> null },
      reactions = reactions,
      reactionViewerId = "viewer",
      onReact = onReact,
    )
  }
}
