package ai.openclaw.app.ui.chat

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeForegroundService
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.TalkBackgroundCallTest
import ai.openclaw.app.VoiceCaptureMode
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.node.CameraCaptureManager
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Looper
import android.webkit.PermissionRequest
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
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
import org.robolectric.shadows.ShadowPowerManager

/** A hidden app gets no Compose frames, so every background step here runs with the frame clock stopped. */
@RunWith(RobolectricTestRunner::class)
@Config(
  sdk = [34, 35, 36],
  qualifiers = "en-rUS-w360dp-h800dp-mdpi",
  instrumentedPackages = ["androidx.webkit"],
  shadows = [RichBlockWebViewFeatureShadow::class, LiveCameraWebViewCompatShadow::class, TalkBackgroundCallTest.MicrophoneTypeShadow::class],
)
class LiveCameraBackgroundTest {
  @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var gateway: NodeRuntimeGatewayTestFixture
  private lateinit var model: MainViewModel
  private lateinit var service: ServiceController<NodeForegroundService>
  private var originalRuntime: NodeRuntime? = null
  private var dismissals = 0

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
    val prefs = SecurePrefs(app, app.getSharedPreferences("live-camera-background-test", Context.MODE_PRIVATE))
    runtime = NodeRuntime(app, prefs, initialReconnectSuppressed = true)
    gateway = NodeRuntimeGatewayTestFixture(runtime)
    originalRuntime = app.peekRuntime()
    bindNodeRuntimeTestFixture(app, runtime)
    NodeForegroundService.resume(app, startNow = false)
    service = Robolectric.buildService(NodeForegroundService::class.java).create()
    service.get().onStartCommand(null, 0, 1)
    model = MainViewModel(app, prefs, SavedStateHandle())
    model.setForeground(true)
  }

  @After
  fun tearDown() {
    service.destroy()
    runBlocking { gateway.close() }
    bindNodeRuntimeTestFixture(app, originalRuntime)
    LiveCameraWebViewCompatShadow.reset()
  }

  @Test
  fun lockedPhoneStopsOnlyTheCameraAndTheNotificationControlsTheCall() {
    openCall()
    connectCall()
    ui.onNodeWithContentDescription("Share camera").performClick()
    ui.waitForIdle()
    assertEquals("OpenClawCamera.share()", script())
    assertTrue(requestCamera())
    page("""{"type":"state","camera":true}""")
    assertNull("The call owns the camera", CameraCaptureManager.tryAcquireCamera())

    hideApp()

    assertEquals("OpenClawCamera.stopCamera()", script())
    assertFalse("A hidden call must not reopen the camera", requestCamera())
    page("""{"type":"state","camera":false}""")
    checkNotNull(CameraCaptureManager.tryAcquireCamera()) { "The camera must be free in the background" }.close()
    awaitNotification("Talk · Listening")
    assertCallHeld()

    notification().tap("Mute")
    awaitNotification("Talk · Muted")
    await { script().startsWith("OpenClawCamera.setAudio(true,") }
    assertCallHeld()

    notification().tap("Unmute")
    awaitNotification("Talk · Listening")
    await { script().startsWith("OpenClawCamera.setAudio(false,") }

    notification().tap("End")
    awaitCallReleased()
  }

  @Test
  fun aHiddenCallCannotShareOrSwitchTheCamera() {
    openCall()
    connectCall()
    val share = clickAction("Share camera")
    ui.onNodeWithContentDescription("Share camera").performClick()
    page("""{"type":"state","camera":true}""")
    ui.waitForIdle()
    val switch = clickAction("Switch camera")
    hideApp()
    page("""{"type":"state","camera":false}""")

    for (action in listOf(share, switch)) {
      ui.runOnUiThread { action() }
      settle()
      assertEquals("OpenClawCamera.stopCamera()", script())
      assertFalse(requestCamera())
      checkNotNull(CameraCaptureManager.tryAcquireCamera()) { "A hidden call must not claim the camera" }.close()
    }
    assertCallHeld()
  }

  @Test
  fun endingACallThatIsStillConnectingClosesItAtTheGateway() {
    val creating = CompletableDeferred<Unit>()
    openCall {
      creating.await()
      "{}"
    }
    page("""{"type":"offer","sdp":"m=audio m=video H264"}""")
    await { gateway.requests.any { it.method == "talk.client.create" } }

    hideApp()
    awaitNotification("Talk · Connecting")
    assertCallHeld()
    notification().tap("End")
    awaitCallReleased()

    creating.complete(Unit)
    await { gateway.requests.any { it.method == "talk.client.close" } }
  }

  @Test
  fun losingTheGatewayInTheBackgroundReleasesTheMicrophone() {
    openCall()
    connectCall()
    hideApp()
    assertCallHeld()

    runtime.disconnect()

    awaitCallReleased()
  }

  @Test
  fun anotherCaptureStoppingDoesNotDropTheCallsMicrophoneAccess() {
    openCall()
    connectCall()
    hideApp()
    deliverServiceIntents()

    NodeForegroundService.setVoiceCaptureMode(app, VoiceCaptureMode.Off)
    // Android refuses to restore the type from the background, so even a brief gap would mute the call.
    service.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
    assertTrue(service.get().hasMicrophoneType())

    awaitNotification("Talk · Listening")
    assertCallHeld()
  }

  private fun openCall(create: suspend () -> String = { "{}" }) {
    gateway.respond = { if (it.method == "talk.client.create") create() else null }
    runBlocking { gateway.connect(methods = setOf("agents.list", "talk.client.create", "talk.client.close")) }
    await { runtime.gatewayConnectionDisplay.value.isConnected && runtime.gatewayAgents.value.isNotEmpty() }
    val target = model.selectedTalkTarget()
    ui.setContent { ClawDesignTheme { LiveCameraDialog(model, target) { dismissals += 1 } } }
    ui.waitUntil(5_000) { LiveCameraWebViewCompatShadow.view != null }
    page("""{"type":"ready"}""")
    ui.waitForIdle()
    assertTrue(script().startsWith("OpenClawCamera.setAudio(false,"))
    awaitNotification("Talk · Connecting")
  }

  private fun connectCall() {
    page("""{"type":"state","connected":true}""")
    ui.waitForIdle()
    awaitNotification("Talk · Listening")
  }

  /** A tap that Android delivers after the app hides. */
  private fun clickAction(label: String): () -> Boolean =
    checkNotNull(
      ui
        .onNodeWithContentDescription(label)
        .fetchSemanticsNode()
        .config[SemanticsActions.OnClick]
        .action,
    )

  private fun hideApp() {
    ui.mainClock.autoAdvance = false
    ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    model.setForeground(false)
    deliverServiceIntents()
    assertEquals(0, dismissals)
  }

  private fun page(message: String) {
    ui.runOnUiThread { LiveCameraWebViewCompatShadow.post(JSONObject(message)) }
    settle()
  }

  private fun script(): String = shadowOf(webView()).lastEvaluatedJavascript.orEmpty()

  private fun webView() = checkNotNull(LiveCameraWebViewCompatShadow.view)

  private fun requestCamera(): Boolean {
    var granted = false
    val request =
      object : PermissionRequest() {
        override fun getOrigin(): Uri = Uri.parse(LiveCameraWebViewCompatShadow.ORIGIN)

        override fun getResources(): Array<String> = arrayOf(RESOURCE_VIDEO_CAPTURE)

        override fun grant(resources: Array<out String>) {
          granted = true
        }

        override fun deny() = Unit
      }
    ui.runOnUiThread { shadowOf(webView()).webChromeClient.onPermissionRequest(request) }
    return granted
  }

  private fun assertCallHeld() {
    assertNotNull(runtime.webRtcTalkCall.value)
    assertTrue(
      runtime.webRtcTalkCall.value!!
        .session
        .isCurrent(),
    )
    assertFalse(shadowOf(webView()).wasDestroyCalled())
    assertTrue(service.get().hasMicrophoneType())
    assertTrue(checkNotNull(ShadowPowerManager.getLatestWakeLock()).isHeld)
    assertEquals(0, dismissals)
  }

  private fun awaitCallReleased() {
    await {
      runtime.webRtcTalkCall.value == null && shadowOf(webView()).wasDestroyCalled() && dismissals == 1 &&
        !service.get().hasMicrophoneType() && !notification().title().startsWith("Talk") &&
        !checkNotNull(ShadowPowerManager.getLatestWakeLock()).isHeld
    }
    assertFalse("The microphone must be free for another capture", runtime.hasActiveGatewaySwitchAudio())
  }

  private fun notification(): Notification = shadowOf(service.get()).lastForegroundNotification

  private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

  private fun Notification.tap(label: String) {
    actions.single { it.title.toString() == label }.actionIntent.send()
    deliverServiceIntents()
  }

  private fun NodeForegroundService.hasMicrophoneType() = foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0

  private fun awaitNotification(title: String) = await { notification().title() == title }

  /** Runs due work without advancing the frame clock. */
  private fun settle() {
    shadowOf(Looper.getMainLooper()).idle()
    ui.mainClock.scheduler.runCurrent()
  }

  /** Robolectric records service starts instead of delivering them. */
  private fun deliverServiceIntents() {
    settle()
    while (true) {
      val intent = shadowOf(app).nextStartedService ?: return
      if (intent.component?.className == NodeForegroundService::class.java.name) service.get().onStartCommand(intent, 0, 1)
      settle()
    }
  }

  private fun await(condition: () -> Boolean) {
    val deadline = System.nanoTime() + 10_000_000_000
    while (true) {
      deliverServiceIntents()
      if (condition()) return
      check(System.nanoTime() < deadline) {
        "Timed out: call=${runtime.webRtcTalkCall.value} title=${notification().title()} script=${LiveCameraWebViewCompatShadow.view?.let { script() }} dismissals=$dismissals"
      }
      Thread.sleep(5)
    }
  }
}

/** Stands in for the page: Robolectric runs no JavaScript, so tests send what session.js would post. */
@Implements(value = WebViewCompat::class, isInAndroidSdk = false)
class LiveCameraWebViewCompatShadow {
  companion object {
    const val ORIGIN = "https://appassets.androidplatform.net"
    var view: WebView? = null
      private set
    private var listener: WebViewCompat.WebMessageListener? = null

    fun reset() {
      view = null
      listener = null
    }

    fun post(message: JSONObject) {
      val reply =
        object : JavaScriptReplyProxy() {
          override fun postMessage(message: String) = Unit

          override fun postMessage(arrayBuffer: ByteArray) = Unit

          override fun executeJavaScript(
            script: String,
            receiver: WebViewOutcomeReceiver<String, JavaScriptExecutionException>?,
          ) = Unit
        }
      checkNotNull(listener).onPostMessage(checkNotNull(view), WebMessageCompat(message.toString()), Uri.parse(ORIGIN), true, reply)
    }

    @JvmStatic
    @Implementation
    fun addWebMessageListener(
      view: WebView,
      name: String,
      origins: Set<String>,
      listener: WebViewCompat.WebMessageListener,
    ) {
      this.view = view
      this.listener = listener
    }

    @JvmStatic
    @Implementation
    fun removeWebMessageListener(
      view: WebView,
      name: String,
    ) = Unit
  }
}
