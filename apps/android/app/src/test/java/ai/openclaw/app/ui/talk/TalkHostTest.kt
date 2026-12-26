package ai.openclaw.app.ui.talk

import ai.openclaw.app.ACTION_RETURN_TO_TALK
import ai.openclaw.app.HomeDestination
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.VoiceCaptureMode
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.ui.ShellScreen
import ai.openclaw.app.voice.TalkChime
import ai.openclaw.app.voice.TalkModeManager
import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class TalkHostTest {
  @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var gateway: NodeRuntimeGatewayTestFixture
  private lateinit var model: MainViewModel
  private var originalRuntime: NodeRuntime? = null
  private val stoppedReads = Semaphore(0)

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    val prefs = SecurePrefs(app, app.getSharedPreferences("talk-host-test", Context.MODE_PRIVATE))
    TalkChime.entries.forEach { prefs.setTalkChimeEnabled(it, false) }
    runtime = NodeRuntime(app, prefs, initialForeground = false, initialReconnectSuppressed = true)
    gateway = NodeRuntimeGatewayTestFixture(runtime)
    originalRuntime = app.peekRuntime()
    bindNodeRuntimeTestFixture(app, runtime)
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    ShadowAudioRecord.setSourceProvider {
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInByteArray(
          buffer: ByteArray,
          offset: Int,
          size: Int,
          blocking: Boolean,
        ): Int {
          check(stoppedReads.tryAcquire(15, TimeUnit.SECONDS))
          return 0
        }
      }
    }
    model = MainViewModel(app, prefs, SavedStateHandle())
    model.setForeground(true)
  }

  @After
  fun tearDown() {
    stoppedReads.release(10)
    ShadowAudioRecord.clearSource()
    bindNodeRuntimeTestFixture(app, originalRuntime)
    runBlocking { gateway.close() }
  }

  @Test
  fun failedCallKeepsItsScreenAndRestartsWithTheVoicePickedMeanwhile() {
    startTalk()
    ui.onNode(hasTestTag("talk-voice-pill") and hasStateDescription("Alloy")).assertIsDisplayed()

    talkEvent(""""type":"error","message":"Provider is busy"""")
    talkEvent(""""type":"close","reason":"error"""")
    awaitUi { !model.talkModeEnabled.value && ui.onAllNodesWithText("Talk stopped").fetchSemanticsNodes().isNotEmpty() }
    ui.onNodeWithText("Talk failed: Provider is busy").assertIsDisplayed()
    ui.onNodeWithText("OK").assertDoesNotExist()
    assertNull("The Talk screen owns this message", model.talkFailureNotice.value)

    stoppedReads.release()
    ui.onNodeWithTag("talk-voice-pill").performClick()
    ui.onNode(hasText("Cedar") and hasAnyAncestor(hasTestTag("talk-voice-picker"))).performClick().assertIsSelected()
    ui.onNodeWithText("Done").performClick()
    ui.waitForIdle()
    ui.onNodeWithText("Try again").performClick()
    awaitUi { creates().size == 2 && model.talkModeListening.value }
    assertEquals(listOf(null, "cedar"), creates().map { it.params["voice"]?.jsonPrimitive?.content })
    ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()
    ui.onNodeWithTag("talk-problem").assertDoesNotExist()

    ui.onNodeWithText("End").performClick()
    awaitUi { !model.talkModeEnabled.value }
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
  }

  @Test
  fun closingAFailedCallReturnsToTheAppWithoutRestartingIt() {
    startTalk()
    talkEvent(""""type":"close","reason":"error"""")
    awaitUi { ui.onAllNodesWithText("Talk stopped").fetchSemanticsNodes().isNotEmpty() }
    ui.onNodeWithText("Close").performClick()
    ui.waitForIdle()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    ui.onNodeWithText("OK").assertDoesNotExist()
    assertFalse(model.talkModeEnabled.value)
    assertEquals(1, creates().size)
  }

  @Test
  fun closingAfterTryAgainCancelsTheQueuedStart() = leavingAfterTryAgainKeepsTalkOff("Close")

  @Test
  fun showingChatAfterTryAgainCancelsTheQueuedStart() = leavingAfterTryAgainKeepsTalkOff("Show chat")

  private fun leavingAfterTryAgainKeepsTalkOff(exit: String) {
    startTalk()
    val retirement = ReflectionHelpers.getField<Lazy<TalkModeManager>>(runtime, "talkMode\$delegate").value.audioRetirement
    talkEvent(""""type":"close","reason":"error"""")
    awaitUi { ui.onAllNodesWithText("Talk stopped").fetchSemanticsNodes().isNotEmpty() }

    // The failed call's blocked microphone read holds audio retirement open.
    ui.onNodeWithText("Try again").performClick()
    ui.waitForIdle()
    assertTrue(retirement.pending)
    assertEquals(VoiceCaptureMode.TalkMode, runtime.voiceCaptureMode.value)
    assertFalse(model.talkModeEnabled.value)

    ui.onNodeWithText(exit).performClick()
    ui.waitForIdle()
    assertTrue("Leaving must not depend on retirement finishing", retirement.pending)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()

    stoppedReads.release(10)
    awaitUi { !retirement.pending }
    val settled = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500)
    while (System.nanoTime() < settled) {
      ShadowLooper.idleMainLooper()
      assertFalse("A dismissed retry must not start Talk", model.talkModeEnabled.value)
      Thread.sleep(10)
    }
    ui.waitForIdle()
    assertFalse(model.talkModeListening.value)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertEquals(1, creates().size)
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
  }

  @Test
  fun failureWhileMinimizedStillUsesTheChatPrompt() {
    startTalk()
    ui.onNodeWithText("Show chat").performClick()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    talkEvent(""""type":"close","reason":"error"""")
    awaitUi { ui.onAllNodesWithText("OK").fetchSemanticsNodes().isNotEmpty() }
    ui.onNodeWithText("Talk failed: Realtime provider closed unexpectedly.").assertIsDisplayed()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
  }

  @Test
  fun callNotificationReopensAMinimizedCall() {
    startTalk()
    ui.onNodeWithText("Show chat").performClick()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()

    repeat(2) {
      tapCallNotification()
      ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()
      ui.onNodeWithText("Show chat").performClick()
      ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    }
    assertTrue(model.talkModeEnabled.value)
  }

  @Test
  fun returningToAMinimizedCallClosesTheCommandPaletteAndHidesTheShellFromTalkBack() {
    val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
    startTalk()
    ui.onNodeWithText("Show chat").performClick()
    ui.runOnIdle { model.requestHomeDestination(HomeDestination.Connect) }
    ui.onNodeWithContentDescription("Search").performClick()
    ui.onNodeWithTag("search-results").assertIsDisplayed()

    tapCallNotification()

    ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()
    ui.onNodeWithTag("search-results").assertDoesNotExist()
    ui.onNode(hasContentDescription("Search") and hasAnyAncestor(hidden)).assertExists()
    ui.onNode(hasTestTag("talk-full-screen") and hasAnyAncestor(hidden)).assertDoesNotExist()

    ui.onNodeWithText("Show chat").performClick()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    ui.onNodeWithTag("search-results").assertDoesNotExist()
    ui.onAllNodes(hidden).assertCountEquals(0)
    assertTrue(model.talkModeEnabled.value)
  }

  @Test
  fun callNotificationReopensAMinimizedCallInARecreatedActivity() {
    val restoration = StateRestorationTester(ui)
    startTalk(restoration::setContent)
    ui.onNodeWithText("Show chat").performClick()
    restoration.emulateSavedInstanceStateRestore()
    ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()

    // ActivityScenario finds its activity by the launch intent, so teardown needs it back.
    val launched = ui.activity.intent
    ui.runOnUiThread { ui.activity.intent = Intent(ACTION_RETURN_TO_TALK) }
    try {
      restoration.emulateSavedInstanceStateRestore()
      ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()

      // The tap counts once: a later recreation keeps the call minimized.
      ui.onNodeWithText("Show chat").performClick()
      restoration.emulateSavedInstanceStateRestore()
      ui.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    } finally {
      ui.runOnUiThread { ui.activity.intent = launched }
    }
  }

  private fun tapCallNotification() {
    ui.runOnUiThread {
      ReflectionHelpers.callInstanceMethod<Unit>(
        ui.activity,
        "onNewIntent",
        ClassParameter.from(Intent::class.java, Intent(ACTION_RETURN_TO_TALK)),
      )
    }
  }

  private fun startTalk(setContent: (@Composable () -> Unit) -> Unit = ui::setContent) {
    gateway.respond = { request ->
      when (request.method) {
        "talk.config" -> """{"config":{"talk":{"realtime":{"provider":"openai","transport":"gateway-relay","model":"gpt-realtime-2.1","voice":"alloy"}}}}"""
        "talk.catalog" -> """{"realtime":{"ready":true,"activeProvider":"openai","providers":[{"id":"openai","label":"OpenAI","configured":true,"voices":["alloy","cedar"]}]}}"""
        "talk.session.create" -> """{"relaySessionId":"call-${creates().size}"}"""
        else -> null
      }
    }
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.config", "talk.catalog", "talk.session.create", "talk.session.appendAudio")) }
    setContent { ShellScreen(model) }
    ui.onNodeWithText("Talk").performClick()
    awaitUi { model.talkModeListening.value && model.talkVoice.value.supported }
    ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()
  }

  private fun creates() = gateway.requests.filter { it.method == "talk.session.create" }

  private fun talkEvent(fields: String) {
    ui.runOnIdle {
      ReflectionHelpers.callInstanceMethod<Unit>(
        runtime,
        "handleGatewayEvent",
        ClassParameter.from(String::class.java, "talk.event"),
        ClassParameter.from(String::class.java, """{"relaySessionId":"call-${creates().size}",$fields}"""),
      )
    }
  }

  private fun awaitUi(condition: () -> Boolean) {
    ui.waitUntil(timeoutMillis = 5_000) {
      ShadowLooper.idleMainLooper()
      condition()
    }
    assertTrue(condition())
  }
}
