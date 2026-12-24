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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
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
  fun layoutAndSortAnnounceTheirChoicesAndStayIndependentAcrossRestoration() =
    withThreads { restoration, model, _ ->
      fun assertLayout(label: String) {
        composeRule
          .onNodeWithContentDescription("Toggle thread layout")
          .performScrollTo()
          .assertHasClickAction()
          .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label))
      }

      fun restore() {
        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
      }

      assertLayout("Layout: Detailed")
      composeRule.onNodeWithContentDescription("Toggle thread layout").performClick()
      restore()
      assertLayout("Layout: Compact")

      // Sorting must not change the layout choice.
      composeRule.onNodeWithText("Sort: Newest first").performClick()
      composeRule.onNodeWithText("Last updated (newest)").assertIsSelected()
      composeRule.onNodeWithText("Oldest first").assertIsNotSelected().performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithText("Last updated (newest)").assertDoesNotExist()
      restore()
      assertLayout("Layout: Compact")
      composeRule.onNodeWithText("Sort: Oldest first").assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Filter and sort, filters applied").assertIsDisplayed()
      composeRule.runOnIdle { assertEquals(SessionViewOptions(newest = false), model.sessionViewOptions.value) }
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

  private fun withThreads(verify: (StateRestorationTester, MainViewModel, NodeRuntime) -> Unit) {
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
            SessionsScreen(model, showSidebarButton = false, onOpenSidebar = {}, onOpenChat = {})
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
