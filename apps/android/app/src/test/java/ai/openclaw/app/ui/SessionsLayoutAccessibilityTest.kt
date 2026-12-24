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
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class SessionsLayoutAccessibilityTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun viewOptionsAnnounceTheCurrentSortAndLayoutAcrossChoicesAndRestoration() =
    withThreads { restoration, _, _ ->
      fun assertOptions(
        selected: List<String>,
        unselected: List<String>,
      ) {
        composeRule
          .onNodeWithContentDescription("View options")
          .performScrollTo()
          .assertHasClickAction()
          .performClick()
        selected.forEach { composeRule.onNodeWithText(it).assertIsDisplayed().assertIsSelected() }
        unselected.forEach { composeRule.onNodeWithText(it).assertIsDisplayed().assertIsNotSelected() }
      }

      fun choose(label: String) {
        composeRule.onNodeWithText(label).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(label).assertDoesNotExist()
      }

      assertOptions(selected = listOf("Layout: Detailed", "Newest first"), unselected = listOf("Layout: Compact", "Oldest first"))
      choose("Layout: Compact")
      restoration.emulateSavedInstanceStateRestore()
      composeRule.waitForIdle()

      // Sorting must not change the layout choice.
      assertOptions(selected = listOf("Layout: Compact", "Newest first"), unselected = listOf("Layout: Detailed", "Oldest first"))
      choose("Oldest first")
      assertOptions(selected = listOf("Layout: Compact", "Oldest first"), unselected = listOf("Layout: Detailed", "Newest first"))
      choose("Layout: Detailed")
      restoration.emulateSavedInstanceStateRestore()
      composeRule.waitForIdle()
      assertOptions(selected = listOf("Layout: Detailed", "Oldest first"), unselected = listOf("Layout: Compact", "Newest first"))
    }

  @Test
  fun threadsMoveToNeedsYouOnlyAfterTheListIsReleased() =
    withThreads { _, model, runtime ->
      val failed = AtomicBoolean()

      fun roster(): String {
        val state = if (failed.get()) """"status":"failed","unread":true""" else """"status":"done""""
        return """{"sessions":[{"key":"agent:main:calm","agentId":"main","label":"Calm chat","updatedAt":2},{"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":1,$state}]}"""
      }
      val controller = ReflectionHelpers.getField<ChatController>(runtime, "chat")
      val original = ReflectionHelpers.getField<suspend (String, String?) -> String>(controller, "requestGateway")
      val request: suspend (String, String?) -> String = { method, params -> if (method == "sessions.list") roster() else original(method, params) }
      ReflectionHelpers.setField(controller, "requestGateway", request)

      fun publish(isFailed: Boolean) {
        failed.set(isFailed)
        composeRule.runOnIdle { model.refreshChatSessions(limit = 200) }
        composeRule.waitUntil {
          composeRule.runOnIdle {
            model.chatSessions.value
              .firstOrNull { it.key == "agent:main:failing" }
              ?.let { (it.status == "failed") == isFailed } == true
          }
        }
      }

      for (release in listOf<TouchInjectionScope.() -> Unit>({ up() }, { cancel() })) {
        publish(isFailed = false)
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        // Empty space in the list, so releasing opens nothing.
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(isFailed = true)
        composeRule.onNodeWithText("Failing chat").assertIsDisplayed()
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        composeRule.onRoot().performTouchInput(release)
        composeRule.onNodeWithText("Needs you").assertIsDisplayed()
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
