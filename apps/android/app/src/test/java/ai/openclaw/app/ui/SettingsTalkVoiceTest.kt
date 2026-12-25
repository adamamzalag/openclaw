package ai.openclaw.app.ui

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.drainWithMainLooper
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.voice.TalkVoiceState
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h1000dp-mdpi")
class SettingsTalkVoiceTest {
  @get:Rule val ui = createComposeRule()

  @Test
  fun voiceRowShowsTheActiveVoiceAndPicksAnother() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val prefs = SecurePrefs(app, app.getSharedPreferences("talk-voice-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.Live, initialForeground = false, initialReconnectSuppressed = true)
    val gateway = NodeRuntimeGatewayTestFixture(runtime)
    val models = ViewModelStore()
    val mounted = mutableStateOf(true)
    gateway.respond = { request ->
      when (request.method) {
        "talk.catalog" -> """{"realtime":{"ready":true,"activeProvider":"openai","providers":[{"id":"openai","label":"OpenAI","configured":true,"voices":["alloy","cedar"]}]}}"""
        "talk.config" -> """{"config":{"talk":{"realtime":{"provider":"openai","voice":"alloy"}}}}"""
        else -> null
      }
    }
    try {
      runBlocking { gateway.connect(methods = setOf("agents.list", "talk.catalog", "talk.config")) }
      val model = MainViewModel(app, prefs, SavedStateHandle())
      models.put("talk-voice", model)
      ReflectionHelpers.getField<MutableStateFlow<NodeRuntime?>>(model, "runtimeRef").value = runtime
      drainWithMainLooper { withTimeout(5_000) { model.isConnected.first { it } } }
      ui.setContent {
        if (mounted.value) ClawDesignTheme { SettingsDetailScreen(model, SettingsRoute.Voice, onBack = {}) }
      }
      drainWithMainLooper { withTimeout(5_000) { model.talkVoice.first { it.supported } } }
      ui.onNode(hasText("Talk voice") and hasText("Alloy")).performScrollTo().performClick()
      ui.onNode(hasText("Cedar") and hasAnyAncestor(hasTestTag("talk-voice-picker"))).performClick().assertIsSelected()
      ui.onNode(hasText("Done") and hasAnyAncestor(isDialog())).performClick()
      ui.waitForIdle()
      ui.onNode(hasText("Talk voice") and hasText("Cedar")).assertIsDisplayed()
      assertFalse("No call is running, so nothing is changed on the Gateway", gateway.requests.any { it.method.startsWith("talk.voice.") })
    } finally {
      ui.runOnIdle { mounted.value = false }
      try {
        models.clear()
      } finally {
        runBlocking { gateway.close() }
      }
    }
  }

  @Test
  fun voiceRowExplainsWhyNoVoiceCanBePicked() {
    val connected = mutableStateOf(false)
    val state = mutableStateOf(TalkVoiceState())
    var opened = 0
    ui.setContent { ClawDesignTheme { TalkVoiceSettingsRow(state.value, connected.value) { opened++ } } }
    ui.onNodeWithText("Connect to a Gateway to choose a voice.").assertIsDisplayed()
    ui.onNode(hasText("Talk voice")).assertIsNotEnabled()
    ui.runOnIdle {
      connected.value = true
      state.value = TalkVoiceState(loading = true)
    }
    ui.onNodeWithText("Loading voices…").assertIsDisplayed()
    ui.runOnIdle { state.value = TalkVoiceState() }
    ui.onNode(hasText("This Gateway does not offer a choice of voices.") and hasText("Gateway default")).performClick()
    assertEquals(1, opened)
  }
}
