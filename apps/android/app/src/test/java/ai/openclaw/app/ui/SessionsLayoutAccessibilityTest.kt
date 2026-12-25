package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.chat.ChatController
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.i18n.NativeStringResources
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.sessions.SessionViewOptions
import android.content.Context
import android.provider.Settings
import android.view.inspector.WindowInspector
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class SessionsLayoutAccessibilityTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun layoutAndSortLiveInTheFilterSheetAndStayIndependentAcrossRestoration() =
    withThreads { restoration, model, _ ->
      fun restore() {
        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
      }

      composeRule.onNodeWithContentDescription("Filter and sort").performClick()
      composeRule.onNodeWithText("Detailed").assertIsSelected()
      composeRule.onNodeWithText("Compact").performClick().assertIsSelected()
      // Layout is a preference, not a filter: it neither marks the button nor offers a reset.
      composeRule.onNodeWithText("Reset").assertIsNotEnabled()
      restore()
      composeRule.onNodeWithText("Done").assertDoesNotExist()

      composeRule.onNodeWithContentDescription("Filter and sort").performClick()
      composeRule.onNodeWithText("Compact").assertIsSelected()
      composeRule.onNodeWithText("Last updated (newest)").assertIsSelected()
      composeRule
        .onNodeWithText("Oldest first")
        .assertIsNotSelected()
        .performClick()
        .assertIsSelected()
      composeRule.onNodeWithText("Done").performClick()
      restore()

      composeRule.onNodeWithContentDescription("Filter and sort, filters applied").assertIsDisplayed().performClick()
      composeRule.onNodeWithText("Oldest first").assertIsSelected()
      composeRule.onNodeWithText("Compact").assertIsSelected()
      composeRule.runOnIdle { assertEquals(SessionViewOptions(newest = false), model.sessionViewOptions.value) }
    }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h1000dp-mdpi")
  fun threadsOpenOnTheirSectionsWithoutAToolbar() =
    withThreads(showSidebarButton = true) { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2},
          {"key":"agent:main:filed","agentId":"main","label":"Filed chat","updatedAt":3,"category":"Work"},
          {"key":"agent:main:pinned","agentId":"main","label":"Pinned chat","updatedAt":4,"pinned":true},
          {"key":"agent:main:busy","agentId":"main","label":"Busy chat","updatedAt":5,"status":"running","hasActiveRun":true},
          {"key":"agent:main:broken","agentId":"main","label":"Broken chat","updatedAt":6,"status":"failed","unread":true}""",
      )
      val order = listOf("Threads", "Needs you", "Broken chat", "Working", "Busy chat", "Pinned", "Pinned chat", "Work", "Filed chat", "Recent", "Calm chat")
      // "Working" also names the busy row's second line; the heading comes first.
      val tops = order.map { composeRule.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().minOf { node -> node.boundsInRoot.top } }
      assertEquals(tops.sorted(), tops)

      for (gone in listOf("Search threads", "Sort: Newest first", "Layout: Detailed", "Active", "Archived")) composeRule.onNodeWithText(gone).assertDoesNotExist()
      composeRule.onNodeWithTag("threads-search").assertDoesNotExist()
      composeRule.onNodeWithTag("threads-status-filter").assertDoesNotExist()
      for (control in listOf("Show Sidebar", "Search threads", "New folder", "Filter and sort")) {
        val size =
          composeRule
            .onNodeWithContentDescription(control)
            .assertHasClickAction()
            .fetchSemanticsNode()
            .size
        assertTrue("$control target is $size", size.width >= 48 && size.height >= 48)
      }
      // No icon box or blank column before a title.
      for (title in listOf("Broken chat", "Busy chat", "Pinned chat", "Filed chat", "Calm chat")) {
        assertEquals(title, 20f, left(title), 0.5f)
      }
      composeRule.onNodeWithContentDescription("Folder actions: Work").assertHasClickAction()
    }

  @Test
  fun searchOpensFocusedAndClosingItClearsTheQuery() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)("""{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2}""")
      val closings =
        listOf<() -> Unit>(
          { composeRule.onNodeWithContentDescription("Close search").performClick() },
          {
            composeRule.runOnIdle {
              checkNotNull(WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { it.findViewTreeOnBackPressedDispatcherOwner() }).onBackPressedDispatcher.onBackPressed()
            }
          },
        )
      for (close in closings) {
        composeRule.onNodeWithContentDescription("Search threads").performClick()
        composeRule.onNodeWithTag("threads-search").assertIsFocused().performTextInput("zebra")
        composeRule.onNodeWithTag("threads-search").assertTextEquals("zebra")
        composeRule.onNodeWithText("Calm chat").assertDoesNotExist()
        close()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("threads-search").assertDoesNotExist()
        composeRule.onNodeWithText("Calm chat").assertIsDisplayed()
      }
      composeRule.onNodeWithContentDescription("Search threads").performClick()
      composeRule.onNodeWithText("zebra").assertDoesNotExist()
    }

  @Test
  fun aStatusFilterNamesItselfAndOneTapReturnsToActive() =
    withThreads { _, model, _ ->
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Snoozed, newest = false)) }
      composeRule.onNodeWithTag("threads-status-filter").assert(hasText("Snoozed")).performClick()
      composeRule.onNodeWithTag("threads-status-filter").assertDoesNotExist()
      composeRule.runOnIdle { assertEquals(SessionViewOptions(newest = false), model.sessionViewOptions.value) }
    }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
  fun newChatFloatsClearOfTheLastThreadAndOpensAChat() {
    var opened = 0
    withThreads(onOpenChat = { opened++ }) { _, model, runtime ->
      val rows = (1..30).joinToString { """{"key":"agent:main:row-$it","agentId":"main","label":"Row $it","updatedAt":${1_000 - it}}""" }
      rosterPublisher(model, runtime)("""{"key":"agent:main:node-screenshot","agentId":"main","label":"Newest chat","updatedAt":2000},$rows""")
      val list = composeRule.onNode(hasScrollToNodeAction())
      val newChat = composeRule.onNodeWithTag("threads-new-chat").assertIsDisplayed().assert(hasText("New chat"))
      val button = newChat.fetchSemanticsNode().boundsInRoot
      assertTrue("New chat target is $button", button.width >= 48f && button.height >= 48f)

      list.performScrollToNode(hasText("Row 30"))
      list.performTouchInput { repeat(3) { swipeUp() } }
      composeRule.waitForIdle()
      val last = composeRule.onNode(hasText("Row 30") and hasClickAction()).fetchSemanticsNode().boundsInRoot
      assertTrue("The last row ends at ${last.bottom}, New chat starts at ${button.top}", last.bottom <= button.top)
      assertEquals("New chat stays put while the list scrolls", button, newChat.fetchSemanticsNode().boundsInRoot)

      newChat.performClick()
      composeRule.runOnIdle { assertEquals(1, opened) }
    }
  }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
  fun aThreadThatStartsNeedingYouAppearsWithoutScrollingUp() =
    withThreads { _, model, runtime ->
      val rows = (1..30).joinToString { """{"key":"agent:main:row-$it","agentId":"main","label":"Row $it","updatedAt":${1_000 - it}}""" }
      val open = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Newest chat","updatedAt":2000}"""
      val publish = rosterPublisher(model, runtime)
      publish("$open,$rows")
      publish("""$open,$rows,{"key":"agent:main:broken","agentId":"main","label":"Broken chat","updatedAt":1,"status":"failed","unread":true}""")
      composeRule.onNodeWithText("Needs you").assertIsDisplayed()
      composeRule.onNodeWithText("Broken chat").assertIsDisplayed()
    }

  @Test
  fun onlyParentsCarryAChevronAndItFoldsTheirChildren() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Parent chat","updatedAt":9},
          {"key":"agent:main:child","agentId":"main","label":"Child helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot","unread":true},
          {"key":"agent:main:plain","agentId":"main","label":"Plain chat","updatedAt":1}""",
      )
      assertEquals("Only the chevron indents a title", 24f, left("Parent chat") - left("Plain chat"), 0.5f)
      assertEquals("Children line up under their parent's title", left("Parent chat"), left("Child helper"), 0.5f)
      val chevron = composeRule.onNodeWithContentDescription("Collapse child sessions").assertHasClickAction()
      assertTrue(chevron.fetchSemanticsNode().size.let { it.width >= 48 && it.height >= 48 })
      val parent = composeRule.onNode(hasText("Parent chat") and hasClickAction())
      parent.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
      chevron.performClick()
      composeRule.onNodeWithText("Child helper").assertDoesNotExist()
      // The folded parent speaks for the child it hides.
      parent.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread"))
      composeRule.onNodeWithContentDescription("Expand child sessions").performClick()
      composeRule.onNodeWithText("Child helper").assertIsDisplayed()
    }

  @Test
  fun touchedThreadsStayPutUntilTheListIsReleased() =
    withThreads { _, model, runtime ->
      val before =
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":9},
          {"key":"agent:main:first","agentId":"main","label":"First helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:second","agentId":"main","label":"Second helper","updatedAt":7,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":1,"status":"done"}"""
      val after =
        """{"key":"agent:main:urgent","agentId":"main","label":"Urgent chat","updatedAt":30,"status":"failed","unread":true},
          {"key":"agent:main:second","agentId":"main","label":"Second helper","updatedAt":20,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":9},
          {"key":"agent:main:first","agentId":"main","label":"First helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":1,"status":"failed","unread":true}"""
      val publish = rosterPublisher(model, runtime)

      fun top(label: String): Float =
        composeRule
          .onNodeWithText(label)
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .positionInRoot.y
      val labels = listOf("Calm chat", "First helper", "Second helper", "Failing chat")
      for (release in listOf<TouchInjectionScope.() -> Unit>({ up() }, { cancel() })) {
        publish(before)
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        val shown = labels.map(::top)
        assertEquals(shown.sorted(), shown)
        // Empty space in the list, so releasing opens nothing.
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(after)
        assertEquals("Rows must not move under the finger", shown, labels.map(::top))
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        composeRule.onNodeWithText("Urgent chat").assertDoesNotExist()
        composeRule.onRoot().performTouchInput(release)
        val settled = listOf("Needs you", "Urgent chat", "Failing chat", "Calm chat", "Second helper", "First helper").map(::top)
        assertEquals(settled.sorted(), settled)
      }
    }

  @Test
  fun theLastThreadStaysUntilTheListIsReleased() =
    withThreads { _, model, runtime ->
      // The open chat is always on the roster; snoozed, it is never listed here.
      val snoozed = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Open chat","updatedAt":2,"snoozedUntil":${Long.MAX_VALUE / 2}}"""
      val last = """{"key":"agent:main:last","agentId":"main","label":"Last chat","updatedAt":1}"""
      val publish = rosterPublisher(model, runtime)
      for (release in listOf<TouchInjectionScope.() -> Unit>({ up() }, { cancel() })) {
        publish("$snoozed,$last")
        composeRule.onNodeWithText("Open chat").assertDoesNotExist()
        val row = composeRule.onNodeWithText("Last chat").assertIsDisplayed()
        val position = row.fetchSemanticsNode().positionInRoot
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(snoozed)
        assertEquals(position, row.assertIsDisplayed().fetchSemanticsNode().positionInRoot)
        composeRule.onNodeWithText("No threads yet").assertDoesNotExist()
        composeRule.onRoot().performTouchInput(release)
        composeRule.onNodeWithText("No threads yet").assertIsDisplayed()
        row.assertDoesNotExist()
      }
    }

  @Test
  fun heldThreadsDoNotOutliveTheirConnectionOrAgent() =
    withThreads { _, model, runtime ->
      val snoozed = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Open chat","updatedAt":2,"snoozedUntil":${Long.MAX_VALUE / 2}}"""
      val last = """{"key":"agent:main:last","agentId":"main","label":"Last chat","updatedAt":1}"""
      val publish = rosterPublisher(model, runtime)
      val epoch = ReflectionHelpers.getField<MutableStateFlow<Long>>(runtime, "gatewayMethodsEpoch")
      val agent = ReflectionHelpers.getField<MutableStateFlow<String?>>(ReflectionHelpers.getField<ChatController>(runtime, "chat"), "_sessionOwnerAgentId")
      val originalAgent = agent.value
      for (change in listOf<() -> Unit>({ epoch.value += 1 }, { agent.value = "other" })) {
        publish("$snoozed,$last")
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(snoozed)
        composeRule.onNodeWithText("Last chat").assertIsDisplayed()
        // Same Gateway and still touching: only the owner changes.
        composeRule.runOnIdle(change)
        composeRule.onNodeWithText("Last chat").assertDoesNotExist()
        composeRule.onRoot().performTouchInput { up() }
        composeRule.runOnIdle { agent.value = originalAgent }
      }
    }

  @Test
  fun groupingByNoneStaysFlatAndStillHoldsWhileTouched() =
    withThreads { _, model, runtime ->
      val publish = rosterPublisher(model, runtime)
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(folders = false)) }
      publish(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"category":"Work"},
          {"key":"agent:main:other","agentId":"main","label":"Other chat","updatedAt":1,"status":"failed","unread":true}""",
      )

      fun top(label: String): Float =
        composeRule
          .onNodeWithText(label)
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .positionInRoot.y
      composeRule.onNodeWithText("Needs you").assertDoesNotExist()
      composeRule.onNodeWithText("Work").assertDoesNotExist()
      val shown = listOf("Calm chat", "Other chat").map(::top)
      assertEquals(shown.sorted(), shown)
      composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
      publish(
        """{"key":"agent:main:other","agentId":"main","label":"Other chat","updatedAt":9},
          {"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"category":"Work"}""",
      )
      assertEquals(shown, listOf("Calm chat", "Other chat").map(::top))
      composeRule.onRoot().performTouchInput { up() }
      val settled = listOf("Other chat", "Calm chat").map(::top)
      assertEquals(settled.sorted(), settled)
    }

  @Test
  fun aThreadKeyedSearchCoexistsWithTheSearchField() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2},
          {"key":"search","agentId":"main","label":"Oddly keyed chat","updatedAt":1}""",
      )
      composeRule.onNodeWithText("Oddly keyed chat").assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Search threads").performClick()
      composeRule.onNodeWithTag("threads-search").assertIsDisplayed()
      composeRule.onNodeWithText("Oddly keyed chat").assertIsDisplayed()
    }

  /** Answers the roster read with the given rows, which must include the open chat, and waits for exactly those. */
  private fun rosterPublisher(
    model: MainViewModel,
    runtime: NodeRuntime,
  ): (String) -> Unit {
    val controller = ReflectionHelpers.getField<ChatController>(runtime, "chat")
    val original = ReflectionHelpers.getField<suspend (String, String?) -> String>(controller, "requestGateway")
    val rows = AtomicReference("")
    val request: suspend (String, String?) -> String = { method, params -> if (method == "sessions.list") """{"sessions":[${rows.get()}]}""" else original(method, params) }
    ReflectionHelpers.setField(controller, "requestGateway", request)
    return { next ->
      rows.set(next)
      val expected = Regex("\"key\":\"([^\"]+)\"").findAll(next).map { it.groupValues[1] }.toSet()
      composeRule.runOnIdle { model.refreshChatSessions(limit = 200) }
      composeRule.waitUntil {
        composeRule.runOnIdle {
          model.chatSessions.value
            .map { it.key }
            .toSet() == expected
        }
      }
    }
  }

  private fun left(title: String): Float =
    composeRule
      .onNodeWithText(title, useUnmergedTree = true)
      .fetchSemanticsNode()
      .boundsInRoot.left

  private fun withThreads(
    showSidebarButton: Boolean = false,
    onOpenChat: () -> Unit = {},
    verify: (StateRestorationTester, MainViewModel, NodeRuntime) -> Unit,
  ) {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val previousRuntime = app.peekRuntime()
    val previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    val prefs = SecurePrefs(app, app.getSharedPreferences("layout-state-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    val models = ViewModelStore()
    val mounted = mutableStateOf(true)
    NativeStringResources.install(app)
    NativeStringResources.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
    try {
      Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
      bindNodeRuntimeTestFixture(app, runtime)
      val model = MainViewModel(app, prefs, SavedStateHandle())
      models.put("layout-state", model)
      model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
      val restoration = StateRestorationTester(composeRule)
      restoration.setContent {
        if (mounted.value) {
          ClawDesignTheme {
            SessionsScreen(model, showSidebarButton = showSidebarButton, onOpenSidebar = {}, onOpenChat = onOpenChat)
          }
        }
      }
      verify(restoration, model, runtime)
    } finally {
      try {
        composeRule.runOnIdle { mounted.value = false }
      } finally {
        models.clear()
        try {
          closeNodeRuntimeTestFixture(runtime)
        } finally {
          bindNodeRuntimeTestFixture(app, previousRuntime)
          Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
          NativeStringResources.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
          AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
        }
      }
    }
  }
}
