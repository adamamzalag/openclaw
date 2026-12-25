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
import ai.openclaw.app.chat.ChatQuestionPrompt
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.gateway.QuestionRecord
import ai.openclaw.app.i18n.NativeStringResources
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Mounts the real Threads screen over a runtime whose roster and questions the test decides. */
abstract class ThreadsScreenTestBase {
  @get:Rule
  val composeRule = createComposeRule()

  /** Answers the roster read with the given rows, which must include the open chat, and waits for exactly those. */
  protected fun rosterPublisher(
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

  /** Leaves one unanswered question waiting in the given thread. */
  protected fun askIn(
    runtime: NodeRuntime,
    sessionKey: String,
  ) {
    val questions = ReflectionHelpers.getField<MutableStateFlow<List<ChatQuestionPrompt>>>(ReflectionHelpers.getField<ChatController>(runtime, "chat"), "_questions")
    val record =
      Json.decodeFromString<QuestionRecord>(
        """{"id":"ask","sessionKey":"$sessionKey","agentId":"main","createdAtMs":1,"expiresAtMs":${Long.MAX_VALUE},"status":"pending",
          "questions":[{"questionId":"branch","header":"Branch","question":"Which branch?","options":[{"label":"Main"},{"label":"Release"}],"isOther":false}]}""",
      )
    composeRule.runOnIdle { questions.value = listOf(ChatQuestionPrompt(record)) }
    composeRule.waitForIdle()
  }

  protected fun withThreads(
    showSidebarButton: Boolean = false,
    onOpenChat: () -> Unit = {},
    fontScale: Float = 1f,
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
          DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
            ClawDesignTheme {
              SessionsScreen(model, showSidebarButton = showSidebarButton, onOpenSidebar = {}, onOpenChat = onOpenChat)
            }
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
