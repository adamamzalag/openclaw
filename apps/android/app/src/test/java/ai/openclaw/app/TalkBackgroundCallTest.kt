package ai.openclaw.app

import ai.openclaw.app.node.InvokeDispatcher
import ai.openclaw.app.protocol.OpenClawTalkCommand
import ai.openclaw.app.voice.TalkChime
import ai.openclaw.app.voice.TalkModeManager
import android.Manifest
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
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowService
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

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

    runtime.setMicEnabled(true)
    listening.tap("End")
    assertEquals("A stale End must not stop another capture", VoiceCaptureMode.ManualMic, runtime.voiceCaptureMode.value)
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
  fun refusedBackgroundServiceStartDoesNotEscapeCaptureCleanup() {
    val refusing =
      object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = app

        override fun startService(service: Intent): ComponentName = throw IllegalStateException("background start refused")

        override fun startForegroundService(service: Intent): ComponentName = throw IllegalStateException("background start refused")
      }

    VoiceCaptureMode.entries.forEach { NodeForegroundService.setVoiceCaptureMode(refusing, it) }
  }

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
      gateway.connect(methods = setOf("agents.list", "talk.config", "talk.session.create", "talk.session.appendAudio", "talk.session.cancelOutput", "talk.session.close"))
    }
    await { runtime.gatewayConnectionDisplay.value.isConnected }
    runtime.setTalkModeEnabled(true)
    await { runtime.talkModeListening.value && runtime.talkSpeakerControlAvailable.value }
    awaitNotification("Talk · Listening")
  }

  private fun startPushToTalk() {
    val recognition = ComponentName(app, "TestSpeechRecognitionService")
    shadowOf(app.packageManager).apply {
      addServiceIfNotPresent(recognition)
      addIntentFilterForService(recognition, IntentFilter(RecognitionService.SERVICE_INTERFACE))
    }
    val dispatcher = ReflectionHelpers.getField<InvokeDispatcher>(runtime, "invokeDispatcher")
    val result = awaiting { dispatcher.handleInvoke(OpenClawTalkCommand.PttStart.rawValue, null) }
    assertNull(result.error?.message, result.error)
    assertNotNull(talkMode().activePushToTalkCaptureId)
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

  private fun callWakeLock(): PowerManager.WakeLock? = ShadowPowerManager.getLatestWakeLock()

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

  /** Android 14+ throws when microphone access is not available to a foreground service. */
  @Implements(Service::class)
  class MicrophoneTypeShadow : ShadowService() {
    var refuseMicrophone = false
    var refusals = 0

    @Implementation
    override fun startForeground(
      id: Int,
      notification: Notification?,
      foregroundServiceType: Int,
    ) {
      if (refuseMicrophone && foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) {
        refusals += 1
        throw SecurityException("microphone foreground service type refused")
      }
      super.startForeground(id, notification, foregroundServiceType)
    }
  }
}
