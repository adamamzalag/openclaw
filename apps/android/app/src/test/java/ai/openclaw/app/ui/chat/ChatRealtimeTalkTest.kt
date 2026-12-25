package ai.openclaw.app.ui.chat

import ai.openclaw.app.GatewayTalkSetupReadiness
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.PermissionRequester
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.VoiceCaptureMode
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.requiresSetup
import ai.openclaw.app.ui.ShellScreen
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.voice.TalkChime
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatRealtimeTalkTest {
  @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()
  private lateinit var app: NodeApp
  private lateinit var prefs: SecurePrefs
  private lateinit var runtime: NodeRuntime
  private lateinit var gateway: NodeRuntimeGatewayTestFixture
  private var originalRuntime: NodeRuntime? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    prefs = SecurePrefs(app, app.getSharedPreferences("chat-realtime-talk-test", Context.MODE_PRIVATE))
    // Robolectric's MediaPlayer never completes; chime gating has its own TalkModeManager coverage.
    TalkChime.entries.forEach { prefs.setTalkChimeEnabled(it, false) }
    runtime = NodeRuntime(app, prefs, initialForeground = false, initialReconnectSuppressed = true)
    gateway = NodeRuntimeGatewayTestFixture(runtime)
    originalRuntime = app.peekRuntime()
    bindNodeRuntimeTestFixture(app, runtime)
  }

  @After
  fun tearDown() {
    bindNodeRuntimeTestFixture(app, originalRuntime)
    runBlocking { gateway.close() }
  }

  @Test
  fun talkTapAfterPermanentMicrophoneDenialOffersAndroidSettings() {
    requestMicrophone()
    deliverMicrophoneResult(PackageManager.PERMISSION_DENIED)
    composeRule.waitUntil(timeoutMillis = 5_000) {
      ShadowLooper.idleMainLooper()
      ShadowDialog.getLatestDialog()?.isShowing == true
    }
    val dialog = checkNotNull(ShadowDialog.getLatestDialog())
    val title = checkNotNull(dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle))
    assertEquals("Enable permission in Settings", title.text.toString())
  }

  @Test
  @Config(qualifiers = "en-rUS-w360dp-h800dp-mdpi")
  fun overviewTalkLaunchesCallAndReturnsToTheSameLiveTranscript() {
    val model = MainViewModel(app, prefs, SavedStateHandle())
    model.setForeground(true)
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    val finishRead = CountDownLatch(1)
    ShadowAudioRecord.setSourceProvider {
      object : ShadowAudioRecord.AudioRecordSource {
        private var sent = false

        override fun readInByteArray(
          buffer: ByteArray,
          offset: Int,
          size: Int,
          blocking: Boolean,
        ): Int {
          if (!sent) {
            sent = true
            return size
          }
          check(finishRead.await(15, TimeUnit.SECONDS))
          return 0
        }
      }
    }
    try {
      verifyOverviewRelay(model)
    } finally {
      finishRead.countDown()
      ShadowAudioRecord.clearSource()
    }
  }

  private fun verifyOverviewRelay(model: MainViewModel) {
    val audio = app.getSystemService(AudioManager::class.java)
    val speaker = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()
    val headset = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()
    shadowOf(audio).setAvailableCommunicationDevices(listOf(speaker, headset))
    val release = CompletableDeferred<Unit>()
    gateway.respond = { request ->
      if (request.method == "talk.config") {
        """{"config":{"talk":{"realtime":{"transport":"gateway-relay","model":"gpt-realtime-2.1"}}}}"""
      } else if (request.method == "talk.session.create") {
        release.await()
        """{"relaySessionId":"overview"}"""
      } else {
        null
      }
    }
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.config", "talk.session.create", "talk.session.appendAudio")) }
    composeRule.setContent { ShellScreen(model) }
    composeRule.onNodeWithText("Talk").performClick()
    try {
      composeRule.waitUntil(timeoutMillis = 5_000) {
        ShadowLooper.idleMainLooper()
        gateway.requests.any { it.method == "talk.session.create" } && model.talkConnecting.value
      }
      assertTrue(model.talkAwaitingAgent.value)
      composeRule.onNodeWithText("Connecting").assertIsDisplayed()
      composeRule.onNodeWithText("Thinking").assertDoesNotExist()
    } finally {
      release.complete(Unit)
    }
    composeRule.waitUntil(timeoutMillis = 5_000) {
      ShadowLooper.idleMainLooper()
      !model.talkConnecting.value && model.talkModeListening.value
    }
    val started = model.talkStartedAtMs.value
    composeRule.onNodeWithTag("talk-full-screen").assertIsDisplayed()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      ShadowLooper.idleMainLooper()
      model.talkSpeakerControlAvailable.value
    }
    assertEquals(headset.type, audio.communicationDevice?.type)
    composeRule
      .onNodeWithText("Speaker")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    assertEquals(speaker.type, audio.communicationDevice?.type)
    composeRule.onNodeWithText("Speaker").performClick().assertIsOff()
    assertEquals(headset.type, audio.communicationDevice?.type)
    composeRule.onNodeWithText("Show chat").performClick()

    fun bounds(tag: String) =
      composeRule
        .onNodeWithTag(tag)
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .boundsInRoot
    val pill = bounds("return-to-talk")
    assertTrue(bounds("chat-transcript").bottom >= bounds("chat-composer-surface").bottom)
    assertTrue(bounds("chat-transcript-dock-fade").bottom > pill.bottom)
    assertTrue(pill.bottom <= bounds("chat-composer-surface").top)
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    composeRule.onNodeWithContentDescription("Settings").performClick()
    composeRule.onNodeWithTag("sidebar-open-settings").assertIsDisplayed()
    assertTrue(model.talkModeStatusText.value, model.talkModeEnabled.value)
    composeRule.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    composeRule.onNodeWithTag("return-to-talk").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar-open-settings").performClick()
    composeRule.onNodeWithText("Threads").performClick()
    composeRule.onNodeWithTag("sidebar-open-sessions").assertIsDisplayed()
    composeRule.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    assertTrue(model.talkModeEnabled.value)
    assertEquals(started, model.talkStartedAtMs.value)
    composeRule.onNodeWithTag("return-to-talk").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("talk-full-screen").assertIsDisplayed()
    composeRule.onNodeWithText("End").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) { !model.talkModeEnabled.value && !model.talkSpeakerControlAvailable.value }
    composeRule.onNodeWithTag("talk-full-screen").assertDoesNotExist()
  }

  @Test
  fun talkStartsOnTheOriginalTapAfterALateMicrophoneGrant() {
    gateway.respond = { request ->
      if (request.method == "talk.session.create") """{"relaySessionId":"late-grant"}""" else null
    }
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.session.create", "talk.session.appendAudio")) }
    requestMicrophone()
    composeRule.mainClock.advanceTimeBy(25_000)
    composeRule.runOnUiThread {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(25))
      assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
      shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
      deliverMicrophoneResult(PackageManager.PERMISSION_GRANTED)
    }
    composeRule.waitUntil(timeoutMillis = 5_000) {
      gateway.requests.any { it.method == "talk.session.appendAudio" }
    }
    assertEquals(VoiceCaptureMode.TalkMode, runtime.voiceCaptureMode.value)
  }

  @Test
  fun microphoneGrantAfterOwnerSwitchDoesNotStartTalk() {
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.session.create", "talk.session.appendAudio")) }
    runtime.switchChatSession("custom", "scout")
    requestMicrophone()
    composeRule.runOnUiThread {
      runtime.switchChatSession("custom", "writer")
      shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
      deliverMicrophoneResult(PackageManager.PERMISSION_GRANTED)
    }
    composeRule.waitForIdle()
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertFalse(gateway.requests.any { it.method == "talk.session.create" })
  }

  @Test
  fun microphoneGrantAfterGatewaySwitchDoesNotStartTalk() {
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.session.create", "talk.session.appendAudio")) }
    runtime.switchChatSession("custom", "scout")
    requestMicrophone()
    runBlocking {
      gateway.connect(methods = setOf("agents.list", "talk.session.create", "talk.session.appendAudio"), endpoint = gateway.addGateway())
    }
    composeRule.runOnUiThread {
      runtime.switchChatSession("custom", "scout")
      shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
      deliverMicrophoneResult(PackageManager.PERMISSION_GRANTED)
    }
    composeRule.waitForIdle()
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertFalse(gateway.requests.any { it.method == "talk.session.create" })
  }

  @Test
  fun legacyGlobalExplainsHowToStartTalkWithoutSending() {
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.session.create", "talk.session.appendAudio")) }
    runtime.switchChatSession("global", "scout")
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    runtime.setTalkModeEnabled(true)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertFalse(gateway.requests.any { it.method == "talk.session.create" || it.method == "chat.send" })
    assertEquals("Select an agent conversation to start Talk.", runtime.talkFailureNotice.value?.text)
  }

  @Test
  fun canceledMicrophonePromptLeavesTalkOffWithoutOfferingSettings() {
    requestMicrophone()
    deliverMicrophoneResult(null)
    composeRule.waitForIdle()
    ShadowLooper.idleMainLooper()
    assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
  }

  @Test
  fun liveCallReadsLegacySpeakerPreferenceAndCurrentTalkMuteWithoutFlowStartup() {
    val plain = app.getSharedPreferences("openclaw.node", Context.MODE_PRIVATE)
    plain.edit().putBoolean("voice.speakerEnabled", false).commit()
    runBlocking { gateway.close() }
    prefs = SecurePrefs(app, app.getSharedPreferences("live-call-restored-preferences", Context.MODE_PRIVATE))
    runtime = NodeRuntime(app, prefs, initialForeground = false, initialReconnectSuppressed = true)
    gateway = NodeRuntimeGatewayTestFixture(runtime)
    bindNodeRuntimeTestFixture(app, runtime)
    runtime.setTalkMicrophoneMuted(true)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    val initial = model.currentTalkAudioState()
    assertTrue(initial.microphoneMuted)
    assertFalse(initial.playbackEnabled)
    assertFalse(plain.getBoolean("voice.speakerEnabled", true))

    val restored = SecurePrefs(app, app.getSharedPreferences("live-call-reopened-preferences", Context.MODE_PRIVATE))
    assertFalse(restored.speakerEnabled.value)
    val reopened = MainViewModel(app, prefs, SavedStateHandle())
    assertEquals(initial, reopened.currentTalkAudioState())
    reopened.setTalkMicrophoneMuted(false)
    assertFalse(runtime.talkMicrophoneMuted.value)
    assertFalse(reopened.currentTalkAudioState().playbackEnabled)
    model.setSpeakerEnabled(true)
    assertTrue(model.currentTalkAudioState().playbackEnabled)
    assertFalse(model.currentTalkAudioState().microphoneMuted)
    assertTrue(plain.getBoolean("voice.speakerEnabled", false))
  }

  @Test
  @Config(sdk = [31], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
  fun overviewStartsWebRtcInsteadOfRelayWhenConfigured() {
    showTalkChat(overview = true)
    composeRule.onNodeWithText("Talk").performClick()
    composeRule.onNodeWithContentDescription("End conversation").assertIsDisplayed()
    composeRule.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    assertFalse(gateway.requests.any { it.method == "talk.session.create" })
    composeRule.onNodeWithContentDescription("End conversation").performClick()
  }

  @Test
  @Config(sdk = [31], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
  fun overviewShowsSetupInsteadOfOpeningConfiguredWebRtcCallWhenProviderIsMissing() {
    showTalkChat(overview = true, catalog = """{"realtime":{"ready":false,"providers":[]}}""")
    assertTrue(runtime.talkSetupReadiness.value.launch.requiresSetup)
    composeRule.onNodeWithText("Talk").performClick()
    composeRule.onNodeWithText("No Realtime Talk provider is configured on the Gateway").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("End conversation").assertDoesNotExist()
    composeRule.onNodeWithTag("talk-full-screen").assertDoesNotExist()
    assertFalse(gateway.requests.any { it.method == "talk.client.create" || it.method == "talk.session.create" })
  }

  private fun showTalkChat(
    overview: Boolean = false,
    catalog: String? = null,
  ) {
    val model = MainViewModel(app, prefs, SavedStateHandle())
    model.setForeground(true)
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    gateway.respond = { request ->
      when (request.method) {
        "talk.config" -> """{"config":{"talk":{"realtime":{"provider":"openai","model":"gpt-live-1.2","transport":"webrtc"}},"clientHints":{"realtime":{"gatewayRelaySupported":true}}}}"""
        "talk.catalog" -> catalog
        else -> null
      }
    }
    runBlocking {
      gateway.connect(methods = setOf("agents.list", "talk.config", "talk.catalog", "talk.client.create", "question.list"))
      model.setVoiceScreenActive(true)
      withTimeout(5_000) { runtime.talkSetupReadiness.first { it.webRtcCallConfigured == true } }
    }
    if (overview) {
      composeRule.setContent { ShellScreen(model) }
      return
    }
    composeRule.setContent {
      ClawDesignTheme {
        ChatScreen(
          viewModel = model,
          talkActive = false,
          showSidebarButton = true,
          onOpenSidebar = {},
          onToggleTalk = {},
          onOpenDashboard = {},
          onOpenGatewaySettings = {},
        )
      }
    }
  }

  private fun requestDesktopStep() {
    composeRule.runOnIdle {
      val pending =
        """{
         "id":"desktop-during-call","sessionKey":"${runtime.chat.sessionKey.value}","agentId":"main",
         "runId":"original-run","createdAtMs":1,"expiresAtMs":9223372036854775807,"status":"pending",
         "questions":[{"questionId":"required_action","header":"Manual step","question":"Confirm the step.",
         "desktop":{"source":{"kind":"environment","environmentId":"desktop-proof"}},
         "options":[{"label":"Ready to recheck"},{"label":"Stop this task"}],"isOther":false}]
        }"""
      gateway.respond = { if (it.method == "question.list") """{"questions":[$pending]}""" else null }
      runtime.chat.handleGatewayEvent("question.requested", pending)
    }
  }

  private fun duringTalkStartup(action: () -> Unit) {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val respond = gateway.respond
    gateway.respond = { request ->
      if (request.method == "talk.config") {
        entered.complete(Unit)
        release.await()
        """{"config":{"talk":{"realtime":{"transport":"gateway-relay"}}}}"""
      } else {
        respond(request)
      }
    }
    ReflectionHelpers.getField<MutableStateFlow<GatewayTalkSetupReadiness>>(runtime, "_talkSetupReadiness").value =
      GatewayTalkSetupReadiness.unverified()
    try {
      composeRule.onNodeWithContentDescription("Start Talk").performClick()
      composeRule.waitUntil(timeoutMillis = 5_000) { entered.isCompleted }
      action()
      composeRule.onAllNodes(isDialog()).assertCountEquals(0)
    } finally {
      release.complete(Unit)
    }
    composeRule.waitUntil(timeoutMillis = 5_000) { runtime.talkSetupReadiness.value.webRtcCallConfigured == false }
    composeRule.waitForIdle()
  }

  private fun desktopCommand(open: Boolean) {
    composeRule.runOnIdle {
      ReflectionHelpers.callInstanceMethod<Unit>(
        runtime,
        "handleGatewayEvent",
        ClassParameter.from(String::class.java, "ui.command"),
        ClassParameter.from(
          String::class.java,
          """{"agentId":"main","sessionKey":"${runtime.chat.sessionKey.value}","command":{"kind":"panel","panel":"desktop","open":$open,"environmentId":"desktop-proof"}}""",
        ),
      )
    }
  }

  @Test
  @Config(sdk = [31])
  fun desktopCommandDuringTalkStartupHonorsHideAndForegroundChanges() {
    showTalkChat()
    duringTalkStartup {
      desktopCommand(true)
      desktopCommand(false)
    }
    composeRule.onAllNodes(isDialog()).assertCountEquals(0)
    duringTalkStartup {
      desktopCommand(true)
      composeRule.mainClock.autoAdvance = false
      try {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
      } finally {
        composeRule.mainClock.autoAdvance = true
      }
    }
    composeRule.onAllNodes(isDialog()).assertCountEquals(0)
    duringTalkStartup {
      desktopCommand(true)
      composeRule.runOnIdle { runtime.switchChatSession("another-session", "main") }
    }
    composeRule.onAllNodes(isDialog()).assertCountEquals(0)
    duringTalkStartup { desktopCommand(true) }
    composeRule.onNode(hasText("Desktop") and hasAnyAncestor(isDialog())).assertExists()
  }

  @Test
  @Config(sdk = [31])
  fun dismissedDesktopReopensAfterTalkStartupOnExplicitTap() {
    showTalkChat()
    requestDesktopStep()
    composeRule.onNode(hasContentDescription("Back") and hasAnyAncestor(isDialog())).performClick()

    fun attachedWindows() = composeRule.runOnIdle { WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow } }
    val chatWindows = attachedWindows()
    duringTalkStartup {
      composeRule
        .onNode(hasText("Open desktop"))
        .performScrollTo()
        .assertIsDisplayed()
        .assertIsEnabled()
        .performClick()
      composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
    }
    assertEquals(chatWindows, attachedWindows())
    composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    composeRule.onAllNodes(isDialog()).assertCountEquals(1)
    composeRule.onNode(hasText("Ready to recheck") and hasAnyAncestor(isDialog())).assertExists()
    assertFalse(gateway.requests.any { it.method == "question.resolve" })
  }

  @Test
  @Config(sdk = [31])
  fun pendingDesktopWaitsForLiveCameraDismissal() {
    showTalkChat()
    composeRule.onNodeWithContentDescription("Start Talk").performClick()
    composeRule.onNodeWithContentDescription("End conversation").assertExists()
    requestDesktopStep()
    composeRule.onAllNodes(isDialog()).assertCountEquals(1)
    composeRule.onNodeWithContentDescription("End conversation").performClick()
    composeRule.onNode(hasText("Ready to recheck") and hasAnyAncestor(isDialog())).assertExists()
    assertFalse(gateway.requests.any { it.method == "question.resolve" })
  }

  @Test
  fun liveCallRecreationKeepsTheSharedMicrophoneMuteAndObservesOwnerChanges() {
    runtime.setTalkMicrophoneMuted(true)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    val target = runtime.chat.selectedTalkTarget()
    val visible = mutableStateOf(true)
    composeRule.setContent {
      if (visible.value) LiveCameraDialog(model, target, onDismiss = { visible.value = false })
    }
    composeRule.onNodeWithContentDescription("Unmute microphone").assertExists()
    composeRule.runOnIdle { visible.value = false }
    composeRule.waitForIdle()
    assertTrue(runtime.talkMicrophoneMuted.value)
    composeRule.runOnIdle { visible.value = true }
    composeRule.onNodeWithContentDescription("Unmute microphone").assertExists()
    composeRule.runOnIdle { model.setTalkMicrophoneMuted(false) }
    composeRule.onNodeWithContentDescription("Mute microphone").assertExists()
    composeRule.runOnIdle { model.setTalkMicrophoneMuted(true) }
    composeRule.onNodeWithContentDescription("Unmute microphone").assertExists()
  }

  @Test
  fun liveMicrophonePermanentDenialOffersSettingsWithoutStartingCapture() {
    val outcomes = mutableListOf<String>()
    requestLivePermission(Manifest.permission.RECORD_AUDIO, outcomes)
    deliverPermissionResult(Manifest.permission.RECORD_AUDIO, PackageManager.PERMISSION_DENIED)
    assertLivePermissionSettings()
    assertEquals(listOf("denied"), outcomes)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
  }

  @Test
  fun liveCameraPermanentDenialOffersSettingsWithoutStartingCapture() {
    val outcomes = mutableListOf<String>()
    requestLivePermission(Manifest.permission.CAMERA, outcomes)
    deliverPermissionResult(Manifest.permission.CAMERA, PackageManager.PERMISSION_DENIED)
    assertLivePermissionSettings()
    assertEquals(listOf("denied"), outcomes)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
  }

  @Test
  fun liveMicrophoneCancellationSettlesWithoutSettingsOrCapture() {
    val outcomes = mutableListOf<String>()
    requestLivePermission(Manifest.permission.RECORD_AUDIO, outcomes)
    deliverPermissionResult(Manifest.permission.RECORD_AUDIO, null)
    composeRule.waitForIdle()
    ShadowLooper.idleMainLooper()
    assertEquals(listOf("canceled"), outcomes)
    assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
  }

  @Test
  fun liveCameraCancellationCanBeRetriedAndGranted() {
    val outcomes = mutableListOf<String>()
    val request = requestLivePermission(Manifest.permission.CAMERA, outcomes)
    deliverPermissionResult(Manifest.permission.CAMERA, null)
    composeRule.waitForIdle()
    assertEquals(listOf("canceled"), outcomes)
    assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
    composeRule.runOnIdle { request() }
    deliverPermissionResult(Manifest.permission.CAMERA, PackageManager.PERMISSION_GRANTED)
    composeRule.waitForIdle()
    assertEquals(listOf("canceled", "granted"), outcomes)
  }

  private fun requestLivePermission(
    permission: String,
    outcomes: MutableList<String>,
  ): () -> Unit {
    shadowOf(app).denyPermissions(permission)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    model.setVoiceScreenActive(true)
    val requester = PermissionRequester(app)
    composeRule.runOnUiThread {
      requester.attach(composeRule.activity)
      requester.activate(composeRule.activity)
      model.attachRuntimeUi(composeRule.activity, requester)
    }
    var request: () -> Unit = {}
    composeRule.setContent {
      request =
        rememberLiveCallPermissionLauncher(
          model,
          permission,
          onGranted = { outcomes.add("granted") },
          onDenied = { outcomes.add("denied") },
          onCanceled = { outcomes.add("canceled") },
        )
    }
    composeRule.runOnIdle { request() }
    return { request() }
  }

  private fun assertLivePermissionSettings() {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      ShadowLooper.idleMainLooper()
      ShadowDialog.getLatestDialog()?.isShowing == true
    }
    val dialog = checkNotNull(ShadowDialog.getLatestDialog())
    val title = checkNotNull(dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle))
    assertEquals("Enable permission in Settings", title.text.toString())
  }

  private fun requestMicrophone() {
    val activity = composeRule.activity
    shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    model.setVoiceScreenActive(true)
    val requester = PermissionRequester(app)
    composeRule.runOnUiThread {
      requester.attach(activity)
      requester.activate(activity)
      model.attachRuntimeUi(activity, requester)
    }
    var startTalk: () -> Unit = {}
    composeRule.setContent { startTalk = rememberChatRealtimeTalkLauncher(model) }
    composeRule.runOnIdle { startTalk() }
  }

  private fun deliverMicrophoneResult(grant: Int?) = deliverPermissionResult(Manifest.permission.RECORD_AUDIO, grant)

  private fun deliverPermissionResult(
    permission: String,
    grant: Int?,
  ) {
    val activity = shadowOf(composeRule.activity)
    val requested = checkNotNull(activity.lastRequestedPermission)
    assertEquals(listOf(permission), requested.requestedPermissions.toList())
    activity.internalCallDispatchActivityResult(
      "@android:requestPermissions:",
      requested.requestCode,
      if (grant == null) Activity.RESULT_CANCELED else Activity.RESULT_OK,
      Intent()
        .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES", if (grant == null) emptyArray<String>() else arrayOf(permission))
        .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS", if (grant == null) intArrayOf() else intArrayOf(grant)),
    )
  }
}
