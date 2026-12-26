package ai.openclaw.app

import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.node.InvokeDispatcher
import ai.openclaw.app.protocol.OpenClawTalkCommand
import ai.openclaw.app.voice.TalkChime
import ai.openclaw.app.voice.TalkModeManager
import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowService
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35, 36], shadows = [TalkBackgroundCallTest.MicrophoneTypeShadow::class])
class TalkBackgroundCallTest {
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var gateway: NodeRuntimeGatewayTestFixture
  private lateinit var service: ServiceController<NodeForegroundService>
  private var originalRuntime: NodeRuntime? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    val prefs = SecurePrefs(app, app.getSharedPreferences("talk-background-test", Context.MODE_PRIVATE))
    TalkChime.entries.forEach { prefs.setTalkChimeEnabled(it, false) }
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    ShadowAudioRecord.setSourceProvider {
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInByteArray(
          buffer: ByteArray,
          offset: Int,
          size: Int,
          blocking: Boolean,
        ): Int {
          Thread.sleep(5)
          return 0
        }
      }
    }
    runtime = NodeRuntime(app, prefs, initialReconnectSuppressed = true)
    gateway = NodeRuntimeGatewayTestFixture(runtime)
    originalRuntime = app.peekRuntime()
    bindNodeRuntimeTestFixture(app, runtime)
    NodeForegroundService.resume(app, startNow = false)
    service = Robolectric.buildService(NodeForegroundService::class.java).create()
    service.get().onStartCommand(null, 0, 1)
  }

  @After
  fun tearDown() {
    service.destroy()
    runBlocking { gateway.close() }
    bindNodeRuntimeTestFixture(app, originalRuntime)
    ShadowAudioRecord.clearSource()
  }

  @Test
  fun lockedPhoneKeepsTheCallAndItsNotificationControlsIt() {
    startTalk()
    val audio = app.getSystemService(AudioManager::class.java)
    assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)

    runtime.setForeground(false)

    awaitNotification("Talk · Listening")
    assertCallHeld()
    assertTrue(runtime.talkModeListening.value)
    assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
    assertNull(shadowOf(audio).lastAbandonedAudioFocusRequest)
    val listening = notification()
    assertEquals(listOf("Mute", "End"), listening.actions.map { it.title.toString() })
    assertTrue(listening.flags and Notification.FLAG_ONGOING_EVENT != 0)
    assertEquals(Notification.VISIBILITY_PUBLIC, listening.visibility)
    val open = shadowOf(listening.contentIntent).savedIntent
    assertEquals(MainActivity::class.java.name, open.component?.className)
    assertEquals(ACTION_RETURN_TO_TALK, open.action)

    listening.tap("Mute")
    awaitNotification("Talk · Muted")
    listening.tap("Mute")
    assertTrue("A repeated tap must not unmute", runtime.talkMicrophoneMuted.value)
    assertCallHeld()

    notification().tap("Unmute")
    awaitNotification("Talk · Listening")
    assertFalse(runtime.talkMicrophoneMuted.value)

    notification().tap("End")
    awaitCallReleased()
    assertEquals(AudioManager.MODE_NORMAL, audio.mode)
    assertNotNull(shadowOf(audio).lastAbandonedAudioFocusRequest)
    await { gateway.requests.any { it.method == "talk.session.close" } }

    runtime.setForeground(true)
    runtime.setMicEnabled(true)
    listening.tap("End")
    assertEquals("A stale End must not stop another capture", VoiceCaptureMode.ManualMic, runtime.voiceCaptureMode.value)
  }

  @Test
  fun controlsOfAnEndedCallNeverReachTheNextCall() {
    startTalk()
    val firstRelay = callControls()
    endCall()

    resumeTalk()
    assertControlsIgnored(firstRelay)
    assertCallHeld()
    val secondRelay = callControls()
    assertFalse(
      "Android must not merge the controls of two calls",
      shadowOf(
        firstRelay
          .last()
          .actions
          .last()
          .actionIntent,
      ).savedIntent.filterEquals(
        shadowOf(
          secondRelay
            .last()
            .actions
            .last()
            .actionIntent,
        ).savedIntent,
      ),
    )
    endCall()

    startWebRtcCall()
    assertControlsIgnored(firstRelay + secondRelay)
    assertTrue(checkNotNull(runtime.webRtcTalkCall.value).session.isCurrent())
    val webRtc = callControls()
    endCall()

    startWebRtcCall()
    assertControlsIgnored(webRtc)
    assertTrue(checkNotNull(runtime.webRtcTalkCall.value).session.isCurrent())
    endCall()

    resumeTalk()
    assertControlsIgnored(webRtc)
    assertCallHeld()
  }

  @Test
  fun aCallThatFailsInTheBackgroundReleasesTheMicrophone() {
    startTalk()
    runtime.setForeground(false)
    awaitNotification("Talk · Listening")

    closeRelay()

    awaitCallReleased()
    assertNotNull(runtime.talkFailureNotice.value)
  }

  @Test
  fun backgroundingCancelsPushToTalkAndReturnsTheMicrophoneToTheCall() {
    startTalk()
    // Interrupting a reply keeps the same relay, and with it the call's original owner.
    talkEvent(""""type":"responseStarted","turnId":"turn-1"""")
    startPushToTalk()

    runtime.setForeground(false)

    await { talkMode().activePushToTalkCaptureId == null && runtime.talkModeListening.value }
    awaitNotification("Talk · Listening")
    assertCallHeld()
    assertTrue(gateway.requests.none { it.method == "chat.send" })
    assertEquals(1, gateway.requests.count { it.method == "talk.session.create" })

    // The push-to-talk turn must not leave the call without an owner for its later failure.
    closeRelay()
    awaitCallReleased()
  }

  @Test
  fun cancellingPushToTalkAfterItsRelayClosedReleasesTheCall() = assertPushToTalkReleasesAClosedCall(OpenClawTalkCommand.PttCancel)

  @Test
  fun finishingPushToTalkAfterItsRelayClosedReleasesTheCall() = assertPushToTalkReleasesAClosedCall(OpenClawTalkCommand.PttStop)

  private fun assertPushToTalkReleasesAClosedCall(command: OpenClawTalkCommand) {
    startTalk()
    // Interrupting a reply keeps the relay open, so its close reaches the paused call.
    talkEvent(""""type":"responseStarted","turnId":"turn-1"""")
    startPushToTalk()

    closeRelay()

    assertNotNull("The relay must close first", talkMode().activePushToTalkCaptureId)
    assertFalse(runtime.talkModeEnabled.value)
    assertEquals(VoiceCaptureMode.TalkMode, runtime.voiceCaptureMode.value)

    val finished = CoroutineScope(Dispatchers.Default).async { invoke(command) }
    await {
      // The recognizer never answers here, so let its release grace period pass.
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
      finished.isCompleted
    }
    assertNull(runBlocking { finished.await() }.error)

    awaitCallReleased()
    await { !runtime.hasActiveGatewaySwitchAudio() }
  }

  @Test
  fun mutingPushToTalkBeforeItsRelayClosesReleasesTheCall() {
    startTalk()
    talkEvent(""""type":"responseStarted","turnId":"turn-1"""")
    startPushToTalk()
    runtime.setTalkMicrophoneMuted(true)

    closeRelay()

    assertNotNull("The relay must close first", talkMode().activePushToTalkCaptureId)
    await {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
      talkMode().activePushToTalkCaptureId == null
    }
    awaitCallReleased()
  }

  @Test
  fun mutingPushToTalkAfterItsRelayClosedReleasesTheCall() {
    startTalk()
    talkEvent(""""type":"responseStarted","turnId":"turn-1"""")
    startPushToTalk()
    val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    closeRelay()
    deliverServiceIntents()

    assertNotNull("The relay must close first", talkMode().activePushToTalkCaptureId)
    assertFalse(runtime.talkModeEnabled.value)
    assertFalse(recognizer.isDestroyed)
    assertEquals(VoiceCaptureMode.TalkMode, runtime.voiceCaptureMode.value)
    assertTrue(service.get().hasMicrophoneType())
    assertTrue(checkNotNull(callWakeLock()).isHeld)

    notification().tap("Mute")

    assertTrue(runtime.talkMicrophoneMuted.value)
    assertTrue("Mute must stop the recognizer at once", recognizer.isDestroyed)
    await { talkMode().activePushToTalkCaptureId == null }
    awaitCallReleased()
    await { !runtime.hasActiveGatewaySwitchAudio() }
  }

  @Test
  fun losingTheGatewaySocketEndsAMutedNativeCall() = assertSocketLossEndsOnlyItsOwnCall(::startNativeTalk)

  @Test
  fun losingTheGatewaySocketEndsAMutedRelayCall() = assertSocketLossEndsOnlyItsOwnCall(::startTalk)

  private fun assertSocketLossEndsOnlyItsOwnCall(start: () -> Unit) {
    start()
    runtime.setTalkMicrophoneMuted(true)
    awaitNotification("Talk · Muted")
    runtime.setForeground(false)
    assertCallHeld()

    dropSocket()

    awaitCallReleased()
    assertNotNull("The user must learn why the call ended", runtime.talkFailureNotice.value)

    await { runtime.gatewayConnectionDisplay.value.isConnected }
    runtime.setForeground(true)
    runtime.setTalkModeEnabled(true)
    await { runtime.talkModeEnabled.value }
    awaitNotification("Talk · Muted")
    val session = ReflectionHelpers.getField<GatewaySession>(runtime, "operatorSession")
    ReflectionHelpers.getField<(String) -> Unit>(session, "onDisconnected")("The first socket closed late")
    repeat(40) {
      deliverServiceIntents()
      Thread.sleep(5)
    }
    assertCallHeld()

    dropSocket()
    awaitCallReleased()
  }

  @Test
  fun aHiddenAppCannotStartManualDictation() {
    startTalk()
    runtime.setForeground(false)
    runtime.setMicEnabled(true)
    assertCallHeld()
    assertFalse(runtime.prefs.voiceMicEnabled.value)

    notification().tap("End")
    awaitCallReleased()
    runtime.setMicEnabled(true)
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)

    runtime.setForeground(true)
    runtime.setMicEnabled(true)
    assertEquals(VoiceCaptureMode.ManualMic, runtime.voiceCaptureMode.value)
    await { dictationSessions() == 1 }
  }

  @Test
  fun dictationWaitingForTheMicrophoneNeverOpensItAfterTheAppHides() {
    startTalk()
    runtime.setMicEnabled(true)
    assertFalse("Talk still owns the microphone", runtime.micEnabled.value)

    runtime.setForeground(false)

    await { !runtime.hasActiveGatewaySwitchAudio() }
    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertFalse(runtime.micEnabled.value)
    assertEquals(0, dictationSessions())
  }

  private fun dictationSessions() =
    gateway.requests.count {
      it.method == "talk.session.create" &&
        it.params["mode"]
          ?.jsonPrimitive
          ?.content == "transcription"
    }

  @Test
  fun backgroundingStillStopsManualDictation() {
    runtime.setMicEnabled(true)
    assertEquals(VoiceCaptureMode.ManualMic, runtime.voiceCaptureMode.value)

    runtime.setForeground(false)

    assertEquals(VoiceCaptureMode.Off, runtime.voiceCaptureMode.value)
    assertFalse(runtime.micEnabled.value)
  }

  @Test
  fun refusedMicrophoneTypeKeepsTheServiceAndRetriesInTheForeground() {
    val access = Shadow.extract<MicrophoneTypeShadow>(service.get())
    access.refuseMicrophone = true
    startTalk()
    runtime.setForeground(false)
    awaitNotification("Talk · Listening")
    assertFalse(service.get().hasMicrophoneType())

    access.refuseMicrophone = false
    runtime.setForeground(true)

    await { service.get().hasMicrophoneType() }
  }

  @Test
  fun missingMicrophonePermissionNeverRequestsTheMicrophoneType() {
    shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
    Shadow.extract<MicrophoneTypeShadow>(service.get()).refuseMicrophone = true

    NodeForegroundService.setVoiceCaptureMode(app, VoiceCaptureMode.TalkMode)
    deliverServiceIntents()

    assertFalse(service.get().hasMicrophoneType())
    assertEquals(0, Shadow.extract<MicrophoneTypeShadow>(service.get()).refusals)
  }

  @Test
  fun refusedServiceStartNeverEscapesAndRetriesInTheForeground() {
    service.destroy()
    for (refusal in refusals()) {
      val refusing =
        object : ContextWrapper(app) {
          override fun getApplicationContext(): Context = app

          override fun startService(service: Intent): ComponentName = throw refusal

          override fun startForegroundService(service: Intent): ComponentName = throw refusal
        }
      val starts =
        VoiceCaptureMode.entries.map { mode -> { NodeForegroundService.setVoiceCaptureMode(refusing, mode) } } +
          { NodeForegroundService.start(refusing) } +
          { NodeForegroundService.resume(refusing, startNow = true) }
      for (start in starts) {
        runtime.setForeground(false)
        takeServiceStarts()
        start()
        assertEquals(0, takeServiceStarts())

        runtime.setForeground(true)
        assertEquals("The next visible moment must start the service", 1, takeServiceStarts())
        runtime.setForeground(false)
        takeServiceStarts()
        runtime.setForeground(true)
        assertEquals("One refusal is retried once", 0, takeServiceStarts())
      }
    }
    service = Robolectric.buildService(NodeForegroundService::class.java).create()
  }

  @Test
  fun refusedPromotionDuringACallReleasesTheWakeLockUntilTheAppReturns() {
    startTalk()
    val access = Shadow.extract<MicrophoneTypeShadow>(service.get())
    for (refusal in refusals()) {
      runtime.setForeground(false)
      awaitNotification("Talk · Listening")
      assertCallHeld()

      access.refusal = refusal
      runtime.setTalkMicrophoneMuted(true)
      await { !checkNotNull(callWakeLock()).isHeld }
      assertEquals("Both the microphone and the base promotion must be refused", listOf(true, false), access.refusedMicrophoneTypes.takeLast(2))

      access.refusal = null
      runtime.setForeground(true)
      awaitNotification("Talk · Muted")
      assertCallHeld()
      runtime.setTalkMicrophoneMuted(false)
      awaitNotification("Talk · Listening")
    }
  }

  @Test
  fun refusedPromotionOfARestartedServiceRetriesInTheForeground() {
    for (refusal in refusals()) {
      service.destroy()
      runtime.setForeground(false)
      service = Robolectric.buildService(NodeForegroundService::class.java)
      val access = Shadow.extract<MicrophoneTypeShadow>(service.get())
      access.refusal = refusal

      service.create()
      service.get().onStartCommand(null, 0, 1)
      deliverServiceIntents()
      assertNull(shadowOf(service.get()).lastForegroundNotification)

      access.refusal = null
      runtime.setForeground(true)
      await { shadowOf(service.get()).lastForegroundNotification != null }
    }
  }

  private fun refusals() = listOf(ForegroundServiceStartNotAllowedException("background start refused"), SecurityException("service type refused"))

  private fun takeServiceStarts(): Int = generateSequence { shadowOf(app).nextStartedService }.count { it.component?.className == NodeForegroundService::class.java.name }

  private fun startTalk() {
    gateway.respond = { request ->
      when (request.method) {
        "talk.config" -> """{"config":{"talk":{"realtime":{"provider":"openai","transport":"gateway-relay","model":"gpt-realtime-2.1","voice":"alloy"}}}}"""
        "talk.session.create" -> """{"relaySessionId":"call-1"}"""
        "talk.session.cancelOutput" -> """{"ok":true,"status":"idle"}"""
        else -> null
      }
    }
    awaiting {
      gateway.connect(
        methods =
          setOf(
            "agents.list",
            "talk.config",
            "talk.session.create",
            "talk.session.appendAudio",
            "talk.session.cancelOutput",
            "talk.session.close",
            "talk.client.create",
            "talk.client.close",
          ),
      )
    }
    await { runtime.gatewayConnectionDisplay.value.isConnected }
    resumeTalk()
  }

  private fun resumeTalk() {
    runtime.setTalkModeEnabled(true)
    await { runtime.talkModeListening.value && runtime.talkSpeakerControlAvailable.value }
    awaitNotification("Talk · Listening")
  }

  private fun startNativeTalk() {
    installSpeechRecognition()
    gateway.respond = { if (it.method == "talk.config") """{"config":{"talk":{"realtime":{"mode":"stt-tts"}}}}""" else null }
    awaiting { gateway.connect(methods = setOf("agents.list", "talk.config", "chat.send")) }
    await { runtime.gatewayConnectionDisplay.value.isConnected }
    runtime.setTalkModeEnabled(true)
    awaitNotification("Talk · Listening")
    assertTrue(gateway.requests.none { it.method == "talk.session.create" })
  }

  private fun startWebRtcCall() {
    await { !runtime.hasActiveGatewaySwitchAudio() && runtime.gatewayAgents.value.isNotEmpty() }
    val session = runtime.prepareLiveCameraSession(runtime.chat.selectedTalkTarget()) {}
    awaitNotification("Talk · Connecting")
    runtime.webRtcTalkConnected(session)
    awaitNotification("Talk · Listening")
  }

  /** The running call's notifications with Unmute and with Mute. */
  private fun callControls(): List<Notification> =
    listOf(true, false).map { muted ->
      runtime.setTalkMicrophoneMuted(muted)
      awaitNotification(if (muted) "Talk · Muted" else "Talk · Listening")
      notification()
    }

  private fun assertControlsIgnored(stale: List<Notification>) {
    for (muted in listOf(true, false)) {
      runtime.setTalkMicrophoneMuted(muted)
      val label = if (muted) "Unmute" else "Mute"
      stale.filter { controls -> controls.actions.any { it.title.toString() == label } }.forEach { it.tap(label) }
      assertEquals("A stale $label must not change this call", muted, runtime.talkMicrophoneMuted.value)
    }
    stale.forEach { it.tap("End") }
    awaitNotification("Talk · Listening")
  }

  private fun endCall() {
    notification().tap("End")
    awaitCallReleased()
    assertNull(runtime.webRtcTalkCall.value)
  }

  private fun dropSocket() =
    gateway.requests
      .last()
      .socket
      .close(1012, "Gateway restarting")

  private fun startPushToTalk() {
    installSpeechRecognition()
    val result = awaiting { invoke(OpenClawTalkCommand.PttStart) }
    assertNull(result.error?.message, result.error)
    assertNotNull(talkMode().activePushToTalkCaptureId)
  }

  private suspend fun invoke(command: OpenClawTalkCommand) = ReflectionHelpers.getField<InvokeDispatcher>(runtime, "invokeDispatcher").handleInvoke(command.rawValue, null)

  private fun installSpeechRecognition() {
    val recognition = ComponentName(app, "TestSpeechRecognitionService")
    shadowOf(app.packageManager).apply {
      addServiceIfNotPresent(recognition)
      addIntentFilterForService(recognition, IntentFilter(RecognitionService.SERVICE_INTERFACE))
    }
  }

  private fun closeRelay() = talkEvent(""""type":"close","reason":"error"""")

  private fun talkEvent(fields: String) {
    ReflectionHelpers.callInstanceMethod<Unit>(
      runtime,
      "handleGatewayEvent",
      ClassParameter.from(String::class.java, "talk.event"),
      ClassParameter.from(String::class.java, """{"relaySessionId":"call-1",$fields}"""),
    )
  }

  private fun talkMode() = ReflectionHelpers.getField<Lazy<TalkModeManager>>(runtime, "talkMode\$delegate").value

  private fun notification(): Notification = shadowOf(service.get()).lastForegroundNotification

  private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

  private fun Notification.tap(label: String) {
    actions.single { it.title.toString() == label }.actionIntent.send()
    deliverServiceIntents()
  }

  private fun assertCallHeld() {
    assertEquals(VoiceCaptureMode.TalkMode, runtime.voiceCaptureMode.value)
    assertTrue(runtime.talkModeEnabled.value)
    assertTrue(service.get().hasMicrophoneType())
    assertTrue(checkNotNull(callWakeLock()).isHeld)
  }

  private fun awaitCallReleased() {
    await {
      runtime.voiceCaptureMode.value == VoiceCaptureMode.Off && !service.get().hasMicrophoneType() &&
        !notification().title().startsWith("Talk") && !checkNotNull(callWakeLock()).isHeld
    }
    assertFalse(runtime.talkModeEnabled.value)
  }

  /** Reconnect holds its own lock, so the most recently created lock is not always the call's. */
  private fun callWakeLock(): PowerManager.WakeLock? = ReflectionHelpers.getField<Lazy<PowerManager.WakeLock>>(service.get(), "talkWakeLock\$delegate").value

  private fun awaitNotification(title: String) = await { notification().title() == title }

  private fun Service.hasMicrophoneType() = foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0

  /** Robolectric records service starts instead of delivering them. */
  private fun deliverServiceIntents() {
    shadowOf(Looper.getMainLooper()).idle()
    while (true) {
      val intent = shadowOf(app).nextStartedService ?: return
      if (intent.component?.className == NodeForegroundService::class.java.name) service.get().onStartCommand(intent, 0, 1)
      shadowOf(Looper.getMainLooper()).idle()
    }
  }

  /** Runs [block] off Main while this thread keeps delivering Main work and service starts. */
  private fun <T> awaiting(block: suspend () -> T): T {
    val work = CoroutineScope(Dispatchers.Default).async { block() }
    await { work.isCompleted }
    return runBlocking { work.await() }
  }

  private fun await(condition: () -> Boolean) {
    val deadline = System.nanoTime() + 10_000_000_000
    while (true) {
      deliverServiceIntents()
      if (condition()) return
      check(System.nanoTime() < deadline) {
        "Timed out: mode=${runtime.voiceCaptureMode.value} status=${runtime.talkModeStatusText.value} title=${notification().title()}"
      }
      Thread.sleep(5)
    }
  }

  /** Android 14+ throws when microphone access is not available to a foreground service. [refusal] rejects every type. */
  @Implements(Service::class)
  class MicrophoneTypeShadow : ShadowService() {
    var refuseMicrophone = false
    var refusals = 0
    var refusal: RuntimeException? = null
    val refusedMicrophoneTypes = mutableListOf<Boolean>()

    @Implementation
    override fun startForeground(
      id: Int,
      notification: Notification?,
      foregroundServiceType: Int,
    ) {
      refusal?.let {
        refusedMicrophoneTypes += foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
        throw it
      }
      if (refuseMicrophone && foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) {
        refusals += 1
        throw SecurityException("microphone foreground service type refused")
      }
      super.startForeground(id, notification, foregroundServiceType)
    }
  }
}
