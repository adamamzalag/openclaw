package ai.openclaw.app.ui.chat

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.ChatNotificationSettings
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.GatewayConnectionHandoff
import ai.openclaw.app.GatewayControlPage
import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.GatewayModelUnavailableReason
import ai.openclaw.app.GatewayTalkSetupIssue
import ai.openclaw.app.GatewayTalkSetupReadiness
import ai.openclaw.app.GatewayTalkSetupState
import ai.openclaw.app.GatewayTalkSetupTargetIssue
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.R
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.chat.ChatCacheScope
import ai.openclaw.app.chat.ChatCommandEntry
import ai.openclaw.app.chat.ChatCommandOutbox
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatController
import ai.openclaw.app.chat.ChatGoalStatus
import ai.openclaw.app.chat.ChatGoalSupport
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatMessageCost
import ai.openclaw.app.chat.ChatOutboxAttachment
import ai.openclaw.app.chat.ChatOutboxEnqueueResult
import ai.openclaw.app.chat.ChatOutboxItem
import ai.openclaw.app.chat.ChatOutboxStatus
import ai.openclaw.app.chat.ChatQuestionPrompt
import ai.openclaw.app.chat.ChatQuestionStatus
import ai.openclaw.app.chat.ChatReplyTarget
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionGoal
import ai.openclaw.app.chat.ChatThinkingLevelOption
import ai.openclaw.app.chat.OUTBOX_RENAME_CHANGED_ERROR
import ai.openclaw.app.chat.OUTBOX_RENAME_UNVERIFIED_ERROR
import ai.openclaw.app.chat.OutboxAttachmentPayload
import ai.openclaw.app.chat.questionsForSession
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.drainWithMainLooper
import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.gateway.GatewayRegistryEntryKind
import ai.openclaw.app.gateway.GatewayRequestRejected
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.gateway.QuestionRecord
import ai.openclaw.app.i18n.NativeStringResources
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.verbatimText
import ai.openclaw.app.providerQualifiedRef
import ai.openclaw.app.ui.BrowserNavigationRequest
import ai.openclaw.app.ui.ChatDestination
import ai.openclaw.app.ui.ChatOrigin
import ai.openclaw.app.ui.FoldAwareContent
import ai.openclaw.app.ui.SessionManagementAction
import ai.openclaw.app.ui.SessionManagementItem
import ai.openclaw.app.ui.TabletopPaneBounds
import ai.openclaw.app.ui.UnifiedChatShellScreen
import ai.openclaw.app.ui.WindowDisplayFeatureSnapshot
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.RecordingHaptics
import ai.openclaw.app.ui.design.rememberClawSheetController
import ai.openclaw.app.ui.testFold
import ai.openclaw.app.voice.TalkModeManager
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalActivity
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import androidx.core.graphics.Insets
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.window.layout.DisplayFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowInfoTrackerDecorator
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatComposerLayoutTest {
  @get:Rule
  val composeRule = createComposeRule()
  private val haptics = RecordingHaptics()

  private val imageDecodeDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
  private lateinit var app: NodeApp
  private lateinit var prefs: SecurePrefs
  private lateinit var runtime: NodeRuntime
  private lateinit var controller: ChatController
  private var originalRuntime: NodeRuntime? = null
  private val viewModelStore = ViewModelStore()
  private var originalAnimatorScale: String? = null
  private var renderedCanvasColor = Color.Unspecified
  private var renderedSheetColor = Color.Unspecified
  private var renderedPopoverColor = Color.Unspecified
  private lateinit var chatActivity: Activity
  private lateinit var insetView: View
  private var observedBottomInsets: Pair<Int, Int>? = null
  private lateinit var renderedDensity: Density
  private val sheetFeatures = SheetFeatures()
  private lateinit var branchRootView: AbstractComposeView
  private lateinit var branchRootEffectJob: Job
  private var branchDiagnosticCase = "default"

  @Before
  @SuppressLint("RestrictedApi")
  fun setUp() {
    WindowInfoTracker.overrideDecorator(
      object : WindowInfoTrackerDecorator {
        override fun decorate(tracker: WindowInfoTracker): WindowInfoTracker =
          object : WindowInfoTracker by tracker {
            override fun windowLayoutInfo(activity: Activity): Flow<WindowLayoutInfo> = sheetFeatures
          }
      },
    )
    app = RuntimeEnvironment.getApplication() as NodeApp
    prefs = SecurePrefs(app, app.getSharedPreferences("chat-composer-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Chat)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    controller =
      NodeRuntime::class.java
        .getDeclaredField("chat")
        .apply { isAccessible = true }
        .get(runtime) as ChatController
    originalRuntime = app.peekRuntime()
    setApplicationRuntime(runtime)
    originalAnimatorScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
  }

  @After
  @SuppressLint("RestrictedApi")
  fun tearDown() {
    viewModelStore.clear()
    setApplicationRuntime(originalRuntime)
    closeNodeRuntimeTestFixture(runtime)
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalAnimatorScale)
    NativeStringResources.install(app)
    WindowInfoTracker.reset()
  }

  @Test
  fun compactComposerRetainsSeparateMinimumTouchTargets() {
    val height = mutableStateOf(720.dp)
    showChat(viewportWidth = 320.dp, viewportHeight = { height.value })
    composerEditor().performTextReplacement("Touch target draft")
    composeRule.onNodeWithContentDescription(nativeString("Details")).assertDoesNotExist()
    assertComposerControlsVisible(primaryAction = "Send")

    composeRule.runOnIdle { height.value = 180.dp }
    composeRule.onNodeWithContentDescription(nativeString("Details")).assertIsDisplayed()
    assertComposerControlsVisible(primaryAction = "Send")
    composerEditor().assertTextEquals("Touch target draft")

    composeRule.runOnIdle { height.value = 720.dp }
    composeRule.onNodeWithContentDescription(nativeString("Details")).assertDoesNotExist()
    assertComposerControlsVisible(primaryAction = "Send")
  }

  @Test
  fun manageChatFollowsTheDurableActiveSession() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value
    val handoff = ReflectionHelpers.getField<MutableStateFlow<GatewayConnectionHandoff>>(runtime, "gatewayConnectionHandoffState")

    fun manageItem(): SemanticsNodeInteraction = composeRule.onNodeWithText(nativeString("Manage chat…"))

    fun openActions() {
      composeRule.onNodeWithContentDescription(nativeString("Chat actions")).performClick()
      for (label in listOf("Refresh chat", "Context", "Dashboard")) composeRule.onNodeWithText(nativeString(label)).assertExists()
    }

    fun dismissActions() {
      composeRule.onNode(isPopup()).assertDoesNotExist()
      composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
      composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    fun publishSessionId(sessionId: String?) {
      composeRule.runOnIdle {
        val row = ChatSessionEntry(key = key, updatedAtMs = 1, ownerAgentId = "main", sessionId = sessionId, label = "Release planning")
        ReflectionHelpers.callInstanceMethod<Unit>(
          controller,
          "publishSessions",
          ClassParameter.from(List::class.java, listOf(row)),
          ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
      }
      composeRule.waitUntil { model.chatSessions.value.any { it.key == key && it.sessionId == sessionId } }
    }

    publishSessionId(null)
    openActions()
    assertLabelRail("Refresh chat", "Context", "Dashboard")
    manageItem().assertDoesNotExist()
    // Becoming manageable must not close the menu under the user's finger.
    publishSessionId("release-1")
    manageItem().assertDoesNotExist()
    composeRule.onNodeWithText(nativeString("Dashboard")).assertExists()
    dismissActions()

    openActions()
    manageItem().performScrollTo().assertIsEnabled()
    composeRule.runOnIdle { handoff.value = GatewayConnectionHandoff(pending = true) }
    composeRule.onNode(isPopup()).assertDoesNotExist()
    openActions()
    manageItem().assertDoesNotExist()
    dismissActions()
    composeRule.runOnIdle { handoff.value = GatewayConnectionHandoff() }

    // Management keeps the connection it opened on, so record requests from here.
    withSessionPatchRequests { requests, release ->
      openActions()
      manageItem().performScrollTo().assertIsEnabled().performClick()
      composeRule.onNode(isPopup()).assertDoesNotExist()
      composeRule.onNode(isDialog()).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Delete…")).assertDoesNotExist()

      // Reopening the same chat is a new selection; an action from the old Manage dialog must not fire.
      composeRule.onNodeWithText(nativeString("Rename…")).assertExists()
      val archive =
        requireNotNull(
          composeRule
            .onNodeWithText(nativeString("Archive"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      composeRule.runOnIdle {
        controllerFlow<Long>("chatSelectionGeneration").value += 1
        archive()
      }
      composeRule.onNode(isDialog()).assertDoesNotExist()
      assertTrue("A retired selection must not mutate", requests.isEmpty())

      openActions()
      manageItem().performScrollTo().performClick()
      composeRule.onNodeWithText(nativeString("Archive")).performScrollTo().performClick()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composeRule.waitUntil { requests.isNotEmpty() }
      val payload = requests.single().second
      assertEquals(JsonPrimitive(key), payload["key"])
      assertEquals(JsonPrimitive("release-1"), payload["expectedSessionId"])
      assertEquals(JsonPrimitive(true), payload["archived"])
      release.complete(Unit)
    }
  }

  private fun assertLabelRail(vararg labels: String) {
    fun left(label: String) =
      composeRule
        .onNodeWithText(label, useUnmergedTree = true)
        .fetchSemanticsNode()
        .boundsInWindow.left
    val start = left(labels.first())
    for (label in labels.drop(1)) assertEquals(label, start, left(label), 1f)
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun archivedChatInfoKeepsDeleteFullyVisibleWithoutScrolling() {
    val dark = mutableStateOf(true)
    lateinit var sheet: ClawSheetController
    composeRule.setContent {
      ClawDesignTheme(dark = dark.value) {
        sheet = rememberClawSheetController()
        ChatInfoSheet(
          controller = sheet,
          info =
            ChatInfo(
              title = "Release planning",
              model = "Default model",
              onChooseModel = {},
              stored = true,
              folder = null,
              onMoveToFolder = null,
              context = "25%",
              onOpenContext = {},
              compact = ChatInfoCompact(running = false, enabled = true) {},
              alertsMuted = null,
              onMuteAlerts = {},
              manage =
                listOf(
                  SessionManagementItem(SessionManagementAction.Unarchive, "Unarchive"),
                  SessionManagementItem(SessionManagementAction.Delete, "Delete…"),
                ),
              onOpenManage = {},
              onManage = {},
            ),
        )
      }
    }
    composeRule.runOnIdle { assertTrue(sheet.open()) }
    for (mode in listOf(true, false)) {
      composeRule.runOnIdle { dark.value = mode }
      assertLabelRail("Model", "Unarchive", "Delete…")
      composeRule.onNodeWithText("Manage chat…").assertDoesNotExist()
      val delete =
        composeRule
          .onNodeWithText("Delete…")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInWindow
      assertTrue("$delete", delete.height >= 48f && delete.bottom < 800f)
    }
  }

  @Test
  fun chatTitleOpensInfoThatBelongsToTheOpenChat() {
    val gateway = AndroidScreenshotFixture.gatewayId
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = gateway, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(gateway)
    val model = showChat(viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value
    val scope = ChatNotificationScope(gateway, "adam")
    val alerts = ReflectionHelpers.getField<MutableStateFlow<ChatNotificationSettings?>>(runtime, "chatNotificationSettingsState")

    fun publish(row: ChatSessionEntry) {
      composeRule.runOnIdle {
        ReflectionHelpers.callInstanceMethod<Unit>(
          controller,
          "publishSessions",
          ClassParameter.from(List::class.java, listOf(row)),
          ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
      }
      composeRule.waitUntil { row in model.chatSessions.value }
    }

    fun openInfo() {
      composeRule.onNode(hasContentDescription("Release planning", substring = true) and hasClickAction()).performClick()
      composeRule.onNode(hasText("Chat info") and hasAnyAncestor(isDialog())).assertIsDisplayed()
    }

    fun inSheet(label: String) = composeRule.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog()))

    val unsaved = ChatSessionEntry(key = key, updatedAtMs = 1, ownerAgentId = "main", label = "Release planning")
    publish(unsaved)
    openInfo()
    composeRule.onNode(hasText("Model") and hasAnyAncestor(isDialog())).assertExists()
    composeRule.onNode(hasText("Context") and hasAnyAncestor(isDialog())).assertExists()
    composeRule.onNodeWithText("Folder").assertIsDisplayed().assertHasNoClickAction()
    composeRule.onNodeWithText("Alerts for this chat").assertIsDisplayed().assertIsNotEnabled()
    composeRule.onNodeWithText("Manage chat…").assertIsDisplayed().assertHasNoClickAction()
    for (absent in listOf("Rename…", "Archive")) composeRule.onNodeWithText(absent).assertDoesNotExist()
    composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    composeRule.onNode(isDialog()).assertDoesNotExist()

    publish(unsaved.copy(sessionId = "release-1", category = "Work"))
    composeRule.runOnIdle {
      alerts.value = ChatNotificationSettings(scope, ChatNotificationPreferences())
      ReflectionHelpers.getField<MutableStateFlow<Boolean>>(runtime, "_sessionCompactAvailable").value = true
      runtimeScopes().value = listOf("operator.admin", "operator.read", "operator.write")
    }
    withSessionPatchRequests { requests, release ->
      openInfo()
      composeRule.onNode(hasText("Folder") and hasText("Work") and hasAnyAncestor(isDialog())).assertExists()
      for (action in listOf("Model", "Folder", "Context", "Compact context", "Alerts for this chat", "Manage chat…", "Rename…", "Archive")) inSheet(action).assertIsDisplayed()
      assertLabelRail("Model", "Folder", "Context", "Compact context", "Alerts for this chat", "Manage chat…", "Rename…", "Archive")
      // The Gateway deletes only archived chats.
      composeRule.onNodeWithText("Delete…").assertDoesNotExist()
      inSheet("Alerts for this chat").performScrollTo().assertIsOn().performClick()
      composeRule.waitUntil { prefs.loadChatNotificationPreferences(scope).mutedSessionKeys == setOf(key) }
      composeRule.onNodeWithText("Chat info").assertExists()

      inSheet("Folder").performScrollTo().performClick()
      composeRule.onNodeWithText("Chat info").assertDoesNotExist()
      composeRule.onNode(hasText("Work") and hasAnyAncestor(isDialog())).assertIsSelected()
      composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }

      composeRule.onNode(isDialog()).assertIsDisplayed()
      composeRule.onNodeWithText("Chat info").assertIsDisplayed()
      for ((row, child) in listOf("Model" to "Default model", "Context" to "Context window", "Manage chat…" to "Rename…")) {
        inSheet(row).performScrollTo().performClick()
        composeRule.onNode(isDialog()).assertIsDisplayed()
        composeRule.onNodeWithText("Chat info").assertDoesNotExist()
        if (row == "Context") {
          composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, child)).assertIsDisplayed()
        } else {
          composeRule.onNode(hasText(child) and hasAnyAncestor(isDialog())).assertExists()
        }
        backFromSheet()
        composeRule.onNodeWithText("Chat info").assertIsDisplayed()
        inSheet(row).assertExists()
      }
      backFromSheet()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composeRule.onNodeWithContentDescription("Chat actions").performClick()
      inSheet("Manage chat…").performScrollTo().performClick()
      inSheet("Rename…").assertExists()
      backFromSheet()
      assertActionsThenDismiss()

      // A chat opened since is another selection, even under the same key.
      openInfo()
      val archive =
        requireNotNull(
          inSheet("Archive")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      composeRule.runOnIdle {
        controllerFlow<Long>("chatSelectionGeneration").value += 1
        archive()
      }
      composeRule.onNode(isDialog()).assertDoesNotExist()
      assertTrue("A retired selection must not mutate", requests.isEmpty())

      openInfo()
      inSheet("Archive").performScrollTo().performClick()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composeRule.waitUntil { requests.isNotEmpty() }
      val payload = requests.single().second
      assertEquals(JsonPrimitive(key), payload["key"])
      assertEquals(JsonPrimitive("release-1"), payload["expectedSessionId"])
      assertEquals(JsonPrimitive(true), payload["archived"])
      release.complete(Unit)
    }
  }

  @Test
  fun compactKeptFromChatInfoDoesNothingOnceTheChatWasLeftAndReopened() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    var composition: CompositionData? = null
    val model = showChat(viewportHeight = { 640.dp }, onComposition = { composition = it })
    val chat = model.chatSessionKey.value
    composeRule.runOnIdle {
      ReflectionHelpers.getField<MutableStateFlow<Boolean>>(runtime, "_sessionCompactAvailable").value = true
      runtimeScopes().value = listOf("operator.admin", "operator.read", "operator.write")
    }

    fun open(key: String) {
      composeRule.runOnIdle { model.switchChatSession(key, "main") }
      composeRule.waitUntil { composeRule.runOnIdle { model.chatSessionKey.value == key && !model.chatHistoryLoading.value } }
      composeRule.waitForIdle()
    }

    /** Loading this chat brings its fixture run back, and compaction waits for an idle chat. */
    fun finishRun() {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"$chat","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      composeRule.waitUntil { model.pendingRunCount.value == 0 }
    }

    /** The callback itself: a closed sheet already ignores its rows, which would hide a callback that is still live. */
    fun compactFromInfo(): () -> Unit {
      finishRun()
      openChatInfo()
      composeRule.onNode(hasText("Compact context") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsEnabled()
      return composeRule.runOnIdle { checkNotNull(checkNotNull(composition).find<ChatInfo>()?.compact).onCompact }
    }

    withOperatorRequests("sessions.compact") { requests ->
      val kept = compactFromInfo()
      val generation = model.chatSelectionGeneration.value
      open("agent:main:second")
      open(chat)
      assertEquals("Leaving and returning are two selections", generation + 2, model.chatSelectionGeneration.value)
      finishRun()
      composeRule.runOnIdle { kept() }
      composeRule.waitForIdle()
      assertTrue("A retired selection must not compact: $requests", requests.isEmpty())

      val current = compactFromInfo()
      composeRule.runOnIdle { current() }
      composeRule.waitUntil { requests.isNotEmpty() }
      assertEquals(JsonPrimitive(chat), requests.single().second["key"])
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun newFolderConfirmedAfterLeavingTheChatMovesNothing() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val restoration = StateRestorationTester(composeRule)
    val model = showChat(viewportHeight = { 640.dp }, restorationTester = restoration)
    val chat = model.chatSessionKey.value
    val other = "agent:main:second"
    val rows =
      listOf(
        ChatSessionEntry(key = chat, updatedAtMs = 2, ownerAgentId = "main", sessionId = "release-1", label = "Release planning"),
        ChatSessionEntry(key = other, updatedAtMs = 1, ownerAgentId = "main", sessionId = "second-1", label = "Second chat"),
      )

    fun finishRun() {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"$chat","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      composeRule.waitUntil { model.pendingRunCount.value == 0 }
    }

    fun open(key: String) {
      composeRule.runOnIdle { model.switchChatSession(key, "main") }
      composeRule.waitUntil { composeRule.runOnIdle { model.chatSessionKey.value == key && !model.chatHistoryLoading.value } }
      if (key == chat) finishRun()
      composeRule.waitForIdle()
    }

    finishRun()

    /** Names a new folder for the open chat and returns the dialog's own confirmation. */
    fun nameNewFolder(restored: Boolean): () -> Unit {
      composeRule.runOnIdle {
        ReflectionHelpers.callInstanceMethod<Unit>(
          controller,
          "publishSessions",
          ClassParameter.from(List::class.java, rows),
          ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
      }
      composeRule.waitUntil { model.chatSessions.value.containsAll(rows) }
      openChatInfo()
      composeRule.onNode(hasText("Folder") and hasClickAction() and hasAnyAncestor(isDialog())).performScrollTo().performClick()
      composeRule.onNode(hasText("New folder") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
      composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Launch")
      if (restored) restoration.emulateSavedInstanceStateRestore()
      composeRule.onNode(hasText("Launch") and hasSetTextAction() and hasAnyAncestor(isDialog())).assertIsDisplayed()
      return composeRule
        .onNodeWithText("Create")
        .fetchSemanticsNode()
        .layoutInfo
        .getModifierInfo()
        .firstNotNullOf { info ->
          var clazz: Class<*>? = info.modifier.javaClass
          var callback: (() -> Unit)? = null
          while (clazz != null && callback == null) {
            @Suppress("UNCHECKED_CAST")
            callback =
              clazz.declaredFields
                .firstOrNull { it.name == "onClick" }
                ?.apply { isAccessible = true }
                ?.get(info.modifier) as? (() -> Unit)
            clazz = clazz.superclass
          }
          callback
        }
    }

    withOperatorRequests("sessions.groups.create", "sessions.patch") { requests ->
      for (restored in listOf(false, true)) {
        val confirm = nameNewFolder(restored)
        // Same agent and Gateway, so only the selection tells these chats apart.
        for (next in listOf(other, chat)) {
          open(next)
          composeRule.onNode(isDialog()).assertDoesNotExist()
          composeRule.runOnIdle { confirm() }
          composeRule.waitForIdle()
          assertTrue("A retired selection must not move (restored=$restored, open=$next): $requests", requests.isEmpty())
        }
      }

      val confirm = nameNewFolder(restored = true)
      composeRule.runOnIdle { confirm() }
      composeRule.waitUntil(5_000) { requests.size == 2 }
      assertEquals(listOf("sessions.groups.create", "sessions.patch"), requests.map { it.first })
      val move = requests.last().second
      assertEquals(JsonPrimitive(chat), move["key"])
      assertEquals(JsonPrimitive("release-1"), move["expectedSessionId"])
      assertEquals(JsonPrimitive("Launch"), move["category"])
    }
  }

  @Test
  fun goalRowAndPillFollowTheChatAndNestedBackReturnsToInfo() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value

    fun publish(
      goal: ChatSessionGoal?,
      sessionId: String = "release-1",
    ) {
      val row = ChatSessionEntry(key = key, updatedAtMs = 1, ownerAgentId = "main", sessionId = sessionId, label = "Release planning", goal = goal)
      composeRule.runOnIdle {
        ReflectionHelpers.callInstanceMethod<Unit>(
          controller,
          "publishSessions",
          ClassParameter.from(List::class.java, listOf(row)),
          ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
      }
      composeRule.waitUntil { row in model.chatSessions.value }
      composeRule.waitForIdle()
    }

    fun advertise(
      methods: Set<String>,
      capabilities: Set<String>,
    ) = composeRule.runOnIdle {
      val runtimeClass = NodeRuntime::class.java
      runtimeClass
        .getDeclaredMethod("replaceGatewayMethods", Set::class.java, Boolean::class.javaPrimitiveType)
        .apply { isAccessible = true }
        .invoke(runtime, methods, true)
      runtimeClass
        .getDeclaredMethod("replaceGatewayCapabilities", Set::class.java, PersonalSessionPinAccess.Verified::class.java)
        .apply { isAccessible = true }
        .invoke(runtime, capabilities, null)
    }

    fun infoRow(value: String) = composeRule.onNode(hasText("Goal") and hasText(value) and hasClickAction() and hasAnyAncestor(isDialog()))

    fun pill(label: String) = composeRule.onNode(hasText(label) and hasClickAction() and !hasAnyAncestor(isDialog()))

    composeRule.runOnIdle { runtimeScopes().value = listOf("operator.read", "operator.write") }
    advertise(emptySet(), emptySet())
    assertEquals(ChatGoalSupport(), model.chatGoalSupport.value)
    publish(goal = null)
    openChatInfo()
    composeRule.onNodeWithText("Goal").assertDoesNotExist()
    backFromSheet()

    // This Gateway can change a goal but not start one.
    advertise(setOf("sessions.goal.update", "sessions.goal.clear"), emptySet())
    composeRule.waitUntil { model.chatGoalSupport.value == ChatGoalSupport(update = true, clear = true) }
    openChatInfo()
    infoRow("None").performScrollTo().assertIsDisplayed()
    backFromSheet()

    advertise(setOf("sessions.goal.update", "sessions.goal.clear"), setOf("session-goal-start-v1"))
    composeRule.waitUntil { model.chatGoalSupport.value == ChatGoalSupport(update = true, clear = true, start = true) }
    composeRule.onNodeWithText("Goal active").assertDoesNotExist()
    openChatInfo()
    infoRow("Set goal").performScrollTo().performClick()
    composeRule.onNodeWithText("Chat info").assertDoesNotExist()
    composeRule.onNodeWithTag("chat-goal-objective").assertExists()
    backFromSheet()
    composeRule.onNodeWithText("Chat info").assertIsDisplayed()
    backFromSheet()
    composeRule.onNode(isDialog()).assertDoesNotExist()

    // A goal is worth showing even where this Gateway cannot change it.
    advertise(emptySet(), emptySet())
    val goal = ChatSessionGoal("goal-1", "Ship the release notes and tell everyone about them", ChatGoalStatus.Active, updatedAt = 10)
    publish(goal)
    openChatInfo()
    infoRow(chatGoalSummary(goal.objective)).performScrollTo().performClick()
    composeRule.onNodeWithTag("chat-goal-objective").assertDoesNotExist()
    composeRule.onNode(hasText(goal.objective) and hasAnyAncestor(isDialog())).assertExists()
    backFromSheet()
    composeRule.onNodeWithText("Chat info").assertIsDisplayed()
    backFromSheet()

    advertise(setOf("sessions.goal.update", "sessions.goal.clear"), setOf("session-goal-start-v1"))
    pill("Goal active").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("chat-goal-objective").assertExists()
    composeRule.onNodeWithText("Chat info").assertDoesNotExist()
    backFromSheet()
    composeRule.onNode(isDialog()).assertDoesNotExist()

    publish(goal.copy(status = ChatGoalStatus.Paused, updatedAt = 11))
    pill("Goal paused").assertIsDisplayed()
    publish(goal = null)
    composeRule.onNodeWithText("Goal paused").assertDoesNotExist()

    // A reset keeps the chat selected, so the draft must go with the session it was written for.
    val selection = model.chatSelectionGeneration.value
    openChatInfo()
    infoRow("Set goal").performScrollTo().performClick()
    composeRule.onNodeWithTag("chat-goal-objective").performTextReplacement("Written before the reset")
    publish(goal = null, sessionId = "release-2")
    assertEquals(selection, model.chatSelectionGeneration.value)
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertTrue(model.chatGoalMutations.value.isEmpty())
    openChatInfo()
    infoRow("Set goal").performScrollTo().performClick()
    composeRule.onNodeWithTag("chat-goal-objective").assertExists()
    composeRule.onNodeWithText("Written before the reset").assertDoesNotExist()
  }

  private fun openChatInfo() {
    composeRule.onNode(SemanticsMatcher("opens Chat info") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Chat info" }).performClick()
    composeRule.onNode(hasText("Chat info") and hasAnyAncestor(isDialog())).assertIsDisplayed()
  }

  /** The latest value of this type that the composition holds. */
  private inline fun <reified T : Any> CompositionData.find(): T? {
    val pending = ArrayDeque<CompositionData>(listOf(this))
    while (pending.isNotEmpty()) {
      for (group in pending.removeFirst().compositionGroups) {
        group.data.firstNotNullOfOrNull { it as? T }?.let { return it }
        pending.add(group)
      }
    }
    return null
  }

  /** Grants this connection [methods], recording and answering them; every other request still reaches the fixture. */
  private fun withOperatorRequests(
    vararg methods: String,
    assertions: (ConcurrentLinkedQueue<Pair<String, JsonObject>>) -> Unit,
  ) {
    val requests = ConcurrentLinkedQueue<Pair<String, JsonObject>>()
    val folders = ConcurrentLinkedQueue<String>()
    val field = ChatController::class.java.getDeclaredField("captureRequestLease").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val original = field.get(controller) as (ChatCacheScope?) -> GatewaySession.RequestLease?
    val capture: (ChatCacheScope?) -> GatewaySession.RequestLease? = { scope ->
      original(scope)?.let { lease ->
        GatewaySession.RequestLease(
          endpointStableId = lease.endpointStableId,
          isCurrentImpl = lease::isCurrent,
          commitIfCurrentImpl = lease::commitIfCurrent,
          advertisedMethods = methods.toSet() + "sessions.groups.list",
          operatorScopes = listOf("operator.admin", "operator.read", "operator.write"),
        ) { method, params, timeout, withEnqueue ->
          when (method) {
            in methods -> {
              val payload = Json.parseToJsonElement(checkNotNull(params)).jsonObject
              withEnqueue { requests.add(method to payload) }
              payload["name"]?.let { folders.add(it.jsonPrimitive.content) }
              """{"ok":true,"compacted":true}"""
            }

            "sessions.groups.list" -> {
              withEnqueue {}
              buildJsonObject { put("groups", JsonArray(folders.map { buildJsonObject { put("name", JsonPrimitive(it)) } })) }.toString()
            }

            else -> {
              lease.request(method, params, timeout, withEnqueue)
            }
          }
        }
      }
    }
    try {
      field.set(controller, capture)
      assertions(requests)
    } finally {
      field.set(controller, original)
    }
  }

  @Test
  fun placeholderFollowsComposerOwnerWithoutChangingBoundDrafts() {
    val scale = mutableStateOf(1f)
    val model = showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp }, fontScale = { scale.value })
    val agents = ReflectionHelpers.getField<MutableStateFlow<List<GatewayAgentSummary>>>(runtime, "_gatewayAgents")
    val handoff = ReflectionHelpers.getField<MutableStateFlow<GatewayConnectionHandoff>>(runtime, "gatewayConnectionHandoffState")
    val originalSession = model.chatSessionKey.value
    val originalGateway = model.activeGatewayStableId.value
    val editor = composerEditor()
    val missing = mutableListOf<String>()

    fun observe(
      name: String,
      placeholder: String,
    ) {
      captureComposerProof(name)
      if (composeRule.onAllNodesWithText(placeholder, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
        missing += "$name: $placeholder"
      }
    }

    composeRule.runOnIdle {
      agents.value = listOf(GatewayAgentSummary("main", "Atlas", null), GatewayAgentSummary("lyra", "Lyra", null))
    }
    observe("agent-atlas", "Message Atlas")
    val atlasOwner = model.captureChatShareOwner()
    editor.performTextReplacement("  Atlas draft\nkeep spacing  ")
    composeRule.runOnIdle { model.switchChatSession("agent:lyra:placeholder", "lyra") }
    observe("agent-lyra", "Message Lyra")
    editor.performTextReplacement("Lyra draft")
    composeRule.runOnIdle { model.switchChatSession(originalSession, "main") }
    editor.assertTextEquals("  Atlas draft\nkeep spacing  ")
    composeRule.runOnIdle {
      assertEquals(atlasOwner, model.captureChatShareOwner())
      agents.value = agents.value.map { if (it.id == "main") it.copy(name = "Atlas Research and Accessibility Assistant") else it }
      scale.value = 2f
    }
    editor.assertTextEquals("  Atlas draft\nkeep spacing  ")
    editor.performTextReplacement("")
    observe("long-name-large-font", "Message Atlas Research and Accessibility Assistant")
    assertComposerControlsVisible(primaryAction = null)
    composeRule.runOnIdle {
      scale.value = 1f
      handoff.value = GatewayConnectionHandoff(pending = true)
    }
    observe("gateway-handoff", "Message")
    composeRule.runOnIdle {
      agents.value = emptyList()
      prefs.gatewayRegistry.upsert(GatewayRegistryEntry("placeholder-other-gateway", GatewayRegistryEntryKind.DISCOVERED, "Other gateway"))
      prefs.gatewayRegistry.setActive("placeholder-other-gateway")
      handoff.value = GatewayConnectionHandoff()
    }
    observe("gateway-no-catalog", "Message main")
    composeRule.runOnIdle { agents.value = listOf(GatewayAgentSummary("main", "Orion", null)) }
    observe("gateway-orion", "Message Orion")
    composeRule.runOnIdle {
      agents.value = emptyList()
      prefs.gatewayRegistry.setActive(originalGateway)
    }
    val operatorSession = ReflectionHelpers.getField<GatewaySession>(runtime, "operatorSession")
    val onDisconnected = ReflectionHelpers.getField<(String) -> Unit>(operatorSession, "onDisconnected")
    composeRule.runOnIdle { onDisconnected("Offline") }
    observe("offline-owner", "Message main")
    editor.performTextReplacement("Offline draft")
    editor.assertTextEquals("Offline draft")
    composeRule.runOnIdle { model.switchChatSession("agent:lyra:placeholder", "lyra") }
    editor.assertTextEquals("Lyra draft")
    editor.performTextReplacement("")
    observe("offline-lyra", "Message lyra")
    assertTrue("Missing owner-bound placeholders: $missing", missing.isEmpty())
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun fullWidthEditorKeepsItsOriginAndIdentityWithOneToolbarRow() {
    val width = mutableStateOf(360.dp)
    val fontScale = mutableStateOf(1f)
    showChat(currentViewportWidth = { width.value }, viewportHeight = { 720.dp }, fontScale = { fontScale.value }, useChatShell = true)
    val editor = composerEditor()
    val editorId = editor.fetchSemanticsNode().id
    editor.performClick()
    applyChatImeInsets()

    fun assertToolbarOrder(primaryAction: String) {
      val left =
        listOf("Add attachment", "Permissions", "Model", "Thinking").map { label ->
          composeRule.onNodeWithContentDescription(nativeString(label)).getUnclippedBoundsInRoot()
        }
      val mic =
        composeRule
          .onNode(SemanticsMatcher("dictation control") { it.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString("Dictation") })
          .getUnclippedBoundsInRoot()
      val primary = composeRule.onNodeWithContentDescription(nativeString(primaryAction)).getUnclippedBoundsInRoot()
      (left + listOf(mic, primary)).zipWithNext().forEach { (first, second) ->
        assertTrue("Toolbar actions follow +, permissions, model, effort, mic, primary", first.right <= second.left)
        assertEquals("Toolbar actions stay in one row", first.top.value, second.top.value, 1f)
      }
      assertEquals("The shield starts beside +", left[0].right.value, left[1].left.value, 1f)
      assertEquals("The model starts beside the shield", left[1].right.value, left[2].left.value, 1f)
      assertEquals("Effort stays beside the model", left[2].right.value, left[3].left.value, 1f)
      val modelLabel = composeRule.onNodeWithText("GPT-5.2", useUnmergedTree = true).getUnclippedBoundsInRoot()
      assertEquals("The model label is centered with the toolbar icons", ((primary.top + primary.bottom) / 2).value, ((modelLabel.top + modelLabel.bottom) / 2).value, 1f)
      assertTrue("The complete toolbar stays above the IME", primary.bottom <= 500.dp)
    }

    for ((viewportWidth, scale) in listOf(360.dp to 1f, 320.dp to 1f, 320.dp to 2f)) {
      composeRule.runOnIdle {
        width.value = viewportWidth
        fontScale.value = scale
      }
      editor.performTextReplacement("")
      val surface = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
      assertTrue("The composer shadow has room above the IME", surface.bottom <= 490.dp)
      val empty = editor.getUnclippedBoundsInRoot()
      val hint = composeRule.onNodeWithText(nativeString("Message \$agentName", "Molty"), useUnmergedTree = true)
      val hintBounds = hint.getUnclippedBoundsInRoot()
      val hintLayouts = mutableListOf<TextLayoutResult>()
      hint.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(hintLayouts)) }
      val hintBaseline = hintBounds.top - surface.top + with(composeRule.density) { hintLayouts.single().firstBaseline.toDp() }
      assertTrue("Editor must use the full writing area", empty.right - empty.left >= surface.right - surface.left - 32.dp)

      for ((state, draft) in listOf("empty" to "", "single" to "Message", "two" to "Message\nSecond", "multi" to "Message\nSecond\nThird\nFourth\nFifth\nSixth")) {
        editor.performTextReplacement(draft)
        val bounds = editor.getUnclippedBoundsInRoot()
        val currentSurface = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
        val layouts = mutableListOf<TextLayoutResult>()
        editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val firstBaseline = bounds.top - currentSurface.top + with(composeRule.density) { layouts.single().firstBaseline.toDp() }
        captureComposerProof("${viewportWidth.value.toInt()}-${scale.toInt()}x-$state")
        assertEquals("Hint and draft share the horizontal origin", hintBounds.left.value, bounds.left.value, 1f)
        assertEquals("The top text inset stays stable as the draft grows", (empty.top - surface.top).value, (bounds.top - currentSurface.top).value, 1f)
        assertEquals("The first baseline stays stable relative to the composer", hintBaseline.value, firstBaseline.value, 1f)
        assertEquals("Resizing must retain the same editor", editorId, editor.fetchSemanticsNode().id)
        editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(draft))).assertIsFocused()
        val primaryAction = if (draft.isEmpty()) "Stop" else "Send"
        assertComposerControlsVisible(primaryAction = primaryAction)
        assertToolbarOrder(primaryAction)
        assertTrue("The editor stays above the IME", bounds.bottom <= 500.dp)
      }
    }
  }

  @Test
  @Config(qualifiers = "w1000dp-h1000dp-hdpi")
  fun tabletopEnforcesPixelFloorsAndUsesTranslatedPostInsetBoundsOnce() {
    val width = mutableStateOf(320.dp)
    val height = mutableStateOf(720.dp)
    val scale = mutableStateOf(1f)
    val offset = mutableStateOf(IntOffset(40, 60))
    val direction = mutableStateOf(LayoutDirection.Ltr)
    val folds = mutableStateOf(emptyList<DisplayFeature>())
    showChat(
      viewportHeight = { height.value },
      fontScale = { scale.value },
      useChatShell = true,
      currentViewportWidth = { width.value },
      displayFeatures = { folds.value },
      viewportOffset = { offset.value },
      layoutDirection = { direction.value },
    )
    val editor = composerEditor()
    editor.performClick().performTextReplacement("Pixel floor draft")
    val editorId = editor.fetchSemanticsNode().id

    fun insets(
      top: Int,
      visibleBottom: Int,
    ) {
      composeRule.runOnIdle {
        ViewCompat.dispatchApplyWindowInsets(
          insetView,
          WindowInsetsCompat
            .Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, insetView.height - visibleBottom))
            .setVisible(WindowInsetsCompat.Type.ime(), visibleBottom < insetView.height)
            .build(),
        )
      }
      composeRule.waitForIdle()
    }
    insets(0, insetView.height)
    val initialViewport = chatWindowBounds(composeRule.onNodeWithTag("chat-viewport"))
    assertTrue("The translated fixture must fit inside a stationary full window: $initialViewport, ${insetView.width}x${insetView.height}", initialViewport.right <= insetView.width && initialViewport.bottom <= insetView.height)
    for (font in listOf(1f, 2f)) {
      composeRule.runOnIdle {
        scale.value = font
        folds.value = emptyList()
        height.value = 720.dp
      }
      composeRule.waitForIdle()
      val density = renderedDensity
      val touch = with(density) { 48.dp.roundToPx() }
      val pad = with(density) { 10.dp.roundToPx() }
      val gap = with(density) { 8.dp.roundToPx() }
      val fullLayouts = mutableListOf<TextLayoutResult>()
      editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(fullLayouts)) }
      val fullLineHeight = ceil(fullLayouts.single().getLineBottom(0) - fullLayouts.single().getLineTop(0)).toInt()
      val textInput = fullLayouts.single().layoutInput
      val measurer = TextMeasurer(textInput.fontFamilyResolver, density, textInput.layoutDirection)
      // Use the real font metrics, including nonlinear scaling and the font's minimum line box.
      val projectLine = measurer.measure("Project", style = textInput.style.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Normal)).size.height
      val titleLine = measurer.measure("Chat", style = textInput.style.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)).size.height
      val readerLine = measurer.measure("Reader", style = textInput.style.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)).size.height
      val headerFloor =
        with(density) {
          maxOf(56.dp.roundToPx(), maxOf(projectLine, ceil(13.sp.toPx()).toInt()) + maxOf(titleLine, ceil(19.sp.toPx()).toInt()))
        }
      val readerFloor = maxOf(touch, readerLine, with(density) { ceil(20.sp.toPx()).toInt() })
      val upperFloor = headerFloor + readerFloor + touch + with(density) { 4.dp.roundToPx() } + pad + gap * 2
      val wrapped = measurer.measure("Line one\nLine two", style = textInput.style)
      val wrappedHeight = ceil(wrapped.getLineBottom(0) - wrapped.getLineTop(0)).toInt()
      val lowerFloor =
        with(density) { maxOf(28.dp.roundToPx(), maxOf(fullLineHeight, wrappedHeight, ceil(21.sp.toPx()).toInt()) + 2.dp.roundToPx() * 2) } +
          touch + with(density) { 12.dp.roundToPx() + 8.dp.roundToPx() + 1.dp.roundToPx() } + pad * 2
      val widthFloor = with(density) { 320.dp.roundToPx() }
      for ((upper, lower, paneWidth) in listOf(
        Triple(upperFloor, lowerFloor, widthFloor),
        Triple(upperFloor - 1, lowerFloor, widthFloor),
        Triple(upperFloor, lowerFloor - 1, widthFloor),
        Triple(upperFloor, lowerFloor, widthFloor - 1),
        Triple(upperFloor, lowerFloor, widthFloor),
      )) {
        val top = offset.value.y
        val hinge = Rect(offset.value.x, top + upper, offset.value.x + paneWidth, top + upper + 20)
        composeRule.runOnIdle {
          width.value = with(density) { paneWidth.toDp() }
          height.value = with(density) { (upper + 20 + lower).toDp() }
          folds.value = listOf(testFold(hinge))
        }
        editor.assertIsFocused().assertTextEquals("Pixel floor draft")
        assertEquals(editorId, editor.fetchSemanticsNode().id)
        val bounds = chatWindowBounds(editor)
        val fits = upper >= upperFloor && lower >= lowerFloor && paneWidth >= widthFloor
        if (fits) {
          assertTrue("Equality must allocate the lower plane: font=$font editor=$bounds hinge=$hinge floors=$upperFloor,$lowerFloor", bounds.top >= hinge.bottom)
          assertTrue(chatWindowBounds(readerHeaderControl("Show Sidebar")).bottom <= hinge.top)
          composeRule.onNodeWithTag("chat-transcript-dock-fade").assertDoesNotExist()
          assertTrue("Reserve a real reader band", chatWindowBounds(readerTranscript()).height >= readerFloor)
          assertComposerControlsVisible(primaryAction = "Send")
          val layouts = mutableListOf<TextLayoutResult>()
          editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
          val line = layouts.single()
          assertTrue(
            "The complete real text line fits at the exact floor: font=$font density=$density editor=$bounds textSize=${line.size} line=${line.getLineTop(0)}..${line.getLineBottom(0)} lower=$lowerFloor touch=$touch",
            bounds.height >= ceil(line.getLineBottom(0) - line.getLineTop(0)).toInt(),
          )
          val caret = visibleCaret(editor, line)
          assertTrue("The complete caret fits at equality: $caret in $bounds", caret.top >= 0 && caret.bottom <= bounds.height && caret.left >= 0 && caret.right <= bounds.width)
          val send = chatWindowBounds(composeRule.onNodeWithContentDescription(nativeString("Send")))
          assertTrue("The full target fits at equality", send.height >= touch && send.top >= hinge.bottom && send.bottom <= offset.value.y + with(density) { height.value.roundToPx() })
        } else {
          assertTrue("One physical pixel below a floor must use the larger safe upper pane: font=$font bounds=$bounds hinge=$hinge panes=$upper,$lower,$paneWidth floors=$upperFloor,$lowerFloor,$widthFloor", bounds.bottom <= hinge.top)
        }
      }
    }

    // Independent window-coordinate receipt: the content host moves, while bars/IME stay fixed.
    composeRule.runOnIdle {
      scale.value = 1f
      width.value = with(renderedDensity) { 900.toDp() }
      height.value = with(renderedDensity) { 800.toDp() }
      folds.value = listOf(testFold(Rect(0, 430, insetView.width, 450)))
    }
    insets(100, 700)
    var bounds = chatWindowBounds(editor)
    assertTrue("Do not subtract the IME twice: $bounds", bounds.top >= 450 && bounds.bottom <= 700)
    for (rtl in listOf(LayoutDirection.Rtl, LayoutDirection.Ltr)) {
      composeRule.runOnIdle {
        offset.value = IntOffset(60, 80)
        direction.value = rtl
      }
      bounds = chatWindowBounds(editor)
      assertTrue("Ancestor movement must use this frame's physical origin: $bounds", bounds.left >= 60 && bounds.right <= 960 && bounds.top >= 450 && bounds.bottom <= 700)
      editor.assertIsFocused()
      assertEquals(editorId, editor.fetchSemanticsNode().id)
    }
    insets(100, 470)
    assertTrue("A keyboard leaving no useful lower plane uses the safe upper pane", chatWindowBounds(editor).bottom <= 430)
    editor.assertIsFocused().assertTextEquals("Pixel floor draft")
    insets(100, 700)
    assertTrue(chatWindowBounds(editor).top >= 450)
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "chat",
        buildJsonObject {
          put("sessionKey", JsonPrimitive(controller.sessionKey.value))
          put("runId", JsonPrimitive("android-screenshot-active-run"))
          put("state", JsonPrimitive("error"))
          put("errorMessage", JsonPrimitive(List(40) { "Recoverable tabletop status line ${it + 1}" }.joinToString("\n")))
        }.toString(),
      )
    }
    composeRule.onAllNodesWithText(nativeString("Chat needs attention")).assertCountEquals(1)
    val status = composeRule.onNode(hasScrollAction() and hasAnyDescendant(hasText(nativeString("Chat needs attention"))))
    val statusBounds = chatWindowBounds(status)
    assertTrue("Long status must stay in its bounded upper remainder", statusBounds.bottom <= 430 && statusBounds.height > 0)
    assertTrue("Status cannot consume the reader floor", chatWindowBounds(readerTranscript()).height >= with(renderedDensity) { 48.dp.roundToPx() })
    status.performTouchInput { swipeUp() }
    assertTrue(chatWindowBounds(editor).top >= 450)
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun tabletopKeepsReadingCompositionAndDetailsThroughImeFallback() {
    val folds = mutableStateOf(emptyList<DisplayFeature>())
    withReaderHistory(
      assistantCount = 24,
      viewportWidth = 720.dp,
      viewportHeight = { 720.dp },
      useChatShell = true,
      displayFeatures = { folds.value },
    ) { model ->
      val editor = composerEditor()
      editor.performClick().performTextReplacement("original tail")
      editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(0, 8, false)) }
      val editorId = editor.fetchSemanticsNode().id
      val connection = composeRule.runOnIdle { checkNotNull(insetView.onCreateInputConnection(EditorInfo())) }
      composeRule.runOnIdle { connection.setComposingText("fold", 1) }
      editor.assertTextEquals("fold tail")
      val transcript = readerTranscript()
      val readerId = transcript.fetchSemanticsNode().id
      transcript.performTouchInput { swipeDown() }
      assertTrue(transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
      composeRule.runOnIdle { folds.value = listOf(testFold(Rect(0, 540, insetView.width, 560))) }
      editor.assertIsFocused()
      composeRule.runOnIdle { connection.setComposingText("kept", 1) }
      editor.assertTextEquals("kept tail")
      assertEquals("The live composing range must survive placement, not append a new word", TextRange(4), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
      composeRule.runOnIdle { connection.finishComposingText() }
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      assertEquals(readerId, transcript.fetchSemanticsNode().id)
      assertTrue("Posture must not jump the reading viewport to latest", transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
      jumpToLatestControl().assertIsDisplayed()
      assertTrue(chatWindowBounds(readerHeaderControl("Show Sidebar")).bottom <= 540)
      composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
      val details = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Details")))
      assertTrue(chatWindowBounds(details).top >= 560)
      composeRule.runOnIdle { folds.value = listOf(testFold(Rect(0, 300, insetView.width, 320))) }
      details.assertIsDisplayed()
      composeRule.onAllNodesWithContentDescription(nativeString("Jump to latest")).assertCountEquals(1)
      val owner = model.captureChatShareOwner()
      composeRule.runOnIdle {
        connection.commitText("hidden", 1)
        dispatchHardwareKey(insetView, KeyEvent.KEYCODE_ENTER)
      }
      composeRule.runOnIdle {
        assertEquals("Details keeps the same hidden-input guard after relocation", "kept tail", model.chatComposerState.textDrafts[owner])
        assertFalse(owner in model.chatComposerState.sendStates.value)
      }
      composeRule.runOnIdle { folds.value = listOf(testFold(Rect(0, 540, insetView.width, 560))) }
      applyChatImeInsets()
      assertTrue("Open Details must move into the truthful safe fallback", chatWindowBounds(details).bottom <= 540)
      composeRule.onNodeWithContentDescription(nativeString("Close")).performClick()
      editor.assertIsEnabled().assertTextEquals("kept tail")
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      composeRule.runOnIdle {
        ViewCompat.dispatchApplyWindowInsets(insetView, WindowInsetsCompat.Builder().build())
        folds.value = emptyList()
      }
      editor.performClick()
      composeRule.runOnIdle { dispatchHardwareKey(insetView, KeyEvent.KEYCODE_X) }
      editor.assertTextEquals("kept tailx")
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      assertEquals(readerId, transcript.fetchSemanticsNode().id)
      jumpToLatestControl().assertIsDisplayed().performClick()
      assertEquals(0f, transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
      assertReaderMessageVisible("OpenClaw", "Reader answer 24")
    }
  }

  private fun chatWindowBounds(node: SemanticsNodeInteraction): IntRect {
    val bounds = node.getUnclippedBoundsInRoot()
    val origin = IntArray(2).also(insetView::getLocationInWindow)
    return with(composeRule.density) {
      IntRect(
        bounds.left.roundToPx() + origin[0],
        bounds.top.roundToPx() + origin[1],
        bounds.right.roundToPx() + origin[0],
        bounds.bottom.roundToPx() + origin[1],
      )
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h720dp-mdpi")
  fun latestReplyActionsAndTextClearTheDockWithAndWithoutIme() {
    withReaderHistory(assistantCount = 3, useChatShell = true) {
      val latest = composeRule.onNode(hasContentDescription("OpenClaw") and hasText("Reader answer 3"))
      val composer = composeRule.onNodeWithTag("chat-composer-surface")
      val transcriptId = readerTranscript().fetchSemanticsNode().id

      fun assertClear() {
        val dock = composer.getUnclippedBoundsInRoot()
        val tail = latest.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Resting reply $tail must clear dock $dock and fade", tail.bottom <= dock.top - ChatDockClearance)
        val transcript = readerTranscript()
        assertTrue(transcript.getUnclippedBoundsInRoot().bottom >= dock.bottom)
        assertEquals(transcriptId, transcript.fetchSemanticsNode().id)
        composeRule.onAllNodesWithContentDescription("Reply").assertCountEquals(1)
        composeRule.onNodeWithContentDescription("Reply").assert(hasAnyAncestor(hasText("Reader answer 3")))
        jumpToLatestControl().assertDoesNotExist()
      }
      assertClear()
      val before = composer.getUnclippedBoundsInRoot()
      composerEditor().performClick()
      applyChatImeInsets()
      assertTrue(composer.getUnclippedBoundsInRoot().bottom < before.bottom)
      assertClear()
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h720dp-mdpi")
  fun jumpControlFloatsOverTextWithoutTakingReadingHeight() {
    withReaderHistory(assistantCount = 3, assistantText = { "Reader answer ${it + 1} " + List(400) { "word" }.joinToString(" ") }, useChatShell = true) {
      val composer = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
      val before = readerTranscript().getUnclippedBoundsInRoot()
      jumpToLatestControl().assertDoesNotExist()
      readerTranscript().performTouchInput { swipeDown() }
      val jump = jumpToLatestControl().assertIsDisplayed().getUnclippedBoundsInRoot()
      assertJumpFloatsAboveComposer()
      assertEquals("Jump takes no height from the conversation", before, readerTranscript().getUnclippedBoundsInRoot())
      assertEquals(composer, composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot())

      // Text runs on beside the control; a band cleared for it would be a blank shelf over the composer.
      val viewport = composeRule.onNodeWithTag("chat-viewport")
      val origin = viewport.getUnclippedBoundsInRoot()
      val pixels = viewport.captureToImage().toPixelMap()
      with(composeRule.density) {
        val canvas = pixels[2, (composer.top - origin.top - 40.dp).roundToPx()].luminance()
        val rows = (composer.top - origin.top - 48.dp).roundToPx() until (composer.top - origin.top - ChatDockClearance).roundToPx()
        val columns = 20.dp.roundToPx() until (jump.left - origin.left).roundToPx()
        val inked = rows.count { y -> columns.any { x -> kotlin.math.abs(pixels[x, y].luminance() - canvas) > 0.2f } }
        assertTrue("Lines beside the jump control stay visible: $inked of ${rows.count()} rows", inked >= rows.count() / 4)
      }
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h720dp-mdpi")
  fun replyKeyboardAndJumpTogetherKeepAReadableConversation() {
    withReaderHistory(assistantCount = 24, useChatShell = true) { model ->
      showProgressCard(model, listOf("Inspect the Android layout", "Implement the panel", "Verify the result"))
      composeRule.runOnIdle { model.setChatReplyDraft(ChatReplyTarget("source", "Alex", "**Wave 8** is done"), model.captureChatShareOwner()) }
      composerEditor().performClick()
      composeRule.onNodeWithTag("chat-composer-shared-row").assertDoesNotExist()
      composeRule.onNodeWithText("Wave 8 is done", substring = true).assertIsDisplayed()
      applyChatImeInsets()
      readerTranscript().performTouchInput { swipeDown() }
      val row = composeRule.onNodeWithTag("chat-composer-shared-row").assertIsDisplayed().getUnclippedBoundsInRoot()
      val transcript = readerTranscript().getUnclippedBoundsInRoot()
      assertTrue("The message being answered stays readable: $transcript over $row", row.top - transcript.top >= ChatReadingFloor)
      val jump = jumpToLatestControl().assertIsDisplayed().getUnclippedBoundsInRoot()
      assertTrue("Jump stays off the reply: $jump over $row", jump.bottom <= row.top)
      composeRule.onNodeWithText("Wave 8 is done").assertIsDisplayed()
      composeRule.onNodeWithText("Step 1 of 3").assertIsDisplayed()
      assertTrue(composeRule.onNodeWithTag("chat-progress-pill").getUnclippedBoundsInRoot().let { it.bottom - it.top } >= 48.dp)
      composeRule.onNodeWithContentDescription("Cancel reply").assertIsDisplayed().performClick()
      composeRule.onNodeWithTag("chat-composer-shared-row").assertDoesNotExist()
      composeRule.runOnIdle { assertEquals(null, model.chatReplies[model.captureChatShareOwner()]) }
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h720dp-mdpi")
  fun slashSuggestionsUnderAReplyAndKeyboardLeaveTheReadingFloor() {
    val height = mutableStateOf(640.dp)
    withReaderHistory(assistantCount = 24, viewportHeight = { height.value }, useChatShell = true) { model ->
      showProgressCard(model, listOf("Inspect the Android layout", "Implement the panel"))
      composeRule.runOnIdle {
        controllerFlow<List<ChatCommandEntry>>("_commands").value =
          List(14) { ChatCommandEntry(name = "plugin${it + 1}", description = "Plugin ${it + 1}", textAliases = listOf("/plugin${it + 1}")) }
        model.setChatReplyDraft(ChatReplyTarget("source", "Alex", "Wave 8 is done"), model.captureChatShareOwner())
      }
      composerEditor().performClick()
      composerEditor().performTextReplacement("/plugin")
      applyChatImeInsets()
      val commands = composeRule.onNodeWithTag("chat-slash-commands")
      val modes = mutableSetOf<Boolean>()
      for (paneHeight in (720 downTo 560 step 8).map { it.dp }) {
        composeRule.runOnIdle { height.value = paneHeight }
        composeRule.waitForIdle()
        val compact = composeRule.onAllNodesWithContentDescription(nativeString("Details")).fetchSemanticsNodes().isNotEmpty()
        modes += compact
        // Below this the commands wait in Details instead of covering the conversation.
        if (compact) continue
        val dock = commands.assertIsDisplayed().getUnclippedBoundsInRoot()
        val reader = composeRule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        assertTrue("At $paneHeight the commands keep a usable row: $dock", dock.bottom - dock.top >= 47.dp)
        assertTrue("At $paneHeight the reader keeps its floor: $reader over $dock", dock.top - reader.top >= ChatReadingFloor)
        composeRule.onNodeWithText("Wave 8 is done", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsDisplayed()
      }
      assertEquals("The sweep crosses into compact mode", setOf(true, false), modes)
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun slashSuggestionsWithoutAReplyLeaveTheReadingFloor() =
    assertReadingFloorWithoutReply(
      prepare = { composerEditor().performTextReplacement("/") },
      auxiliary = { composeRule.onNodeWithTag("chat-slash-commands") },
    )

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun noticeWithoutAReplyLeavesTheReadingFloor() =
    assertReadingFloorWithoutReply(
      prepare = { model ->
        composeRule.runOnIdle {
          model.chatComposerState.reportAttachmentNotice(model.captureChatShareOwner(), ChatComposerAttachmentNotice(unidentified = true))
        }
      },
      auxiliary = { composeRule.onNodeWithContentDescription(nativeString("Dismiss attachment warning")) },
    )

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun longDraftWithoutAReplyLeavesTheReadingFloor() = assertReadingFloorWithoutReply(prepare = { composerEditor().performTextReplacement((1..20).joinToString("\n") { "Draft line $it" }) })

  /** Sweeps portrait phones with pills and an open keyboard: the dock gives up its own rows before the reading floor. */
  private fun assertReadingFloorWithoutReply(
    prepare: (MainViewModel) -> Unit,
    auxiliary: (() -> SemanticsNodeInteraction)? = null,
  ) {
    val height = mutableStateOf(640.dp)
    withReaderHistory(assistantCount = 24, viewportHeight = { height.value }, useChatShell = true) { model ->
      showProgressCard(model, listOf("Inspect the Android layout", "Implement the panel"))
      composerEditor().performClick()
      prepare(model)
      applyChatImeInsets(keyboardHeight = 276.dp, statusBarHeight = 24.dp)
      val pill = { composeRule.onNodeWithTag("chat-progress-pill") }
      val content = listOfNotNull(pill, auxiliary)
      val modes = mutableSetOf<Boolean>()
      for (paneHeight in (760 downTo 560 step 8).map { it.dp }) {
        composeRule.runOnIdle { height.value = paneHeight }
        composeRule.waitForIdle()
        val compact = composeRule.onAllNodesWithContentDescription(nativeString("Details")).fetchSemanticsNodes().isNotEmpty()
        modes += compact
        val reader = composeRule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        val composer = composeRule.onNodeWithTag("chat-composer-surface").assertIsDisplayed().getUnclippedBoundsInRoot()
        val dockTop = if (compact) composer.top else content.minOf { it().assertIsDisplayed().getUnclippedBoundsInRoot().top }
        assertTrue("At $paneHeight the reader starts below the status bar: $reader", reader.top >= 24.dp)
        assertTrue("At $paneHeight the composer clears the keyboard: $composer", composer.bottom <= paneHeight - 276.dp)
        val reading = minOf(reader.bottom, dockTop) - reader.top
        assertTrue("At $paneHeight (compact=$compact) only $reading is left to read: $reader over $dockTop", reading >= ChatReadingFloor)
        composerEditor().assertIsDisplayed()
        composeRule.onNodeWithContentDescription(nativeString("Permissions")).assertIsDisplayed()
        if (compact) {
          composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
          content.forEach { it().performScrollTo().assertIsDisplayed() }
          composeRule.onNodeWithContentDescription(nativeString("Close")).performClick()
        }
      }
      assertEquals("The sweep crosses into compact mode", setOf(true, false), modes)
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h720dp-mdpi")
  fun sharedRowKeepsWorkerAndProgressCountsWholeAtPhoneWidth() {
    val scale = mutableStateOf(1f)
    withReaderHistory(assistantCount = 24, fontScale = { scale.value }, useChatShell = true) { model ->
      val key = model.chatSessionKey.value
      showProgressCard(model, List(20) { "Planned item ${it + 1}" }, current = 11)
      val workers = List(12) { runningWorker(key).copy(key = "agent:main:subagent:worker-$it", activeRunIds = listOf("run-$it")) }
      publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"), *workers.toTypedArray())
      composeRule.runOnIdle { model.setChatReplyDraft(ChatReplyTarget("source", "Alex", "Wave 8 is done"), model.captureChatShareOwner()) }
      composerEditor().performClick()
      applyChatImeInsets()

      fun assertWhole(
        text: SemanticsNodeInteraction,
        count: String,
      ) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        text.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val shown = layouts.single()
        assertTrue("The count is on screen: ${shown.layoutInput.text}", count in shown.layoutInput.text)
        assertFalse("No ellipsis in ${shown.layoutInput.text}", shown.isLineEllipsized(0))
        assertTrue("All of ${shown.layoutInput.text} is drawn", shown.multiParagraph.maxIntrinsicWidth <= shown.size.width)
      }
      val worker = nativeString("\$count working", 12)
      for (fontScale in listOf(1f, 1.3f)) {
        composeRule.runOnIdle { scale.value = fontScale }
        composeRule.waitForIdle()
        val row = composeRule.onNodeWithTag("chat-composer-shared-row").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertWhole(composeRule.onNode(hasContentDescription("Step 12 of 20", substring = true) and hasAnyAncestor(hasTestTag("chat-progress-pill")), useUnmergedTree = true), "12")
        assertWhole(composeRule.onNode(hasContentDescription(worker) and hasAnyAncestor(hasTestTag("chat-activity-strip")), useUnmergedTree = true), "12")
        val strip = composeRule.onNodeWithTag("chat-activity-strip")
        assertEquals("The worker pill needs no scrolling", 0f, strip.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue(), 0f)
        val progress =
          composeRule
            .onNodeWithTag("chat-progress-pill")
            .assertIsDisplayed()
            .assertHasClickAction()
            .getUnclippedBoundsInRoot()
        assertTrue("Progress stays inside the row: $progress in $row", progress.right <= row.right)
        val cancel = composeRule.onNodeWithContentDescription("Cancel reply").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Cancel keeps a full target: $cancel", cancel.right - cancel.left >= 48.dp && cancel.right <= strip.getUnclippedBoundsInRoot().left)
      }
      composeRule.onNode(hasContentDescription(worker) and hasClickAction()).performTouchInput { click() }
      composeRule.onNodeWithTag("chat-workers-list").assertIsDisplayed()
      backFromSheet()
      composeRule.onNodeWithContentDescription("Cancel reply").performTouchInput { click() }
      composeRule.runOnIdle { assertEquals(null, model.chatReplies[model.captureChatShareOwner()]) }
    }
  }

  @Test
  fun longPlanScrollsUnderItsTitleAndClose() {
    val viewModel = showChat(viewportHeight = { 640.dp })
    showProgressCard(viewModel, List(40) { "Planned item ${it + 1}" })
    composeRule.onNodeWithContentDescription(nativeString("Expand progress card")).performClick()
    val close = composeRule.onNodeWithText(nativeString("Close"))
    val before = close.assertIsDisplayed().getUnclippedBoundsInRoot()
    composeRule.onNodeWithText("Planned item 40").performScrollTo().assertIsDisplayed()
    assertEquals("Close stays put while the plan scrolls", before, close.assertIsDisplayed().getUnclippedBoundsInRoot())
    composeRule.onNodeWithText("Step 1 of 40 · 0 complete", substring = true).assertIsDisplayed()
  }

  @Test
  fun shortLoadedHistoryDoesNotOfferJumpWhenBothRowsFit() {
    withReaderHistory(assistantCount = 1) {
      assertReaderMessageVisible("You", "Reader prompt")
      assertReaderMessageVisible("OpenClaw", "Reader answer 1")
      val range = readerTranscript().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
      assertEquals("The short transcript starts at its latest edge", 0f, range.value(), 0f)
      assertEquals("The complete short transcript fits without scrolling", 0f, range.maxValue(), 0f)
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
    }
  }

  @Test
  fun confirmedBeginningStaysVisibleWhileRefreshingGatewaySettings() {
    val releaseHistory = CompletableDeferred<Unit>()
    var refreshing = false
    withReaderHistory(
      assistantCount = 1,
      historyReply = { history ->
        if (refreshing) releaseHistory.await()
        JsonObject(history + ("hasMore" to JsonPrimitive(false)))
      },
    ) { model ->
      val beginning = composeRule.onNodeWithText(nativeString("Beginning of conversation"))
      beginning.assertIsDisplayed()
      try {
        composeRule.runOnIdle {
          refreshing = true
          controller.handleGatewayEvent("config.changed", "{}")
        }
        composeRule.waitUntil { model.chatHistoryLoading.value }
        beginning.assertIsDisplayed()
      } finally {
        releaseHistory.complete(Unit)
      }
    }
  }

  @Test
  fun overflowingLoadedHistoryStartsAtLatestAndManualReadingOffersJump() {
    withReaderHistory(assistantCount = 24) {
      val transcript = readerTranscript()
      val before = transcript.getUnclippedBoundsInRoot()
      val initialRange = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
      assertEquals("The overflowing transcript must start at the latest reply", 0f, initialRange.value(), 0f)
      assertTrue("The sibling remains overflowing at the latest edge", initialRange.maxValue() > 0f)
      assertReaderMessageVisible("OpenClaw", "Reader answer 24")
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()

      transcript.performTouchInput { swipeDown() }
      composeRule.waitForIdle()
      assertTrue(
        "Manual reading must move above the latest reply",
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
      )
      assertJumpFloatsAboveComposer()
      jumpToLatestControl().performClick()
      composeRule.waitForIdle()

      assertReaderMessageVisible("OpenClaw", "Reader answer 24")
      val range = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
      assertEquals("Jump reaches the latest edge", 0f, range.value(), 0f)
      assertTrue("The sibling remains overflowing after Jump", range.maxValue() > 0f)
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
      val after = transcript.getUnclippedBoundsInRoot()
      assertEquals("Using Jump does not change the transcript viewport", before, after)
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun compactReaderJumpsToRefreshedLatestAfterDetailsClose() {
    val height = mutableStateOf(720.dp)
    val additionalMessages = MutableStateFlow<List<String>>(emptyList())
    withReaderHistory(
      assistantCount = 24,
      viewportWidth = 720.dp,
      viewportHeight = { height.value },
      useChatShell = true,
      additionalAssistantMessages = { additionalMessages.value },
    ) { model ->
      val editor = composerEditor()
      editor.performTextReplacement("Reader draft")
      val editorId = editor.fetchSemanticsNode().id
      val transcript = readerTranscript()
      val readerId = transcript.fetchSemanticsNode().id
      transcript.performTouchInput { swipeDown() }
      composeRule.waitForIdle()
      assertTrue(
        "Manual reading must move away from latest before opening Details",
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
      )
      assertJumpFloatsAboveComposer()
      applyChatImeInsets()
      composeRule.runOnIdle { height.value = 440.dp }
      val control = jumpToLatestControl().assertIsDisplayed().assertIsEnabled()
      val jump = control.fetchSemanticsNode().boundsInRoot
      val input = composeRule.onNodeWithTag("chat-composer-surface").fetchSemanticsNode().boundsInRoot
      assertTrue("Jump clears the composer while typing", jump.bottom <= input.top)
      composeRule.onNodeWithContentDescription(nativeString("Details")).assertIsDisplayed().performClick()

      val detailsPane = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Details"))
      val compactViewport = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
      composeRule.runOnIdle { height.value = 720.dp }
      composeRule.waitForIdle()
      val grownViewport = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
      assertTrue(
        "The same viewport must grow while Details remains open",
        grownViewport.bottom - grownViewport.top > compactViewport.bottom - compactViewport.top,
      )
      composeRule.onNode(detailsPane).assertIsDisplayed()
      for (label in listOf("Show Sidebar", "Chat actions")) {
        val control = hasContentDescription(nativeString(label)) and hasClickAction() and hasAnyAncestor(hasTestTag("chat-viewport"))
        composeRule.onAllNodes(control).assertCountEquals(1)
        composeRule
          .onNode(control)
          .assertIsDisplayed()
          .assertIsEnabled()
          .assert(hasAnyAncestor(detailsPane))
      }
      assertEquals("Growth must retain the same reader", readerId, transcript.fetchSemanticsNode().id)

      val newest = "Reader newest after refresh"
      composeRule.runOnIdle { additionalMessages.value = listOf(newest) }
      readerHeaderControl("Chat actions").performClick()
      composeRule.onNode(hasText(nativeString("Refresh chat")) and hasClickAction()).performClick()
      composeRule.waitUntil {
        composeRule.runOnIdle {
          !model.chatHistoryLoading.value &&
            model.chatMessages.value
              .last()
              .content
              .any { it.text == newest }
        }
      }
      composeRule.onNode(detailsPane).assertIsDisplayed()
      composeRule.onNodeWithContentDescription(nativeString("Close")).assertIsDisplayed().performClick()
      jumpToLatestControl().assertIsDisplayed().performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithText(nativeString("Details")).assertDoesNotExist()
      editor.assertIsEnabled().assertTextEquals("Reader draft")
      assertEquals("Jump must retain the same editor", editorId, editor.fetchSemanticsNode().id)
      assertEquals("Refresh and Jump must retain the same reader", readerId, transcript.fetchSemanticsNode().id)
      for (label in listOf("Show Sidebar", "Chat actions")) {
        val control = hasContentDescription(nativeString(label)) and hasClickAction() and hasAnyAncestor(hasTestTag("chat-viewport"))
        composeRule.onAllNodes(control).assertCountEquals(1)
        assertReaderHeaderControl(label)
      }
      assertReaderMessageVisible("OpenClaw", newest)
      assertEquals(
        "Jump reaches the refreshed latest edge",
        0f,
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(),
        0f,
      )
      composeRule.runOnIdle { height.value = 440.dp }
      composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
      jumpToLatestControl().assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Close")).performClick()
    }
  }

  @Test
  fun expandingTheOnlyLoadedUserPromptOffersJumpWithoutPriorScrolling() {
    val head = "The original user prompt starts here."
    val tail = "The original user prompt ends here."
    val prompt = (listOf(head) + List(40) { "Original user paragraph ${it + 1}." } + tail).joinToString("\n\n")
    withReaderHistory(assistantCount = 0, userText = prompt) { model ->
      val transcript = readerTranscript()
      val viewport = transcript.getUnclippedBoundsInRoot()
      val range = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
      assertEquals("The unchanged loaded prompt starts at the live edge", 0f, range.value(), 0f)
      jumpToLatestControl().assertDoesNotExist()
      val viewAll = composeRule.onNode(hasText(nativeString("View all")) and hasClickAction())
      val button = viewAll.assertIsDisplayed().assertIsEnabled().getUnclippedBoundsInRoot()
      assertTrue(
        "View all must already be wholly visible without any preparatory scroll",
        button.left >= viewport.left && button.right <= viewport.right && button.top >= viewport.top && button.bottom <= viewport.bottom,
      )

      // The disclosure is the first reader action; a preceding drag would hide this premise.
      viewAll.performClick()
      composeRule.waitForIdle()
      assertEquals(1, model.chatMessages.value.size)
      assertEquals(
        prompt,
        model.chatMessages.value
          .single()
          .content
          .mapNotNull { it.text }
          .joinToString("\n"),
      )
      assertEquals(0, model.pendingRunCount.value)
      assertTrue(model.chatStreamingAssistant.value?.text == null)
      val beginning = readerMarkerBounds(head, speaker = "You")
      val ending = readerMarkerBounds(tail, speaker = "You")
      assertTrue(
        "Actual disclosure must reveal the first prompt glyphs",
        beginning.left >= viewport.left && beginning.right <= viewport.right && beginning.top >= viewport.top && beginning.bottom <= viewport.bottom,
      )
      assertTrue("The expanded prompt's ending must now be below the viewport", ending.top > viewport.bottom)
      assertTrue(
        "BringIntoView must actually move the transcript away from latest",
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
      )
      assertJumpFloatsAboveComposer()
      jumpToLatestControl().performClick()
      composeRule.waitForIdle()
      val restoredEnding = readerMarkerBounds(tail, speaker = "You")
      assertTrue(
        "The actual Jump callback must reveal the prompt's ending",
        restoredEnding.left >= viewport.left && restoredEnding.right <= viewport.right && restoredEnding.top >= viewport.top && restoredEnding.bottom <= viewport.bottom,
      )
      assertEquals(0f, transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
      jumpToLatestControl().assertDoesNotExist()
      assertEquals("Disclosure and Jump preserve the transcript viewport", viewport, transcript.getUnclippedBoundsInRoot())
    }
  }

  @Test
  fun tallLatestRowOffersJumpWhenItsTailIsBelowTheViewport() {
    val head = "Latest reply starts here."
    val tail = "Latest reply ends here."
    val reply = (listOf(head) + List(40) { "Reader paragraph ${it + 1}." } + tail).joinToString("\n\n")
    withReaderHistory(assistantCount = 1, assistantText = { reply }) {
      val transcript = readerTranscript()
      val viewport = transcript.getUnclippedBoundsInRoot()
      val root = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
      assertTrue(
        "Fixture precondition: the transcript viewport must be fully visible: $viewport within $root",
        viewport.left >= root.left && viewport.right <= root.right && viewport.top >= root.top && viewport.bottom <= root.bottom,
      )
      val replyNode = composeRule.onNode(hasContentDescription(nativeString("OpenClaw")) and hasText(tail))
      val atLatest = replyNode.getUnclippedBoundsInRoot()
      assertTrue(
        "Fixture precondition: one actual latest row must exceed the viewport: $atLatest versus $viewport",
        atLatest.bottom - atLatest.top > viewport.bottom - viewport.top,
      )
      val beginning = readerMarkerBounds(head)
      assertTrue(
        "Fixture precondition: the tall reply's beginning must be above the viewport at latest: $beginning versus $viewport",
        beginning.bottom < viewport.top,
      )

      fun assertTailVisible() {
        val ending = readerMarkerBounds(tail)
        val composer = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
        assertTrue(viewport.bottom >= composer.bottom)
        assertTrue("The latest glyph stays above the fade", ending.bottom <= composer.top - 24.dp)
        assertTrue(
          "The actual ending glyphs must be fully inside the transcript: $ending within $viewport",
          ending.left >= viewport.left && ending.right <= viewport.right && ending.top >= viewport.top && ending.bottom <= viewport.bottom,
        )
      }
      assertTailVisible()
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()

      transcript.performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.75f, durationMillis = 1_000) }
      composeRule.waitForIdle()
      val whileReading = replyNode.getUnclippedBoundsInRoot()
      val hiddenEnding = readerMarkerBounds(tail)
      assertTrue(
        "Fixture precondition: the same latest row must still intersect the viewport: $whileReading versus $viewport",
        whileReading.top < viewport.bottom && whileReading.bottom > viewport.top,
      )
      assertTrue(
        "Fixture precondition: the ending must now be below the viewport: $hiddenEnding versus $viewport",
        hiddenEnding.top > viewport.bottom,
      )
      assertJumpFloatsAboveComposer()
      jumpToLatestControl().performClick()
      composeRule.waitForIdle()
      assertTailVisible()
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
      assertEquals("Reading and Jump keep the same transcript viewport", viewport, transcript.getUnclippedBoundsInRoot())
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h1000dp-420dpi")
  fun growingViewportHidesJumpWhenTheSameLoadedHistoryFits() {
    val assistantCount = 6
    val viewportHeight = mutableStateOf(400.dp)
    withReaderHistory(assistantCount = assistantCount, viewportHeight = { viewportHeight.value }) {
      val transcript = readerTranscript()
      val before = transcript.getUnclippedBoundsInRoot()
      transcript.performTouchInput { swipeDown() }
      composeRule.waitForIdle()
      assertTrue(
        "The smaller viewport must hide newer replies",
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
      )
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertIsDisplayed()

      composeRule.runOnIdle { viewportHeight.value = 940.dp }
      composeRule.waitForIdle()

      val after = transcript.getUnclippedBoundsInRoot()
      assertTrue("Resizing grows the actual transcript viewport", after.bottom - after.top > before.bottom - before.top)
      assertReaderMessageVisible("You", "Reader prompt")
      for (index in 1..assistantCount) {
        assertReaderMessageVisible("OpenClaw", "Reader answer $index")
      }
      val range = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
      assertEquals("The resized transcript reaches its latest edge", 0f, range.value(), 0f)
      assertEquals("The same complete history fits after resizing", 0f, range.maxValue(), 0f)
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
    }
  }

  @Test
  @Config(qualifiers = "w1000dp-h800dp-mdpi")
  @SuppressLint("RestrictedApi")
  fun chatActionsNativeWindowStaysInTheAnchorFoldPane() {
    val fold = testFold(Rect(490, 0, 510, 800))
    WindowInfoTracker.overrideDecorator(
      object : WindowInfoTrackerDecorator {
        override fun decorate(tracker: WindowInfoTracker): WindowInfoTracker =
          object : WindowInfoTracker by tracker {
            override fun windowLayoutInfo(activity: Activity): Flow<WindowLayoutInfo> =
              flow {
                emit(WindowLayoutInfo(listOf(fold)))
                awaitCancellation()
              }
          }
      },
    )
    try {
      showChat(viewportWidth = 490.dp, viewportHeight = { 640.dp })
      composeRule.runOnIdle {
        val published = runBlocking { WindowInfoTracker.getOrCreate(chatActivity).windowLayoutInfo(chatActivity).first() }
        assertEquals(listOf(fold), published.displayFeatures)
      }
      readerHeaderControl("Chat actions").performClick()
      composeRule.onNode(hasText(nativeString("Refresh chat")) and hasClickAction()).assertIsDisplayed()
      composeRule.onNode(isPopup()).assertDoesNotExist()
      val dialog = composeRule.runOnIdle { ShadowDialog.getLatestDialog() as ComponentDialog }
      val bounds = effortSheetSurfaceBounds(dialog, renderedPopoverColor)
      assertTrue("Chat actions $bounds must stay left of the fold", bounds.left >= 0 && bounds.right <= fold.bounds.left)
    } finally {
      WindowInfoTracker.reset()
    }
  }

  @Test
  fun readerKeepsSidebarActionsAndJumpReachableAtLargeFont() {
    var sidebarRequests = 0
    withReaderHistory(
      assistantCount = 24,
      viewportWidth = 320.dp,
      fontScale = { 2f },
      onOpenSidebar = { sidebarRequests += 1 },
    ) {
      val transcript = readerTranscript()
      val before = transcript.getUnclippedBoundsInRoot()
      transcript.performTouchInput { swipeDown() }
      composeRule.waitForIdle()
      assertTrue(
        "Manual reading must move above the latest reply",
        transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
      )
      assertJumpFloatsAboveComposer()
      val controls = listOf("Show Sidebar", "Chat actions").map(::assertReaderHeaderControl)
      val sidebar = controls.first()
      controls.drop(1).forEach { bounds ->
        assertEquals(
          "Header actions stay on the sidebar's row",
          (sidebar.top.value + sidebar.bottom.value) / 2,
          (bounds.top.value + bounds.bottom.value) / 2,
          1f,
        )
      }
      controls.zipWithNext().forEach { (left, right) ->
        assertTrue("Header touch targets stay disjoint: $left and $right", left.right <= right.left)
      }

      readerHeaderControl("Show Sidebar").performClick()
      composeRule.runOnIdle { assertEquals("The sidebar action remains reachable", 1, sidebarRequests) }
      jumpToLatestControl().performClick()
      composeRule.waitForIdle()
      assertReaderMessageVisible("OpenClaw", "Reader answer 24")
      composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
      assertEquals("Changing header actions keeps the same transcript viewport", before, transcript.getUnclippedBoundsInRoot())

      readerHeaderControl("Chat actions").performClick()
      composeRule
        .onNode(hasText(nativeString("Refresh chat")) and hasClickAction())
        .assertIsDisplayed()
        .assertIsEnabled()
        .performClick()
      composeRule.waitForIdle()
      composeRule.onNode(isPopup()).assertDoesNotExist()
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h1000dp-420dpi")
  fun nearFittingHistoryRetiresJumpAfterRepeatedViewportChanges() {
    val assistantCount = 6
    val viewportHeight = mutableStateOf(940.dp)
    withReaderHistory(assistantCount = assistantCount, viewportHeight = { viewportHeight.value }) {
      val transcript = readerTranscript()
      val contentSpan = assertReaderHistoryFits(assistantCount)
      val initialMessages = controller.messages.value
      val initialRoot = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
      val initialViewport = transcript.getUnclippedBoundsInRoot()
      val composer = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
      val chrome = (initialRoot.bottom - initialRoot.top) - (composer.top - ChatDockClearance - initialViewport.top)
      val targetHeight = chrome + contentSpan + 24.dp
      assertTrue(
        "The measured near-fit target must leave room for a smaller starting viewport: $targetHeight",
        targetHeight - 96.dp > chrome && targetHeight < initialRoot.bottom - initialRoot.top,
      )

      repeat(2) { cycle ->
        composeRule.runOnIdle { viewportHeight.value = targetHeight - 96.dp }
        composeRule.waitForIdle()
        val beforeRange = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("Cycle $cycle starts with actual overflow", beforeRange.maxValue() > 0f)
        val beforeSwipe = beforeRange.value()
        transcript.performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        val afterSwipe = transcript.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue(
          "Cycle $cycle gesture must move away from latest: $beforeSwipe to $afterSwipe",
          afterSwipe > beforeSwipe && afterSwipe > 0f,
        )
        composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertIsDisplayed()

        composeRule.runOnIdle { viewportHeight.value = targetHeight }
        composeRule.waitForIdle()
        val root = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
        val calibratedSpare = (root.bottom - root.top) - chrome - contentSpan
        assertTrue(
          "Cycle $cycle must reach the measured near-fit band: $calibratedSpare",
          calibratedSpare > 0.dp && calibratedSpare < 56.dp,
        )
        val measuredSpan = assertReaderHistoryFits(assistantCount)
        val viewport = transcript.getUnclippedBoundsInRoot()
        val dock = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
        val actualSpare = (dock.top - ChatDockClearance - viewport.top) - measuredSpan
        assertTrue(
          "Cycle $cycle leaves positive space smaller than the former jump strip: $actualSpare",
          actualSpare > 0.dp && actualSpare < 56.dp,
        )
        assertEquals("Only the viewport changes during cycle $cycle", initialMessages, controller.messages.value)
      }
    }
  }

  @Test
  fun slashSuggestionsKeepEditorAndSendVisibleAndLastSuggestionReachable() {
    showChat()
    val editor = composerEditor()
    editor.performTextReplacement("/")
    editor.assertTextEquals("/")

    assertComposerControlsVisible(primaryAction = "Send")
    val sidebar = composeRule.onNodeWithContentDescription(nativeString("Show Sidebar")).assertIsDisplayed()
    val lastSuggestion = scrollToSlashCommand("/loop").assertIsDisplayed()
    sidebar.assertIsDisplayed()
    assertComposerControlsVisible(primaryAction = "Send")
    lastSuggestion.performClick()
    editor.assertTextEquals("/loop ")
    assertComposerControlsVisible(primaryAction = "Send")
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun shortPanesWithAnAttachmentKeepSlashCommandsReachable() =
    assertAuxiliaryReachableInShortPanes(
      prepare = { composerEditor().performTextReplacement("/") },
      auxiliary = { composeRule.onNodeWithTag("chat-slash-commands") },
    )

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun shortPanesWithAnAttachmentKeepWarningsReachable() =
    assertAuxiliaryReachableInShortPanes(
      prepare = { model ->
        composeRule.runOnIdle {
          model.chatComposerState.reportAttachmentNotice(model.captureChatShareOwner(), ChatComposerAttachmentNotice(unidentified = true))
        }
      },
      auxiliary = { composeRule.onNodeWithContentDescription(nativeString("Dismiss attachment warning")) },
    )

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun shortPanesWithAnAttachmentKeepTheOpenPlanReachable() =
    assertAuxiliaryReachableInShortPanes(
      prepare = { model ->
        showProgressCard(model, List(6) { "Short pane step ${it + 1}" })
      },
      auxiliary = { composeRule.onNodeWithTag("chat-progress-pill") },
    )

  /** Sweeps the pane through the compact boundary: content is either usable in place or behind Details, never gone. */
  private fun assertAuxiliaryReachableInShortPanes(
    prepare: (MainViewModel) -> Unit,
    auxiliary: () -> SemanticsNodeInteraction,
  ) {
    val height = mutableStateOf(720.dp)
    val fontScale = mutableStateOf(1f)
    val model = showChat(viewportWidth = 320.dp, viewportHeight = { height.value }, fontScale = { fontScale.value })
    val owner = model.captureChatShareOwner()
    composeRule.runOnIdle {
      model.chatComposerState.addAttachments(owner, listOf(PendingAttachment(id = "note", fileName = "note.txt", mimeType = "text/plain", base64 = "SGVsbG8=")))
    }
    prepare(model)
    val details = nativeString("Details")
    for (scale in listOf(1f, 2f)) {
      val modes = mutableSetOf<Boolean>()
      for (paneHeight in listOf(232.dp) + (240..560 step 8).map { it.dp }) {
        composeRule.runOnIdle {
          fontScale.value = scale
          height.value = paneHeight
        }
        composeRule.waitForIdle()
        val pane = "320x${paneHeight.value.toInt()}dp at ${scale}x"
        assertComposerControlsVisible(primaryAction = "Send")
        val compact = composeRule.onAllNodesWithContentDescription(details).fetchSemanticsNodes().isNotEmpty()
        modes += compact
        if (paneHeight == 232.dp) assertTrue("$pane must offer Details", compact)
        if (compact) {
          composeRule.onNodeWithContentDescription(details).performClick()
          auxiliary().performScrollTo().assertIsDisplayed()
          // performScrollTo would move only the strip's own row; the Details page scrolls it into view.
          composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasContentDescription(nativeString("Remove attachment"))))
            .performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, 10_000f)) }
          composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).assertIsDisplayed()
          composeRule.onNodeWithContentDescription(nativeString("Close")).performClick()
        } else {
          val visible = auxiliary().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
          assertTrue("$pane leaves only $visible for auxiliary content", visible.height >= 32f)
          val attachment = composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).assertIsDisplayed().getUnclippedBoundsInRoot()
          val transcript = composeRule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
          val reading = minOf(visible.top, attachment.top.value) - transcript.top.value
          assertTrue("$pane leaves only $reading to read", reading >= ChatReadingFloor.value)
        }
      }
      assertEquals("The sweep at ${scale}x must cross the compact boundary", setOf(true, false), modes)
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun narrowLargeTextModelChipShowsItsIconInsteadOfAnUnreadableFragment() {
    val height = mutableStateOf(640.dp)
    val fontScale = mutableStateOf(1f)
    showChat(viewportWidth = 320.dp, viewportHeight = { height.value }, fontScale = { fontScale.value })
    composerEditor().performTextReplacement("Draft")
    composeRule.onNodeWithTag("chat-model-icon", useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithText("GPT-5.2", useUnmergedTree = true).assertIsDisplayed()

    composeRule.runOnIdle { fontScale.value = 2f }
    for (paneHeight in listOf(640.dp, 200.dp)) {
      composeRule.runOnIdle { height.value = paneHeight }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("chat-model-icon", useUnmergedTree = true).assertIsDisplayed()
      composeRule
        .onNodeWithContentDescription(nativeString("Model"))
        .assertHasClickAction()
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "GPT-5.2"))
      assertComposerControlsVisible(primaryAction = "Send")
    }
  }

  @Test
  fun longSlashListScrollsInsideItsBoundedPanelToTheLastCommand() {
    showChat()
    composeRule.runOnIdle {
      controllerFlow<List<ChatCommandEntry>>("_commands").value =
        List(14) { ChatCommandEntry(name = "plugin${it + 1}", description = "Plugin ${it + 1}", textAliases = listOf("/plugin${it + 1}")) }
    }
    val editor = composerEditor()
    editor.performTextReplacement("/plugin")
    val panel = composeRule.onNodeWithTag("chat-slash-commands").assertIsDisplayed()
    val bounds = panel.getUnclippedBoundsInRoot()
    assertTrue("The panel stays bounded: $bounds", bounds.bottom - bounds.top <= 240.dp)

    panel.performScrollToNode(hasText("/plugin14"))
    composeRule.onNodeWithText("/plugin14").assertIsDisplayed()
    assertComposerControlsVisible(primaryAction = "Send")
    // A narrower query is a new list and must not inherit the old scroll offset.
    editor.performTextReplacement("/plugin1")
    composeRule.onNode(hasText("/plugin1") and hasAnyAncestor(hasTestTag("chat-slash-commands"))).assertIsDisplayed()
    panel.performScrollToNode(hasText("/plugin14"))
    composeRule.onNodeWithText("/plugin14").performClick()
    editor.assertTextEquals("/plugin14")
  }

  @Test
  fun thinkingLevelRemainsAccessibleOnItsGaugeAtLargeText() {
    val font = mutableStateOf(1f)
    showChat(fontScale = { font.value })
    openComposer()
    composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).assertIsDisplayed()
    assertComposerControlsVisible()
    composeRule.runOnIdle { font.value = 2f }
    composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).assertIsDisplayed()
    assertComposerControlsVisible()
  }

  @Test
  fun thinkingLabelsAreShortForKnownLevelsAndKeepGatewayNames() {
    val options = listOf("minimal", "medium", "adaptive", "high").map { ChatThinkingLevelOption(it, it) } + ChatThinkingLevelOption("low", "Swift")

    assertEquals(
      listOf("Min", "Med", "Auto", "High", "Swift", "Off", "Custom"),
      listOf("minimal", "medium", "adaptive", "high", "low", "", "custom").map { chatThinkingShortLabel(it, options) },
    )
  }

  @Test
  @Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
  fun slashNameSuggestionsCloseWhenEditingArgumentsAndReturnForTheCommandToken() {
    val model = showChat(viewportHeight = { 800.dp })
    val owner = model.captureChatShareOwner()
    val editor = composerEditor()
    editor.performTextReplacement("/lo")
    composeRule.waitForIdle()
    val suggestion = composeRule.onNodeWithText("/loop")
    suggestion.assertIsDisplayed()
    suggestion.performClick()
    composeRule.waitForIdle()

    editor.assertTextEquals("/loop ")
    suggestion.assertDoesNotExist()
    val draft = "/loop 5m check the build"
    editor.performTextReplacement(draft)
    composeRule.waitForIdle()
    editor.assertTextEquals(draft)
    suggestion.assertDoesNotExist()
    composeRule.onNodeWithText(nativeString("No commands found")).assertDoesNotExist()
    assertComposerControlsVisible(primaryAction = "Send")
    composeRule.runOnIdle {
      assertEquals(draft, model.chatComposerState.textDrafts[owner])
      assertFalse(owner in model.chatComposerState.sendStates.value)
    }

    editor.performTextReplacement("/lo")
    composeRule.waitForIdle()
    suggestion.assertIsDisplayed()
    editor.assertTextEquals("/lo")
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun compactDetailsSlashSelectionClosesAndCompletesTheSameEditorWithoutSending() {
    val height = mutableStateOf(720.dp)
    val requests = ConcurrentLinkedQueue<String>()
    withReaderHistory(
      assistantCount = 1,
      viewportWidth = 720.dp,
      viewportHeight = { height.value },
      useChatShell = true,
      onRequest = { requests.add(it) },
    ) { model ->
      val editor = composerEditor()
      editor.performClick().performTextReplacement("/")
      val editorId = editor.fetchSemanticsNode().id
      val owner = model.captureChatShareOwner()
      applyChatImeInsets()
      composeRule.runOnIdle { height.value = 360.dp }
      composeRule.onNodeWithContentDescription(nativeString("Details")).assertIsDisplayed().performClick()
      val suggestion = scrollToSlashCommand("/loop")
      composeRule
        .onNode(
          SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyDescendant(hasContentDescription(nativeString("Chat actions"))) and hasAnyDescendant(hasText("/loop")),
        ).performTouchInput { swipeUp() }
      suggestion.assertIsDisplayed().performClick()

      composeRule.onNodeWithText(nativeString("Details")).assertDoesNotExist()
      editor.assertIsDisplayed().assertIsEnabled().assertTextEquals("/loop ")
      assertEquals("Completion must retain the same editor", editorId, editor.fetchSemanticsNode().id)
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsDisplayed().assertIsEnabled()
      composeRule.runOnIdle {
        assertEquals("/loop ", model.chatComposerState.textDrafts[owner])
        assertFalse("Selecting a command must not send it", "chat.send" in requests)
        assertFalse("Selecting a command must not begin send admission", owner in model.chatComposerState.sendStates.value)
      }
    }
  }

  @Test
  fun activeRunKeepsNewTextSendableAndRestoresStopForAnEmptyDraft() {
    showChat()
    assertTrue("The fixture must have an active run", controller.pendingRunCount.value > 0)
    val editor = composerEditor()
    listOf("hello", "/help", "/unknown").forEach { input ->
      editor.performTextReplacement(input)
      editor.assertTextEquals(input)
      assertComposerControlsVisible(primaryAction = "Send")
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled()
      assertTrue("Typing must not end the active run", controller.pendingRunCount.value > 0)
    }
    editor.performTextReplacement("")
    assertComposerControlsVisible(primaryAction = "Stop")
    composeRule.onNodeWithContentDescription(nativeString("Send")).assertDoesNotExist()
  }

  @Test
  fun physicalEnterPreservesTheDraftDuringTalkWithAnActiveRun() {
    assertPhysicalEnterDuringActiveRun(talkActive = true, expectedSends = 0)
  }

  @Test
  fun talkMicrophoneMuteStaysAccessibleAlongsideEndTalkAndStop() {
    val model = showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp }, talkActive = true)
    openComposer()
    assertComposerControlsVisible(talkActive = true)
    captureComposerProof("talk-microphone-on")
    composeRule.onNodeWithContentDescription(nativeString("Mute microphone")).assertIsDisplayed().performClick()
    composeRule.runOnIdle { assertTrue(model.talkMicrophoneMuted.value) }
    composeRule
      .onNodeWithContentDescription(nativeString("Unmute microphone"))
      .assertIsDisplayed()
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Microphone muted")))
    composeRule.onNodeWithText(nativeString("Talk · Microphone muted")).assertIsDisplayed()
    assertComposerControlsVisible(talkActive = true)
    captureComposerProof("talk-microphone-muted")
    composeRule.onNodeWithContentDescription(nativeString("Unmute microphone")).performClick()
    composeRule.runOnIdle { assertFalse(model.talkMicrophoneMuted.value) }
    composeRule.onNodeWithContentDescription(nativeString("Mute microphone")).assertIsDisplayed()
  }

  @Test
  fun physicalEnterSendsTheDraftDuringANonTalkActiveRun() {
    assertPhysicalEnterDuringActiveRun(talkActive = false, expectedSends = 1)
  }

  @Test
  fun talkProviderFailureStaysDismissedAfterLeavingChatAndNewFailuresRemainVisible() {
    val chatVisible = mutableStateOf(true)
    val viewModel = showChat(useChatShell = true, chatVisible = { chatVisible.value })
    val message = "Realtime provider authentication failed. Check the provider credentials and try again."
    composeRule.runOnIdle {
      val getter = NodeRuntime::class.java.getDeclaredMethod("getTalkMode")
      getter.isAccessible = true
      val manager = getter.invoke(runtime) as TalkModeManager
      manager.stopAllCapture(failure = verbatimText(message))
    }
    composeRule.waitUntil {
      composeRule.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty()
    }
    assertFalse(viewModel.talkModeEnabled.value)
    composeRule.mainClock.advanceTimeBy(6_000)
    composeRule.onNodeWithText(message).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("OK")).performClick()
    composeRule.onNodeWithText(message).assertDoesNotExist()
    // Navigation removes Chat from composition while the runtime retains its status.
    composeRule.runOnIdle { chatVisible.value = false }
    composeRule.waitForIdle()
    composeRule.runOnIdle { chatVisible.value = true }
    composeRule.onNodeWithText(message).assertDoesNotExist()
    composeRule.runOnIdle {
      val getter = NodeRuntime::class.java.getDeclaredMethod("getTalkMode")
      getter.isAccessible = true
      val manager = getter.invoke(runtime) as TalkModeManager
      manager.stopAllCapture(failure = verbatimText(message))
    }
    composeRule.waitUntil {
      composeRule.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText(message).assertIsDisplayed()
  }

  @Test
  fun dismissingSetupDoesNotAcknowledgeAnUnseenTalkFailure() {
    val viewModel = showChat(useChatShell = true)
    val setup = "Configure a Realtime Talk provider on the Gateway"
    val failure = "Realtime provider authentication failed. Check the provider credentials and try again."
    composeRule.runOnIdle { viewModel.showTalkSetupMessage(verbatimText(setup)) }
    val setupDismiss =
      checkNotNull(
        composeRule
          .onNodeWithText(nativeString("OK"))
          .fetchSemanticsNode()
          .config[SemanticsActions.OnClick]
          .action,
      )

    // A failure may arrive after the setup dialog was drawn, but before its OK tap is handled.
    composeRule.runOnIdle {
      val getter = NodeRuntime::class.java.getDeclaredMethod("getTalkMode")
      getter.isAccessible = true
      val manager = getter.invoke(runtime) as TalkModeManager
      manager.stopAllCapture(failure = verbatimText(failure))
      assertTrue(setupDismiss())
    }
    composeRule.onNodeWithText(failure).assertIsDisplayed()
  }

  @Test
  fun missingTalkProviderShowsPersistentSetupMessageWithoutStartingCapture() {
    val permission = Manifest.permission.RECORD_AUDIO
    val permissionWasGranted = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    shadowOf(app).grantPermissions(permission)
    try {
      val chatVisible = mutableStateOf(true)
      val viewModel = showChat(useChatShell = true, chatVisible = { chatVisible.value })
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
        @Suppress("UNCHECKED_CAST")
        val readiness =
          NodeRuntime::class.java
            .getDeclaredField("_talkSetupReadiness")
            .apply { isAccessible = true }
            .get(runtime) as MutableStateFlow<GatewayTalkSetupReadiness>
        readiness.value =
          readiness.value.copy(
            realtimeTalk =
              GatewayTalkSetupState.NeedsSetup(
                GatewayTalkSetupIssue.Targeted(GatewayTalkSetupTargetIssue.ConfigureProvider),
              ),
          )
      }
      composeRule.onNodeWithContentDescription(nativeString("Start Talk")).performClick()
      composeRule.mainClock.advanceTimeBy(6_000)
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertIsDisplayed()
      assertFalse(viewModel.talkModeEnabled.value)
      composeRule.runOnIdle { chatVisible.value = false }
      composeRule.waitForIdle()
      composeRule.runOnIdle { chatVisible.value = true }
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertIsDisplayed()
      val secondGatewayId = "talk-setup-second-gateway"
      composeRule.runOnIdle {
        prefs.gatewayRegistry.upsert(
          GatewayRegistryEntry(
            stableId = secondGatewayId,
            kind = GatewayRegistryEntryKind.MANUAL,
            name = "Second gateway",
          ),
        )
        prefs.gatewayRegistry.setActive(secondGatewayId)
      }
      composeRule.waitUntil {
        viewModel.activeGatewayStableId.value == secondGatewayId && viewModel.pendingTalkSetupMessage.value == null
      }
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Start Talk")).performClick()
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("OK")).performClick()
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Start Talk")).performClick()
      composeRule.onNodeWithText("Configure a Realtime Talk provider on the Gateway").assertIsDisplayed()
    } finally {
      if (!permissionWasGranted) shadowOf(app).denyPermissions(permission)
    }
  }

  @Test
  fun dictationStaysAvailableWhileSettledRunRestoresSendAndTalk() {
    showChat(viewportWidth = 320.dp)
    openComposer()
    val dictation =
      composeRule.onNode(
        SemanticsMatcher("dictation control") { it.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString("Dictation") },
      )
    composeRule.runOnIdle { assertTrue("The run must still be active", controller.pendingRunCount.value > 0) }
    dictation.assertIsEnabled()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "agent",
        """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
      )
    }
    dictation.assertIsEnabled()
    assertComposerControlsVisible(primaryAction = "Start Talk")
    composeRule.onNodeWithContentDescription(nativeString("Start Talk")).assertIsDisplayed().assertHasClickAction()
    val editor = composerEditor()
    editor.performTextReplacement("A short status update")
    assertComposerControlsVisible(primaryAction = "Send")
    composeRule.onNodeWithContentDescription(nativeString("Start Talk")).assertDoesNotExist()
    editor.performTextReplacement("")
    assertComposerControlsVisible(primaryAction = "Start Talk")
    composeRule.onNodeWithContentDescription(nativeString("Send")).assertDoesNotExist()
  }

  @Test
  fun dictationShowsPlatformProgressAndCommitsOnlyTheFinalTranscript() {
    val permission = Manifest.permission.RECORD_AUDIO
    val permissionWasGranted = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val recognitionAvailable = SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
    shadowOf(app).grantPermissions(permission)
    ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
    val lifecycleOwner =
      object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
      }

    fun mic(label: String) =
      composeRule.onNode(
        SemanticsMatcher("dictation control: $label") { node ->
          node.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString(label)
        },
      )
    try {
      val viewModel = showChat(viewportWidth = 320.dp)
      composeRule.runOnIdle {
        viewModel.attachRuntimeUi(lifecycleOwner, app.permissionRequester)
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      val editor = composerEditor()
      editor.performTextReplacement("Existing draft")
      mic("Dictation").performClick()
      composeRule.onNodeWithText(nativeString("Starting dictation…")).assertIsDisplayed()
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsNotEnabled()
      val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
      assertTrue(recognizer.lastRecognizerIntent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
      composeRule.runOnIdle { recognizer.triggerOnReadyForSpeech(Bundle()) }
      composeRule.onNodeWithText(nativeString("Listening…")).assertIsDisplayed()
      composeRule.runOnIdle {
        recognizer.triggerOnPartialResults(
          Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("a partial sentence")) },
        )
      }
      composeRule.onNodeWithText("a partial sentence").assertIsDisplayed()
      editor.assertTextEquals("Existing draft")
      composeRule.runOnIdle { recognizer.triggerOnEndOfSpeech() }
      composeRule.onNodeWithText(nativeString("Transcribing…")).assertIsDisplayed()
      mic("Cancel dictation").assertIsDisplayed()
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsNotEnabled()
      composeRule.runOnIdle {
        recognizer.triggerOnResults(
          Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("a finished sentence")) },
        )
      }
      editor.assertTextEquals("Existing draft a finished sentence")
      composeRule.onNodeWithText(nativeString("Transcribing…")).assertDoesNotExist()
      composeRule.onNodeWithText("a partial sentence").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled()
    } finally {
      ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(recognitionAvailable)
      if (!permissionWasGranted) shadowOf(app).denyPermissions(permission)
    }
  }

  @Test
  fun dictationDuringAnActiveRunFillsTheDraftAndNeverSends() {
    val permission = Manifest.permission.RECORD_AUDIO
    val permissionWasGranted = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val recognitionAvailable = SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
    shadowOf(app).grantPermissions(permission)
    ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
    val lifecycleOwner =
      object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
      }
    try {
      val viewModel = showChat()
      val owner = viewModel.captureChatShareOwner()
      withChatSendRequests { sent ->
        composeRule.runOnIdle {
          viewModel.attachRuntimeUi(lifecycleOwner, app.permissionRequester)
          assertTrue("The run must still be active", controller.pendingRunCount.value > 0)
        }
        composeRule.onNodeWithContentDescription(nativeString("Stop")).assertIsDisplayed()
        composeRule
          .onNode(SemanticsMatcher("dictation control") { it.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString("Dictation") })
          .assertIsEnabled()
          .performClick()
        val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        composeRule.runOnIdle {
          recognizer.triggerOnReadyForSpeech(Bundle())
          recognizer.triggerOnResults(
            Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("a follow-up question")) },
          )
        }
        composerEditor().assertTextEquals("a follow-up question")
        composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsDisplayed().assertIsEnabled()
        composeRule.runOnIdle {
          assertTrue("Dictation must not end the run", controller.pendingRunCount.value > 0)
          assertFalse(owner in viewModel.chatComposerState.sendStates.value)
          assertEquals(0, sent.size)
        }
      }
    } finally {
      ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(recognitionAvailable)
      if (!permissionWasGranted) shadowOf(app).denyPermissions(permission)
    }
  }

  @Test
  fun unavailableDictationOffersExplicitVoiceNoteRecoveryWithoutChangingTheDraft() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(
        stableId = AndroidScreenshotFixture.gatewayId,
        kind = GatewayRegistryEntryKind.MANUAL,
        name = "Test gateway",
      ),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val recognitionAvailable = SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
    ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
    try {
      val viewModel = showChat(viewportWidth = 320.dp)
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      val editor = composerEditor()
      editor.performTextReplacement("Existing draft")
      val dictation =
        composeRule.onNode(
          SemanticsMatcher("dictation control") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString("Dictation")
          },
        )
      dictation.performClick()

      composeRule.onNodeWithText(nativeString("On-device speech recognition is unavailable.")).assertIsDisplayed()
      composeRule.onNodeWithText("Microphone permission is required to record a voice note.").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")).assertDoesNotExist()
      dictation.assertIsDisplayed()
      editor.assertTextEquals("Existing draft")

      val recovery = composeRule.onNodeWithText(nativeString("Record voice note")).assertIsDisplayed().assertHasClickAction()
      recovery.performClick()

      composeRule.onNodeWithText("Microphone permission is required to record a voice note.").assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("On-device speech recognition is unavailable.")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Record voice note")).assertDoesNotExist()
      editor.assertTextEquals("Existing draft")

      composeRule.runOnIdle { viewModel.forgetGateway(AndroidScreenshotFixture.gatewayId) }
      composeRule.waitUntil {
        viewModel.activeGatewayStableId.value == null &&
          prefs.gatewayRegistry.entries.value
            .isEmpty()
      }
      assertTrue("Forgetting the last gateway leaves Chat accessible", viewModel.onboardingCompleted.value)
      editor.performTextReplacement("Draft after forgetting")
      dictation.performClick()
      composeRule.onNodeWithText(nativeString("On-device speech recognition is unavailable.")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Record voice note")).assertDoesNotExist()
      dictation.performSemanticsAction(SemanticsActions.OnLongClick) { action -> action() }
      composeRule.onNodeWithText(nativeString("Record voice note")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Start Talk")).assertDoesNotExist()
      editor.assertTextEquals("Draft after forgetting")
    } finally {
      ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(recognitionAvailable)
    }
  }

  @Test
  fun narrowFrenchComposerKeepsAnEmptyDraftCompactWithTalkAndRunControls() {
    val fontScale = mutableStateOf(1.3f)
    NativeStringResources.setApplicationLocales(LocaleListCompat.forLanguageTags("fr"))
    showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp }, fontScale = { fontScale.value }, talkActive = true)
    val editor = composerEditor()
    val failures = mutableListOf<String>()
    val measurements = mutableListOf<String>()

    listOf(1.3f, 1.5f, 2f).forEach { scale ->
      composeRule.runOnIdle { fontScale.value = scale }
      editor.performTextReplacement("")
      composeRule.onNodeWithText(nativeString("Message \$agentName", "Molty"), useUnmergedTree = true).assertIsDisplayed()
      val blank = editor.getUnclippedBoundsInRoot()
      assertComposerControlsVisible(talkActive = true)
      composeRule.onNodeWithText("GPT-5.2", useUnmergedTree = true).assertIsDisplayed()

      editor.performTextReplacement("Bonjour OpenClaw")
      editor.assertTextEquals("Bonjour OpenClaw")
      val typed = editor.getUnclippedBoundsInRoot()
      val layouts = mutableListOf<TextLayoutResult>()
      editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
      val layout = layouts.single()
      val lineHeight = with(composeRule.density) { (layout.getLineBottom(0) - layout.getLineTop(0)).toDp() }
      val maximumBlankHeight = maxOf(48.dp, lineHeight * 2) + 1.dp
      measurements += "fontScale=$scale: blank=$blank, typed=$typed, greetingLines=${layout.lineCount}, blankHeightLimit=$maximumBlankHeight"
      if (blank.bottom - blank.top > maximumBlankHeight) {
        failures += "fontScale=$scale: an empty localized hint must not consume more than two text lines or a touch target"
      }
      if (layout.lineCount > 2) {
        failures += "fontScale=$scale: a short greeting must stay readable instead of wrapping into a narrow column"
      }
      assertComposerControlsVisible(talkActive = true)
    }
    assertTrue((failures + measurements).joinToString("\n"), failures.isEmpty())
  }

  @Test
  fun narrowFrenchMultilineDraftKeepsTalkAndRunControlsVisibleWithKeyboardOpen() {
    NativeStringResources.setApplicationLocales(LocaleListCompat.forLanguageTags("fr"))
    showChat(viewportWidth = 320.dp, fontScale = { 1.5f }, talkActive = true)
    val editor = composerEditor()
    val draft = "Un\ndeux\ntrois\nquatre\ncinq\nsix"
    editor.performTextReplacement(draft)
    editor.assertTextEquals(draft)
    assertComposerControlsVisible(talkActive = true)
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun composerResizeScreenshotProof() {
    val height = mutableStateOf(720.dp)
    showChat(viewportWidth = 320.dp, viewportHeight = { height.value }, fontScale = { 2f }, useChatShell = true)
    val editor = composerEditor()
    editor.performClick().performTextReplacement("Short viewport draft")
    applyChatImeInsets()
    composeRule.runOnIdle { height.value = 360.dp }
    composeRule.waitForIdle()
    System.getenv("OPENCLAW_CHAT_WORK_PROOF_DIR")?.let { path ->
      val folder = File(path).apply { mkdirs() }
      val image = composeRule.onNodeWithTag("chat-viewport").captureToImage().asAndroidBitmap()
      assertTrue(image.width >= 320 && image.height >= 360)
      File(folder, "composer-resize.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    assertCompleteComposerLineAboveIme()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun composerViewportPreservesManualScrollAndRevealsSelectionAfterResize() {
    val height = mutableStateOf(720.dp)
    val offset = mutableStateOf(IntOffset.Zero)
    showChat(viewportWidth = 360.dp, viewportHeight = { height.value }, fontScale = { 2f }, useChatShell = true, viewportOffset = { offset.value })
    val editor = composerEditor()
    val draft = (1..20).joinToString("\n") { "Draft line $it" }
    editor.performClick().performTextReplacement(draft)
    val identity = editor.fetchSemanticsNode().id
    val range = { editor.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange] }
    val atEnd = range().value()
    assertTrue("Long draft scrolls to its caret", atEnd > 0f)
    editor.performTouchInput { swipeDown() }
    composeRule.waitForIdle()
    val reading = range().value()
    assertTrue("Manual scroll moves away from the caret", reading < atEnd)
    composeRule.runOnIdle { offset.value = IntOffset(0, 1) }
    composeRule.waitForIdle()
    assertEquals("Unrelated placement must not snap manual reading back", reading, range().value(), 1f)
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(0, 0, false)) }
    composeRule.waitForIdle()
    assertEquals("Moving selection reveals the start, not the bottom", 0f, range().value(), 1f)
    applyChatImeInsets()
    composeRule.runOnIdle { height.value = 360.dp }
    composeRule.waitForIdle()
    assertCompleteComposerLineAboveIme()
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(draft.length, draft.length, false)) }
    composeRule.waitForIdle()
    assertCompleteComposerLineAboveIme()
    assertTrue("Moving selection reveals the final line", range().value() > 0f)
    assertEquals(identity, editor.fetchSemanticsNode().id)
    editor.assertTextEquals(draft).assertIsFocused()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun expandedSelectionFollowsTheMovedHandleWithoutResettingManualReading() {
    showChat(viewportWidth = 360.dp, viewportHeight = { 720.dp }, useChatShell = true)
    val editor = composerEditor()
    val draft = (1..20).joinToString("\n") { "Draft line $it" }
    editor.performClick().performTextReplacement(draft)
    val identity = editor.fetchSemanticsNode().id
    val end = draft.length

    fun select(
      start: Int,
      finish: Int,
    ) {
      editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(start, finish, false)) }
      composeRule.waitForIdle()
      assertEquals(TextRange(start, finish), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    fun assertVisible(offset: Int) {
      val layouts = mutableListOf<TextLayoutResult>()
      editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      val caret = visibleCaret(editor, layouts.single(), offset)
      val height = editor.fetchSemanticsNode().boundsInRoot.height
      assertTrue("Moved selection offset $offset must be wholly visible: $caret in height=$height", caret.top >= 0f && caret.bottom <= height)
    }

    select(end - 4, end)
    select(0, end)
    captureComposerProof("editor-selection-start")
    assertVisible(0)
    assertEquals("Moving the start must preserve the end", end, editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end)

    // Reading away from the chosen handle is intentional. A settings event recomposes
    // the actual input pill without changing its text, selection, or viewport geometry.
    editor.performTouchInput { swipeUp() }
    composeRule.waitForIdle()
    val reading = editor.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    assertTrue("Manual reading must move away from the first line", reading > 0f)
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"reason":"patch","session":{"key":"${AndroidScreenshotFixture.mainSessionKey}","thinkingLevel":"high","thinkingLevels":[{"id":"high","label":"high"}]}}""",
      )
    }
    composeRule.waitForIdle()
    assertEquals("high", controller.thinkingLevel.value)
    assertEquals("Unrelated recomposition must preserve manual reading", reading, editor.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
    assertEquals(TextRange(0, end), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])

    select(0, 0)
    assertVisible(0)
    select(0, end)
    assertVisible(end)
    select(end / 2, end)
    assertVisible(end / 2)
    select(end / 2, 0)
    assertVisible(0)
    select(end, 0)
    assertVisible(end)
    select(end, end - 4)
    assertVisible(end - 4)
    assertEquals("Selection changes must keep the same editor", identity, editor.fetchSemanticsNode().id)
    editor.assertTextEquals(draft).assertIsFocused()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", shadows = [ShortcutKeyCharacterMap::class])
  fun nativePageDownMovesOneVisibleEditorPage() = assertNativeEditorPage(direction = 1, extend = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", shadows = [ShortcutKeyCharacterMap::class])
  fun nativePageUpMovesOneVisibleEditorPage() = assertNativeEditorPage(direction = -1, extend = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", shadows = [ShortcutKeyCharacterMap::class])
  fun nativeShiftPageDownExtendsOneVisibleEditorPage() = assertNativeEditorPage(direction = 1, extend = true)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", shadows = [ShortcutKeyCharacterMap::class])
  fun nativeShiftPageUpExtendsOneVisibleEditorPage() = assertNativeEditorPage(direction = -1, extend = true)

  private fun assertNativeEditorPage(
    direction: Int,
    extend: Boolean,
  ) {
    showChat(viewportWidth = 360.dp, viewportHeight = { 720.dp }, useChatShell = true)
    val editor = composerEditor()
    val draft = (1..20).joinToString("\n") { "Draft line $it" }
    editor.performClick().performTextReplacement(draft)
    val identity = editor.fetchSemanticsNode().id
    val layouts = mutableListOf<TextLayoutResult>()
    editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    val layout = layouts.single()
    assertEquals(20, layout.lineCount)
    val anchor = layout.getLineStart(10) + 4
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(anchor, anchor, false)) }
    composeRule.waitForIdle()
    val visibleHeight = editor.fetchSemanticsNode().boundsInRoot.height
    assertTrue("The field must be a viewport, not the whole buffer", visibleHeight < layout.size.height)
    val cursor = layout.getCursorRect(anchor)
    val expected = layout.getOffsetForPosition(Offset(cursor.left, cursor.top + direction * visibleHeight))
    assertTrue("An interior page must not jump to either buffer edge", expected > 0 && expected < draft.length)
    assertTrue("Paging must move in the requested direction", (expected - anchor) * direction > 0)
    composeRule.runOnIdle {
      if (extend) insetView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT))
      val meta = if (extend) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
      val key = if (direction > 0) KeyEvent.KEYCODE_PAGE_DOWN else KeyEvent.KEYCODE_PAGE_UP
      for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
        val event = KeyEvent(0L, 0L, action, key, 0, meta)
        if (!insetView.dispatchKeyEventPreIme(event)) insetView.dispatchKeyEvent(event)
      }
      if (extend) insetView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT))
    }
    composeRule.waitForIdle()
    captureComposerProof("editor-page-${if (direction > 0) "down" else "up"}-${if (extend) "shift" else "caret"}")
    assertEquals(
      "Native paging must use the visible field height=$visibleHeight rather than buffer height=${layout.size.height}",
      if (extend) TextRange(anchor, expected) else TextRange(expected),
      editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange],
    )
    val visible = visibleCaret(editor, layout)
    assertTrue("The paged endpoint must remain visible", visible.top >= 0f && visible.bottom <= visibleHeight)
    assertEquals(identity, editor.fetchSemanticsNode().id)
    editor.assertTextEquals(draft).assertIsFocused()
  }

  @Test
  fun multilineDraftGrowsThroughSixLinesAndStopsGrowingAtTheSeventh() {
    showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val editor = composerEditor()
    val heights =
      (1..7).map { lineCount ->
        val draft = (1..lineCount).joinToString("\n") { line -> "Line $line" }
        editor.performTextReplacement(draft)
        editor.assertTextEquals(draft)
        editor.getUnclippedBoundsInRoot().let { bounds -> bounds.bottom - bounds.top }
      }

    heights.take(6).zipWithNext().forEachIndexed { index, (current, next) ->
      assertTrue("The editor must grow from ${index + 1} to ${index + 2} visible lines", next > current)
    }
    assertEquals("The seventh line must scroll inside the six-line editor", heights[5], heights[6])
    assertComposerControlsVisible(primaryAction = "Send")
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun shortImeViewportKeepsCompleteDraftLineAndActionsAcrossResize() {
    val width = mutableStateOf(720.dp)
    val height = mutableStateOf(720.dp)
    val fontScale = mutableStateOf(1f)
    showChat(
      viewportHeight = { height.value },
      fontScale = { fontScale.value },
      useChatShell = true,
      currentViewportWidth = { width.value },
    )
    val editor = composerEditor()
    editor.performClick()
    editor.performTextReplacement("Short viewport draft")
    val editorId = editor.fetchSemanticsNode().id
    applyChatImeInsets()

    for (viewportWidth in listOf(720.dp, 320.dp, 360.dp, 720.dp)) {
      composeRule.runOnIdle { width.value = viewportWidth }
      for (scale in listOf(1f, 1.5f, 2f)) {
        composeRule.runOnIdle { fontScale.value = scale }
        for (viewportHeight in listOf(720.dp, 460.dp, 360.dp, 720.dp)) {
          composeRule.runOnIdle { height.value = viewportHeight }
          composeRule.waitForIdle()
          editor.assertTextEquals("Short viewport draft")
          assertEquals("Resizing must retain the same editor", editorId, editor.fetchSemanticsNode().id)
          assertCompleteComposerLineAboveIme()
        }
      }
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun shortImeComposerKeepsMultilineSelectionAndAuxiliaryRecoveryThenSends() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(
        stableId = AndroidScreenshotFixture.gatewayId,
        kind = GatewayRegistryEntryKind.MANUAL,
        name = "Test gateway",
      ),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val height = mutableStateOf(720.dp)
    val viewModel = showChat(viewportWidth = 720.dp, viewportHeight = { height.value }, fontScale = { 1.5f }, useChatShell = true)
    val owner = viewModel.captureChatShareOwner()
    val sendJob = AtomicReference<Job?>(null)
    withChatSendRequests(onSendJob = sendJob::set) { sent ->
      composeRule.runOnIdle {
        viewModel.chatComposerState.addAttachments(
          owner,
          listOf(PendingAttachment(id = "draft-note", fileName = "draft-note.txt", mimeType = "text/plain", base64 = "SGVsbG8=")),
        )
        viewModel.chatComposerState.reportAttachmentNotice(owner, ChatComposerAttachmentNotice(unidentified = true))
      }
      val steps = List(20) { "Compact viewport progress step ${it + 1}" }
      showProgressCard(viewModel, steps)
      val editor = composerEditor()
      val draft = "Editable first line\nSecond line\nThird line\nFourth line\nFifth line\nSixth line"
      editor.performClick()
      editor.performTextReplacement(draft)
      editor.performSemanticsAction(SemanticsActions.SetSelection) { action -> assertTrue(action(4, 4, false)) }
      val editorId = editor.fetchSemanticsNode().id
      applyChatImeInsets()
      composeRule.runOnIdle { height.value = 360.dp }
      composeRule.waitForIdle()
      editor.assertTextEquals(draft)
      assertEquals(TextRange(4), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
      assertCompleteComposerLineAboveIme()
      editor.performTextInput(" inserted")
      val edited = draft.substring(0, 4) + " inserted" + draft.substring(4)
      editor.assertTextEquals(edited)
      assertCompleteComposerLineAboveIme()

      for (page in listOf("Permissions", "Context")) {
        if (page == "Permissions") {
          composeRule.onNodeWithContentDescription(nativeString("Add attachment")).assertIsDisplayed().performClick()
        }
        val action =
          if (page == "Context") {
            openContextMenu()
          } else {
            composeRule.onNode(hasContentDescription(nativeString(page)) and hasAnyAncestor(isDialog())).performScrollTo()
          }.assertIsDisplayed().assertHasClickAction()
        val bounds = action.getUnclippedBoundsInRoot()
        assertTrue("Compact settings retain complete control targets", bounds.right - bounds.left >= 36.dp && bounds.bottom - bounds.top >= 48.dp)
        if (page == "Context") {
          // The modal owns its IME and coordinates, separate from the resized chat behind it.
          val window = composeRule.onNode(isDialog()).getUnclippedBoundsInRoot()
          val ime =
            composeRule.runOnIdle {
              val decor = checkNotNull(ShadowDialog.getLatestDialog().window).decorView
              ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
            }
          val usableBottom = window.bottom - with(composeRule.density) { ime.toDp() }
          assertTrue("Context stays above the sheet IME", bounds.left >= window.left && bounds.right <= window.right && bounds.top >= window.top && bounds.bottom <= usableBottom)
        }
        action.performClick()
        composeRule.onNode(isDialog()).assertIsDisplayed()
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString(if (page == "Context") "Context window" else "Permissions"))).assertIsDisplayed()
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
        if (page == "Permissions") assertAttachmentsThenDismiss() else assertActionsThenDismiss()
        editor.assertTextEquals(edited)
        assertEquals("Compact settings preserve the editor", editorId, editor.fetchSemanticsNode().id)
        assertEquals(TextRange(13), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
      }

      composeRule.onNodeWithContentDescription(nativeString("Details")).assertIsDisplayed().performClick()
      composeRule.onNodeWithContentDescription(nativeString("Permissions")).assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Context")).assertDoesNotExist()
      for (viewportHeight in listOf(720.dp, 360.dp)) {
        composeRule.runOnIdle { height.value = viewportHeight }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription(nativeString("Remove attachment")).assertCountEquals(1)
        val details =
          composeRule
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Details")))
            .assert(hasAnyAncestor(hasTestTag("chat-viewport")))
            .getUnclippedBoundsInRoot()
        val viewport = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
        assertTrue(
          "Details must stay inside the current pane above the IME: $details within $viewport",
          details.left >= viewport.left && details.right <= viewport.right &&
            details.top >= viewport.top && details.bottom <= viewport.bottom - 220.dp,
        )
        composeRule.onNode(isDialog()).assertDoesNotExist()
        val close = composeRule.onNodeWithContentDescription(nativeString("Close")).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Close must remain a complete action target", close.bottom - close.top >= 48.dp && close.right - close.left >= 48.dp)
      }
      composeRule.onNodeWithContentDescription(nativeString("Dismiss attachment warning")).performScrollTo().performClick()
      composeRule.onNodeWithContentDescription(nativeString("Dismiss attachment warning")).assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).performScrollTo().performClick()
      composeRule.onNodeWithText("draft-note.txt").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Expand progress card")).performScrollTo().performClick()
      composeRule.onNodeWithText(steps.last()).performScrollTo().assertIsDisplayed()
      backFromSheet()
      composeRule.onNodeWithTag("chat-progress-card").assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Close")).assertIsDisplayed().performClick()
      editor.assertTextEquals(edited)
      composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
      composeRule.runOnIdle {
        checkNotNull(insetView.findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher.onBackPressed()
      }
      composeRule.onNodeWithText(nativeString("Details")).assertDoesNotExist()
      editor.assertTextEquals(edited)
      assertEquals("Disclosing auxiliary content must not replace the editor", editorId, editor.fetchSemanticsNode().id)

      for (viewportHeight in listOf(720.dp, 360.dp)) {
        composeRule.runOnIdle { height.value = viewportHeight }
        composeRule.waitForIdle()
        editor.assertTextEquals(edited)
        assertEquals(TextRange(13), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        assertCompleteComposerLineAboveIme()
      }
      assertTrue("The edited draft must still have a routable owner", controller.isCurrentComposerOwner(owner))
      editor.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
      val send =
        composeRule
          .onNodeWithContentDescription(nativeString("Send"))
          .assertIsEnabled()
          .fetchSemanticsNode()
          .config[SemanticsActions.OnClick]
          .action!!
      // An IME commit and send may arrive before the next recomposition or flow collection.
      composeRule.runOnIdle {
        checkNotNull(insetView.onCreateInputConnection(EditorInfo())).commitText(" final", 1)
        assertTrue(send())
      }
      awaitChatSendSettlement(viewModel, owner, sendJob, sent)
      assertEquals(JsonPrimitive(edited.substring(0, 13) + " final" + edited.substring(13)), sent.single()["message"])
      editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }
  }

  private fun withChatSendRequests(
    onSendJob: (Job) -> Unit = {},
    responseGate: CompletableDeferred<Unit>? = null,
    assertions: (ConcurrentLinkedQueue<JsonObject>) -> Unit,
  ) {
    val sent = ConcurrentLinkedQueue<JsonObject>()
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      if (method == "chat.send") {
        val payload = Json.parseToJsonElement(requireNotNull(params)).jsonObject
        onSendJob(currentCoroutineContext().job)
        sent.add(payload)
        responseGate?.await()
        buildJsonObject {
          put("runId", payload.getValue("idempotencyKey"))
          put("status", JsonPrimitive("started"))
        }.toString()
      } else {
        originalRequest(gatewayId, method, params)
      }
    }
    try {
      requestField.set(controller, request)
      assertions(sent)
    } finally {
      responseGate?.complete(Unit)
      requestField.set(controller, originalRequest)
    }
  }

  private fun awaitChatSendSettlement(
    viewModel: MainViewModel,
    owner: ChatComposerOwner,
    sendJob: AtomicReference<Job?>,
    sent: ConcurrentLinkedQueue<JsonObject>,
  ) {
    // Room resumes outside Compose's dispatcher; request entry precedes durable
    // settlement and the ViewModel's draft clearing.
    val send =
      object : IdlingResource {
        override val isIdleNow: Boolean
          get() = sendJob.get()?.isCompleted == true && owner !in viewModel.chatComposerState.sendStates.value

        override fun getDiagnosticMessageIfBusy(): String =
          "Chat send requests=${sent.size} completed=${sendJob.get()?.isCompleted} " +
            "state=${viewModel.chatComposerState.sendStates.value[owner]}"
      }
    composeRule.registerIdlingResource(send)
    try {
      composeRule.waitForIdle()
    } finally {
      composeRule.unregisterIdlingResource(send)
    }
    assertFalse("The admitted send must finish normally", checkNotNull(sendJob.get()).isCancelled)
  }

  @Test
  @Config(shadows = [ShortcutKeyCharacterMap::class])
  fun undoRedoPublishesCanonicalDraftBeforeSendAndRestore() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val savedDrafts = SavedStateHandle()
    val viewModel = showChat(useChatShell = true, savedStateHandle = savedDrafts)
    val owner = viewModel.captureChatShareOwner()
    val otherOwner = owner.copy(sessionKey = "agent:main:other-draft")
    val store = viewModel.chatComposerState
    composeRule.runOnIdle { store.textDrafts[otherOwner] = "Other conversation" }
    val editor = composerEditor()
    editor.performClick().performTextReplacement("Base")
    // Move away and back so the legacy field recomposes a forced undo snapshot.
    composeRule.runOnIdle { dispatchHardwareKey(insetView, KeyEvent.KEYCODE_DPAD_LEFT) }
    composeRule.waitForIdle()
    composeRule.runOnIdle { dispatchHardwareKey(insetView, KeyEvent.KEYCODE_DPAD_RIGHT) }
    composeRule.waitForIdle()
    editor.performTextInput(" suffix")
    editor.assertTextEquals("Base suffix")

    fun command(key: Int) {
      insetView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT))
      for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
        insetView.dispatchKeyEvent(KeyEvent(0L, 0L, action, key, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
      }
      insetView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT))
    }
    composeRule.runOnIdle {
      command(KeyEvent.KEYCODE_Z)
      assertEquals("Undo must synchronously update the canonical draft", "Base", store.textDrafts[owner])
      val restored = ChatComposerTextDraftStore(initial = chatComposerTextDraftsFromSnapshot(savedDrafts["chat-composer-text-drafts"]))
      assertEquals("Base", restored[owner])
      assertEquals("Other conversation", restored[otherOwner])
    }
    editor.assertTextEquals("Base")
    composeRule.runOnIdle {
      command(KeyEvent.KEYCODE_Y)
      assertEquals("Redo must synchronously update the canonical draft", "Base suffix", store.textDrafts[owner])
      val restored = ChatComposerTextDraftStore(initial = chatComposerTextDraftsFromSnapshot(savedDrafts["chat-composer-text-drafts"]))
      assertEquals("Redo must synchronously persist the draft", "Base suffix", restored[owner])
    }
    editor.assertTextEquals("Base suffix")
    composeRule.runOnIdle {
      command(KeyEvent.KEYCODE_Z)
      val send = store.beginSend(owner)
      assertEquals(ChatComposerSendStartResult.Started, send.result)
      assertEquals("Base", checkNotNull(send.request).message)
      assertEquals("Other conversation", store.textDrafts[otherOwner])
    }
  }

  // Robolectric 4.16.1 only handles Shift in its character map. Real Android
  // reports control characters for Ctrl+letters, allowing Compose's shortcut path.
  @org.robolectric.annotation.Implements(android.view.KeyCharacterMap::class)
  class ShortcutKeyCharacterMap : org.robolectric.shadows.ShadowKeyCharacterMap() {
    companion object {
      @JvmStatic
      @org.robolectric.annotation.Implementation(methodName = "nativeGetCharacter")
      fun shortcutCharacter(
        ptr: Long,
        keyCode: Int,
        metaState: Int,
      ): Char =
        if (metaState and KeyEvent.META_CTRL_ON != 0 && keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
          (keyCode - KeyEvent.KEYCODE_A + 1).toChar()
        } else {
          org.robolectric.shadows.ShadowKeyCharacterMap
            .nativeGetCharacter(ptr, keyCode, metaState)
        }
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun modelAndEffortWaitForTheOutgoingKeyboardBeforeMountingTheirWindows() {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp }, useChatShell = true)
    for (control in listOf("Model", "Thinking")) {
      composerEditor().performClick().performTextReplacement("Keep draft")
      applyChatImeInsets()
      composeRule.mainClock.autoAdvance = false
      try {
        composeRule.onNodeWithContentDescription(nativeString(control)).performClick()
        composeRule.mainClock.advanceTimeBy(80)
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.runOnIdle {
          ViewCompat.dispatchApplyWindowInsets(
            insetView,
            WindowInsetsCompat
              .Builder()
              .setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE)
              .setVisible(WindowInsetsCompat.Type.ime(), false)
              .build(),
          )
        }
      } finally {
        composeRule.mainClock.autoAdvance = true
      }
      composeRule.onNode(isDialog()).assertIsDisplayed()
      backFromSheet()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composerEditor().assertTextEquals("Keep draft")
    }
  }

  private fun applyChatImeInsets(
    keyboardHeight: Dp = 220.dp,
    statusBarHeight: Dp = 0.dp,
  ) {
    val keyboard = with(composeRule.density) { keyboardHeight.roundToPx() }
    val status = with(composeRule.density) { statusBarHeight.roundToPx() }
    val navigation = with(composeRule.density) { 24.dp.roundToPx() }
    composeRule.runOnIdle {
      ViewCompat.dispatchApplyWindowInsets(
        insetView,
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, status, 0, 0))
          .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigation))
          .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
          .setVisible(WindowInsetsCompat.Type.ime(), true)
          .build(),
      )
    }
    composeRule.waitForIdle()
    assertEquals("The real shell must receive the IME insets", keyboard to keyboard, observedBottomInsets)
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun detailsBlocksPhysicalTypingUntilClosed() =
    assertDetailsBlocksInput { view ->
      { dispatchHardwareKey(view, KeyEvent.KEYCODE_X) }
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun detailsBlocksPreImeEnterUntilClosed() =
    assertDetailsBlocksInput { view ->
      { dispatchHardwareKey(view, KeyEvent.KEYCODE_ENTER) }
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun detailsBlocksPendingSoftwareImeCommitUntilClosed() =
    assertDetailsBlocksInput { view ->
      val connection = checkNotNull(view.onCreateInputConnection(EditorInfo()))
      val commit: () -> Unit = { connection.commitText("hidden IME input", 1) }
      commit
    }

  private fun dispatchHardwareKey(
    view: View,
    keyCode: Int,
  ) {
    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
      val event = KeyEvent(action, keyCode)
      if (!view.dispatchKeyEventPreIme(event)) view.dispatchKeyEvent(event)
    }
  }

  private fun assertDetailsBlocksInput(prepareInput: (View) -> () -> Unit) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val height = mutableStateOf(720.dp)
    val viewModel = showChat(viewportWidth = 720.dp, viewportHeight = { height.value }, useChatShell = true)
    val owner = viewModel.captureChatShareOwner()
    val sendJob = AtomicReference<Job?>(null)
    withChatSendRequests(onSendJob = sendJob::set) { sent ->
      val editor = composerEditor()
      val draft = "Visible draft"
      editor.performClick().performTextReplacement(draft)
      assertEquals(TextRange(draft.length), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
      val editorId = editor.fetchSemanticsNode().id
      applyChatImeInsets()
      for (viewportHeight in listOf(360.dp, 720.dp, 360.dp)) {
        composeRule.runOnIdle { height.value = viewportHeight }
        editor.assertIsFocused().assertTextEquals(draft)
      }
      val attemptInput = composeRule.runOnIdle { prepareInput(insetView) }
      // Robolectric cannot dismiss its native magnifier when a pointer click disables the field.
      // Open Details through accessibility; the assertions exercise real queued IME/key input.
      composeRule.onNodeWithContentDescription(nativeString("Details")).performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
      composeRule.runOnIdle { attemptInput() }
      composeRule.waitForIdle()
      composeRule.runOnIdle {
        assertEquals("Details must not permit hidden draft edits", draft, viewModel.chatComposerState.textDrafts[owner])
        assertTrue("Details must not send the hidden draft", sent.isEmpty())
        assertFalse("Details must not begin send admission", owner in viewModel.chatComposerState.sendStates.value)
      }
      composeRule.onNodeWithContentDescription(nativeString("Close")).assertIsDisplayed().performClick()
      editor.assertTextEquals(draft)
      assertEquals("Details must retain the same editor", editorId, editor.fetchSemanticsNode().id)
      assertEquals(TextRange(draft.length), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
      editor.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
      composeRule.runOnIdle { dispatchHardwareKey(insetView, KeyEvent.KEYCODE_X) }
      editor.assertTextEquals(draft + "x")
      composeRule.runOnIdle {
        checkNotNull(insetView.onCreateInputConnection(EditorInfo())).commitText(" visible IME input", 1)
      }
      val edited = draft + "x visible IME input"
      editor.assertTextEquals(edited)
      composeRule.runOnIdle { dispatchHardwareKey(insetView, KeyEvent.KEYCODE_ENTER) }
      awaitChatSendSettlement(viewModel, owner, sendJob, sent)
      assertEquals(listOf(JsonPrimitive(edited)), sent.map { it["message"] })
      editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }
  }

  private fun assertCompleteComposerLineAboveIme() {
    val editor = composerEditor()
    val layouts = mutableListOf<TextLayoutResult>()
    editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
    val layout = layouts.single()
    val lineHeight = with(composeRule.density) { (layout.getLineBottom(0) - layout.getLineTop(0)).toDp() }
    val bounds = editor.getUnclippedBoundsInRoot()
    assertTrue(
      "A complete editable line must fit after IME/resize: $bounds, line=$lineHeight",
      bounds.bottom - bounds.top >= lineHeight,
    )
    assertComposerControlsVisible(primaryAction = "Send")
    val visibleBottom = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot().bottom - 220.dp
    assertTrue("The complete line must remain above the real IME", bounds.bottom <= visibleBottom)
    val send = composeRule.onNodeWithContentDescription(nativeString("Send")).getUnclippedBoundsInRoot()
    assertTrue("The complete action target must remain above the real IME", send.bottom <= visibleBottom)
    val node = editor.fetchSemanticsNode()
    val caret = visibleCaret(editor, layout).translate(node.positionInRoot)
    val caretTop = with(composeRule.density) { caret.top.toDp() }
    val caretBottom = with(composeRule.density) { caret.bottom.toDp() }
    assertTrue("The whole caret must be visible inside the editor: $caret within $bounds", caretTop >= bounds.top && caretBottom <= bounds.bottom)
  }

  private fun visibleCaret(
    editor: SemanticsNodeInteraction,
    layout: TextLayoutResult,
    offset: Int = editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end,
  ): androidx.compose.ui.geometry.Rect {
    var displacement = Offset.Zero
    // GetTextLayoutResult is unscrolled. Measure and restore the field's actual scroll offset
    // before comparing its cursor with viewport bounds, including wrapped drafts at large fonts.
    // Compose omits scroll actions when the full text already fits.
    val scroll =
      editor.fetchSemanticsNode().config.getOrNull(SemanticsActions.ScrollByOffset)
        ?: run {
          // Legacy value fields expose their scrolled text through layout coordinates,
          // not ScrollByOffset semantics. Measure actual placement without assuming
          // the cursor is visible; this also catches resize-only scroll regressions.
          val root = editor.fetchSemanticsNode().layoutInfo

          fun textLeaf(info: androidx.compose.ui.layout.LayoutInfo): androidx.compose.ui.layout.LayoutInfo? {
            val children =
              info.javaClass.methods
                .first { it.name.startsWith("getChildren$") && it.parameterCount == 0 }
                .invoke(info) as List<*>
            if (children.isEmpty() && info.width == layout.size.width && info.height == layout.size.height) return info
            return children.filterIsInstance<androidx.compose.ui.layout.LayoutInfo>().firstNotNullOfOrNull(::textLeaf)
          }
          val leaf = checkNotNull(textLeaf(root)) { "Missing placed text layout" }
          val origin = leaf.coordinates.localToRoot(Offset.Zero) - editor.fetchSemanticsNode().positionInRoot
          return layout.getCursorRect(offset).translate(origin)
        }
    composeRule.runOnIdle {
      val clock =
        object : MonotonicFrameClock {
          private var time = 0L

          override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(time.also { time += 16_000_000L })
        }
      runBlocking(clock) {
        displacement = scroll(Offset(0f, -layout.size.height.toFloat()))
        scroll(-displacement)
      }
    }
    // ScrollState places text at integer pixels; animation consumption can retain a fractional remainder.
    return layout.getCursorRect(offset).translate(Offset(displacement.x.roundToInt().toFloat(), displacement.y.roundToInt().toFloat()))
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun reviewMenuLoadsCurrentConversationSnapshotAndRetiresOnSessionSwitch() {
    val reviewPrefs = SecurePrefs(app, app.getSharedPreferences("chat-review-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    val liveRuntime = NodeRuntime(app, reviewPrefs, NodeRuntimeMode.Live, initialForeground = false, initialReconnectSuppressed = true)
    val liveController = ReflectionHelpers.getField<ChatController>(liveRuntime, "chat")
    val gateway = NodeRuntimeGatewayTestFixture(liveRuntime)
    val mounted = mutableStateOf(true)
    val pendingResponse = AtomicReference<CompletableDeferred<String>?>(null)
    val releaseSessions = CompletableDeferred<Unit>()
    val otherSession = "agent:main:review-other"
    gateway.respond = { request ->
      when (request.method) {
        "chat.history" -> {
          val key = request.params["sessionKey"]?.jsonPrimitive?.content ?: liveController.sessionKey.value
          val id = if (key == otherSession) "review-other" else "review-current"
          """{"sessionId":"$id","messages":[],"sessionInfo":{"key":"$key","sessionId":"$id","agentId":"main"}}"""
        }

        "sessions.list" -> {
          releaseSessions.await()
          val key = liveController.sessionKey.value
          """{"sessions":[{"key":"$key","agentId":"main","displayName":"Current conversation"},{"key":"$otherSession","agentId":"main","displayName":"Other conversation"}]}"""
        }

        "chat.metadata" -> {
          """{"commands":[]}"""
        }

        "sessions.diff" -> {
          checkNotNull(pendingResponse.get()).await()
        }

        else -> {
          null
        }
      }
    }
    try {
      setApplicationRuntime(liveRuntime)
      runBlocking {
        gateway.connect(methods = setOf("agents.list", "chat.history", "chat.metadata", "sessions.list", "sessions.diff"))
      }
      val model = MainViewModel(app, reviewPrefs, SavedStateHandle())
      viewModelStore.put("chat", model)
      composeRule.setContent {
        if (mounted.value) {
          val activity = requireNotNull(LocalActivity.current)
          SideEffect { chatActivity = activity }
          ClawDesignTheme {
            Box(Modifier.size(720.dp)) {
              ChatScreen(
                viewModel = model,
                talkActive = false,
                showSidebarButton = true,
                onOpenSidebar = {},
                onToggleTalk = {},
                onOpenDashboard = {},
                onOpenGatewaySettings = {},
                onOpenProvidersModels = {},
              )
            }
          }
        }
      }
      drainWithMainLooper { gateway.request("sessions.list") }
      assertFalse(model.chatSessions.value.any { it.key == otherSession })
      drainWithMainLooper {
        gateway.await {
          releaseSessions.complete(Unit)
          model.isConnected.value && model.sessionDiffAvailable.value && !model.chatHistoryLoading.value &&
            model.chatSessions.value.any { it.key == otherSession }
        }
      }
      val owner = model.captureChatShareOwner()
      val sessionKey = liveController.sessionKey.value
      val snapshot =
        buildJsonObject {
          put("sessionKey", JsonPrimitive(sessionKey))
          put("additions", JsonPrimitive(1))
          put("deletions", JsonPrimitive(0))
          put(
            "files",
            buildJsonArray {
              add(
                buildJsonObject {
                  put("path", JsonPrimitive("review-fixture.txt"))
                  put("status", JsonPrimitive("added"))
                  put("additions", JsonPrimitive(1))
                  put("deletions", JsonPrimitive(0))
                  put("patch", JsonPrimitive("@@ -0,0 +1 @@\n+Snapshot from the conversation workspace\n"))
                },
              )
            },
          )
        }.toString()

      fun diffRequests() = gateway.requests.filter { it.method == "sessions.diff" }

      fun openReview() {
        val response = CompletableDeferred<String>()
        pendingResponse.set(response)
        composeRule.onNodeWithContentDescription(nativeString("Chat actions")).performClick()
        composeRule.onNodeWithText(nativeString("Review changes")).performClick()
        composeRule.onNodeWithContentDescription(nativeString("Refresh changes")).assertIsNotEnabled()
        drainWithMainLooper { gateway.request("sessions.diff") }
        assertEquals(owner.gatewayStableId, diffRequests().last().gatewayId)
        composeRule
          .onNode(hasText("Snapshot from the conversation workspace", substring = true) and hasAnyAncestor(isDialog()))
          .assertDoesNotExist()
        response.complete(snapshot)
        composeRule.waitUntil(timeoutMillis = 5_000) {
          composeRule
            .onAllNodes(hasText("Snapshot from the conversation workspace", substring = true) and hasAnyAncestor(isDialog()))
            .fetchSemanticsNodes()
            .isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(nativeString("Refresh changes")).assertIsEnabled()
        composeRule
          .onNode(hasText("Snapshot from the conversation workspace", substring = true) and hasAnyAncestor(isDialog()))
          .assertIsDisplayed()
      }
      openReview()
      composeRule.onNodeWithContentDescription(nativeString("Refresh changes")).assertIsDisplayed()
      composeRule.onNode(isDialog()).performTouchInput { swipeDown() }
      composeRule.waitForIdle()
      composeRule.onNodeWithContentDescription(nativeString("Close review")).assertIsDisplayed()
      val request = diffRequests().single().params
      assertEquals(JsonPrimitive(sessionKey), request["sessionKey"])
      assertEquals(JsonPrimitive(owner.agentId), request["agentId"])
      assertEquals(JsonPrimitive("uncommitted"), request["scope"])
      composeRule.waitForIdle()
      composeRule.runOnIdle { model.chatComposerState.textDrafts[owner] = "Keep my draft" }
      composeRule.onNodeWithText("Snapshot from the conversation workspace", substring = true).performTouchInput {
        down(center)
        moveTo(center, delayMillis = 700)
        up()
      }
      composeRule.onNodeWithText(nativeString("To chat")).performClick()
      composeRule.waitForIdle()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      drainWithMainLooper { gateway.awaitWire() }
      composeRule.runOnIdle {
        assertEquals("Keep my draft\nreview-fixture.txt:1-1 (After | Uncommitted)\n```txt\nSnapshot from the conversation workspace\n```", model.chatComposerState.textDrafts[owner])
        assertEquals(
          "Reference added to chat",
          org.robolectric.shadows.ShadowToast
            .getTextOfLatestToast(),
        )
        assertFalse("Referencing code must not send the draft", gateway.requests.any { it.method == "chat.send" })
      }

      openReview()
      val reviewDialog = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
      composeRule.runOnIdle { reviewDialog.onBackPressedDispatcher.onBackPressed() }
      composeRule.waitForIdle()
      assertActionsThenDismiss()
      openReview()
      val other = model.chatSessions.value.first { it.key != sessionKey }
      composeRule.runOnIdle { model.switchChatSession(other.key, other.ownerAgentId) }
      composeRule.waitUntil { !model.isCurrentChatComposerOwner(owner) }
      composeRule.waitForIdle()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composeRule.onNodeWithContentDescription(nativeString("Refresh changes")).assertDoesNotExist()
      composeRule.onNodeWithText("Snapshot from the conversation workspace", substring = true).assertDoesNotExist()
      drainWithMainLooper { gateway.awaitWire() }
      assertEquals("Retiring review must not reload it for the next conversation", 3, diffRequests().size)
    } finally {
      releaseSessions.complete(Unit)
      pendingResponse.get()?.complete("{}")
      try {
        composeRule.runOnIdle { mounted.value = false }
        composeRule.waitForIdle()
        viewModelStore.clear()
      } finally {
        setApplicationRuntime(runtime)
        runBlocking { gateway.close() }
      }
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortSheetSurfaceStaysInsideTheActivityFoldPane() {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp })
    openComposer()
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).performClick()
    composeRule.waitForIdle()
    val dialog = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    assertNotSame(chatActivity.window, dialog.window)
    assertTrue(dialog.isShowing)
    val cases =
      listOf(
        emptyList<DisplayFeature>() to Rect(0, 0, 800, 800),
        listOf(testFold(Rect(390, 0, 410, 800))) to Rect(0, 0, 390, 800),
        listOf(testFold(Rect(0, 390, 800, 410))) to Rect(0, 0, 800, 390),
      )
    for ((features, pane) in cases) {
      composeRule.runOnIdle { runBlocking { sheetFeatures.publish(features) } }
      composeRule.waitForIdle()
      val surface = effortSheetSurfaceBounds(dialog, renderedPopoverColor)
      assertTrue("The rendered Thinking Surface $surface must fit Activity pane $pane", pane.contains(surface))
      assertTrue("A benign remap retains the actual native opening", dialog === ShadowDialog.getLatestDialog())
      composeRule.onNodeWithText(nativeString("Fast mode")).performScrollTo().assertIsDisplayed()
    }
    composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  private fun effortSheetSurfaceBounds(
    dialog: ComponentDialog,
    surfaceColor: Color = renderedSheetColor,
  ): Rect =
    composeRule.runOnIdle {
      val root = checkNotNull(dialog.window).decorView
      val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
      try {
        root.draw(Canvas(bitmap))
        var left = bitmap.width
        var top = bitmap.height
        var right = 0
        var bottom = 0
        for (y in 0 until bitmap.height) {
          for (x in 0 until bitmap.width) {
            if (bitmap.getPixel(x, y) == surfaceColor.toArgb()) {
              left = minOf(left, x)
              top = minOf(top, y)
              right = maxOf(right, x + 1)
              bottom = maxOf(bottom, y + 1)
            }
          }
        }
        assertTrue("The actual Thinking Surface must render", right > left && bottom > top)
        val activityOrigin = IntArray(2).also(chatActivity.window.decorView::getLocationOnScreen)
        val dialogOrigin = IntArray(2).also(root::getLocationOnScreen)
        Rect(left, top, right, bottom).apply {
          offset(dialogOrigin[0] - activityOrigin[0], dialogOrigin[1] - activityOrigin[1])
        }
      } finally {
        bitmap.recycle()
      }
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchSheetSurfaceAndLastRowStayInSafePanes() = assertBranchPanes(LayoutDirection.Ltr)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchSheetSurfaceAndLastRowStayInRtlSafePanes() = assertBranchPanes(LayoutDirection.Rtl)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchSheetRealRowSwitchesTheLiteralFixture() =
    withBranchRequests { _, calls, _ ->
      openBranchSheet(calls)
      branchRow(2).assertIsEnabled().performTouchInput {
        down(center)
        up()
      }
      awaitBranchSwitch(calls)
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .lastOrNull()
          ?.entryId,
      )
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val request = calls.single { it.method == "sessions.branches.switch" }
      assertEquals(JsonPrimitive(AndroidScreenshotFixture.mainSessionKey), request.params["sessionKey"])
      assertEquals(JsonPrimitive("main"), request.params["agentId"])
      assertEquals(JsonPrimitive("android-screenshot-branch-02"), request.params["leafEntryId"])
      assertEquals(
        "android-screenshot-branch-02",
        controller.sessionBranches.value
          .single { it.active }
          .leafEntryId,
      )
    }

  private fun assertBranchPanes(direction: LayoutDirection) =
    withBranchRequests(direction = direction) { _, calls, _ ->
      val editor = composerEditor()
      editor.performTextReplacement("branch reading draft")
      editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(2, 7, false)) }
      val editorId = editor.fetchSemanticsNode().id
      val dialog = openBranchSheet(calls)
      val cases =
        listOf(
          emptyList<DisplayFeature>() to Rect(0, 0, 800, 800),
          listOf(testFold(Rect(240, 0, 260, 800))) to Rect(260, 0, 800, 800),
          listOf(testFold(Rect(390, 0, 410, 800))) to
            if (direction == LayoutDirection.Rtl) Rect(410, 0, 800, 800) else Rect(0, 0, 390, 800),
          listOf(testFold(Rect(0, 390, 800, 410))) to Rect(0, 0, 800, 390),
          listOf(testFold(Rect(0, 150, 800, 800))) to Rect(0, 0, 800, 150),
        )
      var listId: Int? = null
      for ((features, pane) in cases) {
        composeRule.runOnIdle { runBlocking { sheetFeatures.publish(features) } }
        composeRule.waitForIdle()
        val surface = effortSheetSurfaceBounds(dialog)
        assertTrue("Actual Branch Material Surface $surface must fit Activity pane $pane", pane.contains(surface))
        assertTrue("Safe remaps keep the native branch window", dialog === ShadowDialog.getLatestDialog())
        val list = branchList()
        if (listId != null) {
          assertEquals(listId, list.fetchSemanticsNode().id)
          assertTrue(
            "A safe remap must retain reading position before any new scroll",
            list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
          )
        }
        list.performScrollToNode(hasText("Release plan 12"))
        branchRow(12).assertIsDisplayed()
        listId = list.fetchSemanticsNode().id
        assertTrue(list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
      }
      composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
      assertActionsThenDismiss()
      editor.assertTextEquals("branch reading draft")
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      assertEquals(TextRange(2, 7), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsHeldTouchAfterUnsafeRecovery() = assertTerminalBranchInput(keyboard = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsHeldEnterAfterUnsafeRecovery() = assertTerminalBranchInput(keyboard = true)

  private fun assertTerminalBranchInput(keyboard: Boolean) {
    val postHistoryListReply = BranchPostHistoryListReplyHold()
    withBranchRequests(holdPostHistoryListReply = postHistoryListReply) { _, calls, release ->
      val old = openBranchSheet(calls)
      val row = branchRow(2).assertIsEnabled().assertIsDisplayed()
      val bounds = row.getUnclippedBoundsInRoot()
      val x = (bounds.left.value + bounds.right.value) / 2
      val y = (bounds.top.value + bounds.bottom.value) / 2
      if (keyboard) {
        composeRule.runOnIdle { assertTrue(sheetComposeView(old).requestFocusFromTouch()) }
        row.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
        row.assertIsFocused()
      }
      val time = SystemClock.uptimeMillis()
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        if (keyboard) {
          assertTrue(checkNotNull(old.window).decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        } else {
          assertTrue(sheetTouch(old, MotionEvent.ACTION_DOWN, x, y, time, time))
        }
        val deliveries = sheetFeatures.deliveries
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
        assertEquals(deliveries + 2, sheetFeatures.deliveries)
        assertTrue("Release reaches the still-attached original branch window", old.isShowing)
        if (keyboard) {
          checkNotNull(old.window).decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        } else {
          sheetTouch(old, MotionEvent.ACTION_UP, x, y, time, time + 40)
        }
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      assertEquals("Recovered geometry cannot authorize A's held input", 0, calls.count { it.method == "sessions.branches.switch" })
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val fresh = openBranchSheet(calls)
      assertNotSame(old.window, fresh.window)
      postHistoryListReply.armed.complete(Unit)
      branchRow(2).performTouchInput {
        down(center)
        up()
      }
      awaitPostHistoryBranchList(postHistoryListReply)
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .lastOrNull()
          ?.entryId,
      )
      assertFalse("The post-history listing reply is still held", release.isCompleted)
      assertTrue("The switch has not completed at transcript publication", controller.sessionBranchSwitching.value)
      assertFalse("The original opening remains retired", old.isShowing)
      assertTrue("The fresh native dialog remains open until switch completion", fresh.isShowing)
      composeRule.onNode(isDialog()).assertExists()
      composeRule.onNodeWithText("Release plan 02: review this alternative before preparing the release.").assertExists()

      composeRule.runOnIdle { release.complete(Unit) }
      awaitBranchSwitch(calls)
      assertFalse("The completed fresh opening must close", fresh.isShowing)
      composeRule.onNode(isDialog()).assertDoesNotExist()
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .lastOrNull()
          ?.entryId,
      )
      assertEquals(1, calls.count { it.method == "sessions.branches.switch" })
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsQueuedSelectionAcrossAuthoritativeAba() = assertStaleBranchTarget(refresh = false, aba = true)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsQueuedRefreshAcrossAuthoritativeAba() = assertStaleBranchTarget(refresh = true, aba = true)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsQueuedSelectionAfterSessionChange() = assertStaleBranchTarget(refresh = false, aba = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsQueuedRefreshAfterSessionChange() = assertStaleBranchTarget(refresh = true, aba = false)

  private fun assertStaleBranchTarget(
    refresh: Boolean,
    aba: Boolean,
  ) = withBranchRequests { model, calls, _ ->
    val action =
      if (refresh) {
        composeRule.onNodeWithContentDescription(nativeString("Chat actions")).performClick()
        checkNotNull(
          composeRule
            .onNodeWithText(nativeString("Switch branch"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      } else {
        openBranchSheet(calls)
        checkNotNull(branchRow(2).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
      }
    val before = controller.selectionGeneration.value
    val original = controller.sessionKey.value
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      val beforeDispatch = calls.toList()
      val operation = queueBranchAction(action)
      assertEquals("The tested operation must still be queued before the owner changes", beforeDispatch, calls.toList())
      // Main.immediate would publish inline on Main; keep real selection work on IO.
      runBlocking(Dispatchers.IO) {
        withTimeout(5_000) {
          controller.switchSession("agent:main:branch-other", "main")
          if (aba) controller.switchSession(original, "main")
          while (controller.historyLoading.value || controller.sessionBranchesLoading.value) delay(1)
          if (aba) controller.sessionBranches.first { it.size == 12 }
        }
      }
      assertTrue(controller.selectionGeneration.value > before)
      val authoritative = controller.selectionGeneration.value

      fun assertMirrorGap() {
        assertEquals("The authoritative generation must remain fixed during dispatch", authoritative, controller.selectionGeneration.value)
        assertEquals("The displayed generation must still lag during dispatch", before, model.chatSelectionGeneration.value)
      }
      assertMirrorGap()
      if (aba) {
        assertEquals(original, controller.sessionKey.value)
        assertTrue(controller.sessionBranches.value.any { it.leafEntryId == "android-screenshot-branch-02" && !it.active })
      }
      calls.clear()
      val forbiddenMethod = if (refresh) "sessions.branches.list" else "sessions.branches.switch"
      runBlocking {
        withTimeout(5_000) {
          while (true) {
            assertMirrorGap()
            composeRule.mainClock.advanceTimeBy(0, ignoreFrameDuration = true)
            assertMirrorGap()
            if (calls.any { it.method == forbiddenMethod }) break
            if (operation.isCompleted) {
              assertFalse("The queued operation must finish normally, not be canceled before admission", operation.isCancelled)
              break
            }
            delay(1)
          }
        }
      }
      assertMirrorGap()
      assertEquals(
        "The queued opening cannot borrow the new owner or ABA generation",
        0,
        calls.count { it.method == forbiddenMethod },
      )
    }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRejectsSavedSelectionAfterUnsafeRecovery() =
    withBranchRequests { _, calls, _ ->
      val old = openBranchSheet(calls)
      val select = checkNotNull(branchRow(2).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
        assertTrue(old.isShowing)
        select()
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val fresh = openBranchSheet(calls)
      assertTrue("Explicit reopening creates a usable branch window", fresh.isShowing)
      assertNotSame(old.window, fresh.window)
      branchRow(2).assertIsEnabled()
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningRefreshesAndDismissesWithoutAdmin() =
    withBranchRequests { model, calls, _ ->
      composeRule.runOnIdle { runtimeScopes().value = listOf("operator.read") }
      composeRule.waitUntil { "operator.admin" !in model.operatorScopes.value }
      val old = openBranchSheet(calls)
      val read = calls.single { it.method == "sessions.branches.list" }
      assertEquals(JsonPrimitive(AndroidScreenshotFixture.mainSessionKey), read.params["sessionKey"])
      assertEquals(JsonPrimitive("main"), read.params["agentId"])
      branchRow(2).assertIsNotEnabled()
      composeRule.runOnIdle { old.onBackPressedDispatcher.onBackPressed() }
      assertActionsThenDismiss()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchRowsDisableForPendingRun() =
    withBranchRequests { model, calls, _ ->
      val assertDraft = prepareBranchEligibilityDraft()
      composeRule.runOnIdle { controllerFlow<Int>("_pendingRunCount").value = 1 }
      composeRule.waitUntil { model.pendingRunCount.value == 1 }
      val dialog = openBranchSheet(calls)
      val read = calls.single { it.method == "sessions.branches.list" }
      assertEquals(JsonPrimitive(AndroidScreenshotFixture.mainSessionKey), read.params["sessionKey"])
      assertEquals(JsonPrimitive("main"), read.params["agentId"])
      branchList().performScrollToNode(hasText("Release plan 12"))
      val assertReading = captureBranchEligibilityReading(dialog)
      assertBranchMutationInputs(model, pendingRuns = 1)
      branchRow(12).assertIsDisplayed().assertIsNotEnabled()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })

      composeRule.runOnIdle { controllerFlow<Int>("_pendingRunCount").value = 0 }
      composeRule.waitUntil { model.pendingRunCount.value == 0 }
      composeRule.waitForIdle()
      assertBranchMutationInputs(model)
      assertReading()
      branchRow(12).assertIsDisplayed().assertIsEnabled()
      composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
      assertActionsThenDismiss()
      assertDraft()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchRowsDisableUntilOutboxRestored() =
    withBranchRequests { model, calls, _ ->
      val assertDraft = prepareBranchEligibilityDraft()
      val dialog = openBranchSheet(calls)
      assertEquals(1, calls.count { it.method == "sessions.branches.list" })
      branchList().performScrollToNode(hasText("Release plan 12"))
      branchRow(12).assertIsDisplayed().assertIsEnabled()
      val assertReading = captureBranchEligibilityReading(dialog)
      // The opening's read may publish restoration, so change it only after that read settles.
      composeRule.runOnIdle { controllerFlow<Boolean>("_outboxPresentationRestored").value = false }
      composeRule.waitUntil { !model.chatOutboxPresentationRestored.value }
      composeRule.waitForIdle()
      assertBranchMutationInputs(model, restored = false)
      assertReading()
      branchRow(12).assertIsDisplayed().assertIsNotEnabled()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })

      composeRule.runOnIdle { controllerFlow<Boolean>("_outboxPresentationRestored").value = true }
      composeRule.waitUntil { model.chatOutboxPresentationRestored.value }
      composeRule.waitForIdle()
      assertBranchMutationInputs(model)
      assertReading()
      branchRow(12).assertIsDisplayed().assertIsEnabled()
      composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
      assertActionsThenDismiss()
      assertDraft()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchRowsRespectCanonicalOutboxScope() =
    withBranchRequests { model, calls, _ ->
      val assertDraft = prepareBranchEligibilityDraft()
      val dialog = openBranchSheet(calls)
      branchList().performScrollToNode(hasText("Release plan 12"))
      branchRow(12).assertIsDisplayed().assertIsEnabled()
      val assertReading = captureBranchEligibilityReading(dialog)
      val queued =
        ChatOutboxItem(
          id = "branch-eligibility-queued",
          sessionKey = AndroidScreenshotFixture.mainSessionKey,
          text = "Queued branch eligibility message",
          thinkingLevel = "medium",
          createdAtMs = 1_700_000_000_000,
          status = ChatOutboxStatus.Queued,
          retryCount = 0,
          lastError = null,
          ownerAgentId = "main",
        )
      val cases =
        listOf(
          queued to true,
          queued.copy(id = "branch-eligibility-failed", status = ChatOutboxStatus.Failed, lastError = "Synthetic delivery failure") to true,
          queued.copy(id = "branch-eligibility-ownerless", ownerAgentId = null) to true,
          queued.copy(id = "branch-eligibility-other-session", sessionKey = "agent:main:branch-eligibility-other") to false,
          queued.copy(id = "branch-eligibility-other-agent", sessionKey = "agent:other:branch-eligibility", ownerAgentId = "other") to false,
        )
      for ((item, blocksSwitch) in cases) {
        val items = listOf(item)
        composeRule.runOnIdle { controllerFlow<List<ChatOutboxItem>>("_outboxItems").value = items }
        composeRule.waitUntil { model.chatOutboxItems.value == items }
        composeRule.waitForIdle()
        assertBranchMutationInputs(model, outbox = items)
        assertReading()
        if (item.ownerAgentId == null) {
          assertTrue(
            "The canonical ownerless blocker is excluded from the displayed session outbox",
            outboxItemsForSession(items, AndroidScreenshotFixture.mainSessionKey, AndroidScreenshotFixture.mainSessionKey, "main").isEmpty(),
          )
        }
        val row = branchRow(12).assertIsDisplayed()
        if (blocksSwitch) row.assertIsNotEnabled() else row.assertIsEnabled()
        assertEquals("Eligibility changes do not dispatch a switch", 0, calls.count { it.method == "sessions.branches.switch" })
      }

      composeRule.runOnIdle { controllerFlow<List<ChatOutboxItem>>("_outboxItems").value = emptyList() }
      composeRule.waitUntil { model.chatOutboxItems.value.isEmpty() }
      composeRule.waitForIdle()
      assertBranchMutationInputs(model)
      assertReading()
      branchRow(12).assertIsDisplayed().assertIsEnabled()
      branchList().performScrollToNode(hasText("Release plan 02"))
      branchRow(2).assertIsEnabled().performTouchInput {
        down(center)
        up()
      }
      awaitBranchSwitch(calls)
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .lastOrNull()
          ?.entryId,
      )
      composeRule.waitForIdle()
      assertFalse("The completed eligible selection must close its opening", dialog.isShowing)
      composeRule.onNode(isDialog()).assertDoesNotExist()
      composeRule.onNodeWithText("Release plan 02: review this alternative before preparing the release.").assertExists()
      val switched = calls.single { it.method == "sessions.branches.switch" }
      assertEquals(JsonPrimitive(AndroidScreenshotFixture.mainSessionKey), switched.params["sessionKey"])
      assertEquals(JsonPrimitive("main"), switched.params["agentId"])
      assertEquals(JsonPrimitive("android-screenshot-branch-02"), switched.params["leafEntryId"])
      assertDraft()
    }

  private fun prepareBranchEligibilityDraft(): () -> Unit {
    val editor = composerEditor()
    editor.performTextReplacement("branch eligibility draft")
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(2, 7, false)) }
    val editorId = editor.fetchSemanticsNode().id
    return {
      editor.assertTextEquals("branch eligibility draft")
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      assertEquals(TextRange(2, 7), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }
  }

  private fun captureBranchEligibilityReading(dialog: ComponentDialog): () -> Unit {
    val list = branchList().fetchSemanticsNode()
    val position = list.config[SemanticsProperties.VerticalScrollAxisRange].value()
    assertTrue("The branch list must have a reading position to preserve", position > 0f)
    return {
      assertTrue("Eligibility changes retain the native opening", dialog.isShowing && dialog === ShadowDialog.getLatestDialog())
      val current = branchList().fetchSemanticsNode()
      assertEquals(list.id, current.id)
      assertEquals("Eligibility changes preserve reading position", position, current.config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
    }
  }

  private fun assertBranchMutationInputs(
    model: MainViewModel,
    pendingRuns: Int = 0,
    restored: Boolean = true,
    outbox: List<ChatOutboxItem> = emptyList(),
  ) {
    assertTrue("The row has admin permission", "operator.admin" in runtimeScopes().value)
    assertTrue("The displayed row has admin permission", "operator.admin" in model.operatorScopes.value)
    assertFalse("The branch read has completed", controller.sessionBranchesLoading.value)
    assertFalse("The displayed row is not loading", model.chatSessionBranchesLoading.value)
    assertFalse("No branch switch is in flight", controller.sessionBranchSwitching.value)
    assertFalse("The displayed row is not switching", model.chatSessionBranchSwitching.value)
    assertEquals(pendingRuns, controller.pendingRunCount.value)
    assertEquals(pendingRuns, model.pendingRunCount.value)
    assertEquals(restored, controller.outboxPresentationRestored.value)
    assertEquals(restored, model.chatOutboxPresentationRestored.value)
    assertEquals(outbox, controller.outboxItems.value)
    assertEquals(outbox, model.chatOutboxItems.value)
    assertTrue(controller.sessionBranches.value.any { it.leafEntryId == "android-screenshot-branch-12" && !it.active })
    assertTrue(model.chatSessionBranches.value.any { it.leafEntryId == "android-screenshot-branch-12" && !it.active })
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchSelectionRechecksAuthoritativeEligibilityBeforeQueuedDispatch() =
    withBranchRequests { _, calls, _ ->
      val cases = listOf("admin", "loading", "active", "missing", "switching")
      for (condition in cases) {
        branchDiagnosticCase = condition
        val dialog = openBranchSheet(calls)
        val select = checkNotNull(branchRow(2).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val branches = controller.sessionBranches.value
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
          val beforeDispatch = calls.toList()
          assertTrue(select())
          assertEquals("The tested selection must still be queued before eligibility changes", beforeDispatch, calls.toList())
          when (condition) {
            "admin" -> {
              runtimeScopes().value = listOf("operator.read")
            }

            "loading" -> {
              controllerFlow<Boolean>("_sessionBranchesLoading").value = true
            }

            "switching" -> {
              controllerFlow<Boolean>("_sessionBranchSwitching").value = true
            }

            "active" -> {
              controllerFlow<List<ai.openclaw.app.chat.SessionBranch>>("_sessionBranches").value =
                branches.map { it.copy(active = it.leafEntryId == "android-screenshot-branch-02") }
            }

            "missing" -> {
              controllerFlow<List<ai.openclaw.app.chat.SessionBranch>>("_sessionBranches").value =
                branches.filterNot { it.leafEntryId == "android-screenshot-branch-02" }
            }
          }
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("Queued selection must recheck $condition", 0, calls.count { it.method == "sessions.branches.switch" })
        composeRule.runOnIdle {
          runtimeScopes().value = listOf("operator.admin")
          controllerFlow<Boolean>("_sessionBranchesLoading").value = false
          controllerFlow<Boolean>("_sessionBranchSwitching").value = false
          controllerFlow<List<ai.openclaw.app.chat.SessionBranch>>("_sessionBranches").value = branches
          dialog.onBackPressedDispatcher.onBackPressed()
        }
        assertActionsThenDismiss()
      }
      branchDiagnosticCase = "eligible"
      openBranchSheet(calls)
      branchRow(2).assertIsEnabled().performClick()
      awaitBranchSwitch(calls)
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .lastOrNull()
          ?.entryId,
      )
      assertEquals(1, calls.count { it.method == "sessions.branches.switch" })
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun branchOpeningPreservesAdmittedSwitchAndReplacementWindow() =
    withBranchRequests(hold = "sessions.branches.switch") { _, calls, release ->
      val old = openBranchSheet(calls)
      branchRow(2).performClick()
      awaitBranchSwitch(calls, BranchSwitchPhase.Admitted)
      composeRule.runOnUiThread {
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
      }
      composeRule.waitForIdle()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val fresh = openBranchSheet(calls)
      assertNotSame(old.window, fresh.window)
      assertTrue("The admitted switch remains in flight while B is open", controller.sessionBranchSwitching.value)
      branchRow(2).assertIsNotEnabled()
      val reads = calls.count { it.method == "sessions.branches.list" }
      composeRule.runOnIdle { release.complete(Unit) }
      awaitBranchSwitch(calls)
      val switched = calls.single { it.method == "sessions.branches.switch" }
      assertEquals(JsonPrimitive(AndroidScreenshotFixture.mainSessionKey), switched.params["sessionKey"])
      assertEquals(JsonPrimitive("main"), switched.params["agentId"])
      assertEquals(JsonPrimitive("android-screenshot-branch-02"), switched.params["leafEntryId"])
      assertEquals(
        "android-screenshot-branch-02",
        controller.messages.value
          .last()
          .entryId,
      )
      assertEquals("Only the controller performs post-switch reconciliation", reads + 1, calls.count { it.method == "sessions.branches.list" })
      assertTrue("Completion retires only its origin, never replacement B", fresh.isShowing)
    }

  @Test
  @Config(
    sdk = [34],
    qualifiers = "w1000dp-h1000dp-mdpi",
    instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"],
  )
  fun branchSelectionSemanticsFollowSuccessfulSwitchAndReopen() {
    withBranchRequests { _, calls, _ ->
      openBranchSheet(calls)
      val original = branchRow(1)
      val alternative = branchRow(2)
      original.assertIsDisplayed()
      original.assertIsNotEnabled()
      original.assertIsSelected()
      alternative.assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
      alternative.assertIsEnabled()
      alternative.performClick()
      composeRule.waitForIdle()
      awaitBranchSwitch(calls)
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val request = calls.single { it.method == "sessions.branches.switch" }
      assertEquals(JsonPrimitive("android-screenshot-branch-02"), request.params["leafEntryId"])

      openBranchSheet(calls)
      branchRow(1).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
      branchRow(1).assertIsEnabled()
      branchRow(2).assertIsSelected()
      branchRow(2).assertIsNotEnabled()
      assertEquals(1, calls.count { it.method == "sessions.branches.switch" })
    }
  }

  @Test
  @Config(
    sdk = [34],
    qualifiers = "w1000dp-h1000dp-mdpi",
    instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"],
  )
  fun branchSelectionSemanticsRemainDistinctWhenReadOnly() {
    withBranchRequests { model, calls, _ ->
      composeRule.runOnIdle { runtimeScopes().value = listOf("operator.read") }
      composeRule.waitUntil { "operator.admin" !in model.operatorScopes.value }
      val dialog = openBranchSheet(calls)
      val original = branchRow(1)
      val alternative = branchRow(2)
      original.assertIsNotEnabled()
      alternative.assertIsNotEnabled()
      alternative.assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
      original.assertIsSelected()
      composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
      composeRule.waitForIdle()
      assertActionsThenDismiss()
      assertEquals(0, calls.count { it.method == "sessions.branches.switch" })
    }
  }

  private fun branchRow(index: Int) = composeRule.onNode(hasText("Release plan ${index.toString().padStart(2, '0')}") and hasClickAction() and hasAnyAncestor(isDialog()))

  private fun branchList() = composeRule.onNode(hasScrollAction() and hasAnyAncestor(isDialog()))

  private fun openBranchSheet(calls: Collection<BranchRequest>): ComponentDialog {
    val previousJobs = calls.mapTo(mutableSetOf()) { it.job }
    composeRule.onNodeWithContentDescription(nativeString("Chat actions")).performClick()
    composeRule.onNodeWithText(nativeString("Switch branch")).assertIsEnabled().performClick()
    // Loading stays false while the opening waits for its first Room read.
    var refresh: Job? = null
    composeRule.waitUntil {
      composeRule.runOnIdle {
        refresh = refresh ?: calls.firstOrNull { it.method == "sessions.branches.list" && it.job !in previousJobs }?.job
        refresh?.isCompleted == true && !controller.sessionBranchesLoading.value
      }
    }
    assertFalse("The opening read must finish normally", checkNotNull(refresh).isCancelled)
    composeRule.onNode(isDialog()).assertExists()
    branchRow(2).assertIsDisplayed()
    return checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
  }

  private enum class BranchSwitchPhase { Admitted, Completed }

  /**
   * Waits for selection admission or completion. Its Room work resumes from the
   * database's IO context, which Compose idling cannot see, so a wall-clock poll races slow hosts.
   */
  private fun awaitBranchSwitch(
    calls: Collection<BranchRequest>,
    phase: BranchSwitchPhase = BranchSwitchPhase.Completed,
  ) {
    val selection =
      object : IdlingResource {
        override val isIdleNow: Boolean
          get() {
            val request = calls.lastOrNull { it.method == "sessions.branches.switch" } ?: return false
            return phase == BranchSwitchPhase.Admitted || request.job.isCompleted
          }

        override fun getDiagnosticMessageIfBusy(): String =
          "Branch switch requests=${calls.count { it.method == "sessions.branches.switch" }} " +
            "switching=${controller.sessionBranchSwitching.value} loading=${controller.sessionBranchesLoading.value}"
      }
    composeRule.registerIdlingResource(selection)
    try {
      composeRule.waitForIdle()
    } finally {
      composeRule.unregisterIdlingResource(selection)
    }
    if (phase == BranchSwitchPhase.Completed) {
      assertFalse("The admitted switch has settled", controller.sessionBranchSwitching.value)
    }
  }

  private fun awaitPostHistoryBranchList(hold: BranchPostHistoryListReplyHold) {
    val postHistoryList =
      object : IdlingResource {
        override val isIdleNow: Boolean
          get() = hold.reached.isCompleted

        override fun getDiagnosticMessageIfBusy(): String = "The post-history branch list reply has not been reached"
      }
    composeRule.registerIdlingResource(postHistoryList)
    try {
      composeRule.waitForIdle()
    } finally {
      composeRule.unregisterIdlingResource(postHistoryList)
    }
  }

  private fun showBranchChat(direction: LayoutDirection = LayoutDirection.Ltr): MainViewModel {
    closeNodeRuntimeTestFixture(runtime)
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Branches)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    controller =
      NodeRuntime::class.java
        .getDeclaredField("chat")
        .apply { isAccessible = true }
        .get(runtime) as ChatController
    setApplicationRuntime(runtime)
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model =
      showChat(
        viewportWidth = 720.dp,
        viewportHeight = { 720.dp },
        expectedMessageCount = 2,
        layoutDirection = { direction },
        scene = AndroidScreenshotScene.Branches,
      )
    // Room-backed startup and its ViewModel bridges must participate in Compose idleness.
    val readiness =
      object : IdlingResource {
        override val isIdleNow: Boolean
          get() =
            model.chatSessionBranches.value.size == 12 &&
              model.chatOutboxPresentationRestored.value &&
              !model.chatSessionBranchesLoading.value

        override fun getDiagnosticMessageIfBusy(): String =
          "Branch fixture branches=${controller.sessionBranches.value.size}/${model.chatSessionBranches.value.size} " +
            "restored=${controller.outboxPresentationRestored.value}/${model.chatOutboxPresentationRestored.value} " +
            "loading=${controller.sessionBranchesLoading.value}/${model.chatSessionBranchesLoading.value}"
      }
    composeRule.registerIdlingResource(readiness)
    try {
      composeRule.waitForIdle()
    } finally {
      composeRule.unregisterIdlingResource(readiness)
    }
    assertEquals(0, controller.pendingRunCount.value)
    return model
  }

  private data class BranchRequest(
    val method: String,
    val params: JsonObject,
    val job: Job,
  )

  private class BranchPostHistoryListReplyHold {
    val armed = CompletableDeferred<Unit>()
    val reached = CompletableDeferred<Unit>()
  }

  private fun branchEffectJobs(): Set<Job> {
    val jobs = mutableSetOf<Job>()

    fun collect(parent: Job) {
      for (child in parent.children) {
        if (jobs.add(child)) collect(child)
      }
    }
    collect(branchRootEffectJob)
    return jobs
  }

  private fun queueBranchAction(action: () -> Boolean): Job {
    val before = branchEffectJobs()
    assertTrue(action())
    val added = branchEffectJobs() - before
    val operations = added.filter { job -> job.children.none { it in added } }
    assertEquals("The real callback must queue one unambiguous new operation Job", 1, operations.size)
    return operations.single().also {
      assertFalse("The captured operation must still be queued", it.isCompleted)
    }
  }

  private fun disposeBranchFixture(
    release: CompletableDeferred<Unit>,
    observedJobs: Collection<Job>,
  ) {
    val children = branchEffectJobs()
    try {
      composeRule.runOnUiThread { branchRootView.disposeComposition() }
    } finally {
      release.complete(Unit)
      composeRule.mainClock.autoAdvance = true
    }
    composeRule.waitUntil(timeoutMillis = 5_000) {
      children.all { it.isCompleted } && observedJobs.all { it.isCompleted }
    }
    println("Branch fixture cleanup completed: ${children.size} root descendants, ${observedJobs.size} observed RPC jobs")
  }

  private fun withBranchRequests(
    hold: String? = null,
    direction: LayoutDirection = LayoutDirection.Ltr,
    holdPostHistoryListReply: BranchPostHistoryListReplyHold? = null,
    assertions: (MainViewModel, ConcurrentLinkedQueue<BranchRequest>, CompletableDeferred<Unit>) -> Unit,
  ) {
    val model = showBranchChat(direction)
    val calls = ConcurrentLinkedQueue<BranchRequest>()
    val observedJobs = ConcurrentLinkedQueue<Job>()
    val release = CompletableDeferred<Unit>()
    val switchJob = CompletableDeferred<Job>()
    val historyReturned = CompletableDeferred<Unit>()
    val diagnosticRequests = AtomicInteger()
    val diagnosticEvents = AtomicInteger()
    val diagnosticJobs = ConcurrentLinkedQueue<Pair<Int, Job>>()
    val diagnosticLog = ConcurrentLinkedQueue<Pair<Int, String>>()

    fun recordDiagnostic(event: String) {
      val sequence = diagnosticEvents.incrementAndGet()
      if (sequence <= 64) diagnosticLog.add(sequence to event)
    }

    val field = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val original = field.get(controller) as suspend (String, String, String?) -> String
    val request: suspend (String, String, String?) -> String = { gateway, method, params ->
      val label =
        when (method) {
          "sessions.branches.list" -> "list"
          "sessions.branches.switch" -> "switch"
          "chat.history" -> "history"
          else -> null
        }
      val requestId = if (label == null) 0 else diagnosticRequests.incrementAndGet()

      fun recordPhase(phase: String) {
        if (requestId in 1..16) recordDiagnostic("$requestId:$label:$phase")
      }

      if (requestId in 1..16) {
        val job = currentCoroutineContext().job
        diagnosticJobs.add(requestId to job)
        recordPhase("entered")
        job.invokeOnCompletion { recordPhase(if (job.isCancelled) "job-cancelled" else "job-completed") }
      }
      if (method.startsWith("sessions.branches.")) {
        val job = currentCoroutineContext().job
        observedJobs.add(job)
        assertEquals(AndroidScreenshotFixture.gatewayId, gateway)
        calls.add(BranchRequest(method, Json.parseToJsonElement(checkNotNull(params)).jsonObject, job))
        if (method == hold) {
          recordPhase("held")
          release.await()
          recordPhase("released")
        }
      }
      val response =
        try {
          original(gateway, method, params)
        } catch (failure: Throwable) {
          recordPhase("threw")
          throw failure
        }
      recordPhase("returned")
      if (holdPostHistoryListReply?.armed?.isCompleted == true) {
        val job = currentCoroutineContext().job
        if (method == "sessions.branches.switch") {
          assertEquals(JsonPrimitive("android-screenshot-branch-02"), Json.parseToJsonElement(checkNotNull(params)).jsonObject["leafEntryId"])
          assertTrue("Only the fresh positive switch owns the reply hold", switchJob.complete(job))
        } else if (switchJob.isCompleted && switchJob.await() === job) {
          when (method) {
            "chat.history" -> {
              historyReturned.complete(Unit)
            }

            "sessions.branches.list" -> {
              // Initial/reopen reads and other jobs must not be held with this switch's reply.
              assertTrue("Hold only the listing after this switch's history reply", historyReturned.isCompleted)
              assertEquals(
                "android-screenshot-branch-02",
                controller.messages.value
                  .lastOrNull()
                  ?.entryId,
              )
              assertTrue("Hold one post-history listing reply", holdPostHistoryListReply.reached.complete(Unit))
              recordPhase("reply-held")
              release.await()
              recordPhase("reply-released")
            }
          }
        }
      }
      response
    }
    var primaryFailure: Throwable? = null
    try {
      field.set(controller, request)
      assertions(model, calls, release)
    } catch (failure: Throwable) {
      primaryFailure = failure
      // Snapshot before disposal releases gates or cancels jobs. Never log RPC values or errors.
      // These bounded observations do not drain a dispatcher or alter the original timeout.
      runCatching {
        val jobs =
          diagnosticJobs.map { (id, job) ->
            "$id:active=${job.isActive},completed=${job.isCompleted},cancelled=${job.isCancelled}"
          }
        val events = diagnosticLog.sortedBy { it.first }.joinToString(";") { (sequence, event) -> "$sequence:$event" }
        println(
          "Branch diagnostic case=$branchDiagnosticCase " +
            "loading=${controller.sessionBranchesLoading.value}/${model.chatSessionBranchesLoading.value} " +
            "switching=${controller.sessionBranchSwitching.value}/${model.chatSessionBranchSwitching.value} " +
            "historyLoading=${controller.historyLoading.value} releaseCompleted=${release.isCompleted} " +
            "autoAdvance=${composeRule.mainClock.autoAdvance} " +
            "requests=${diagnosticRequests.get()} droppedEvents=${(diagnosticEvents.get() - 64).coerceAtLeast(0)} " +
            "jobs=$jobs events=[$events]",
        )
      }
      throw failure
    } finally {
      branchDiagnosticCase = "default"
      val cleanupFailure = runCatching { disposeBranchFixture(release, observedJobs) }.exceptionOrNull()
      val restoreFailure = runCatching { field.set(controller, original) }.exceptionOrNull()
      if (cleanupFailure != null && restoreFailure != null) cleanupFailure.addSuppressed(restoreFailure)
      (cleanupFailure ?: restoreFailure)?.let { failure ->
        if (primaryFailure != null) primaryFailure.addSuppressed(failure) else throw failure
      }
    }
  }

  @Suppress("UNCHECKED_CAST")
  private fun runtimeScopes() =
    NodeRuntime::class.java
      .getDeclaredField("_operatorScopes")
      .apply { isAccessible = true }
      .get(runtime) as MutableStateFlow<List<String>>

  @Suppress("UNCHECKED_CAST")
  private fun <T> controllerFlow(name: String) =
    ChatController::class.java
      .getDeclaredField(name)
      .apply { isAccessible = true }
      .get(controller) as MutableStateFlow<T>

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortHeldDragPreviewsGaugeAndCommitsOnlyOnRelease() =
    withEffortRequests { model, requests, release ->
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"reason":"patch","session":{"key":"${controller.sessionKey.value}","fastMode":true,"effectiveFastMode":true}}""",
        )
      }
      assertEffortGauge("low", fast = true)
      val lowGauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage().asAndroidBitmap()
      val dialog = openEffortSheet()
      val (x, y, time) = startEffortDrag(dialog)
      assertEquals("Preview must not dispatch", 0, requests.size)
      assertEquals("Preview must not mutate the authoritative setting", "low", model.chatThinkingLevel.value)
      assertEffortGauge("high", fast = true)
      val previewGauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage().asAndroidBitmap()
      assertFalse("Fast mode must not mask the previewed effort", lowGauge.sameAs(previewGauge))
      composeRule.runOnUiThread { sheetTouch(dialog, MotionEvent.ACTION_UP, x, y, time, time + 80) }
      composeRule.waitUntil { requests.size == 1 }
      assertEquals(JsonPrimitive("high"), requests.single().second["thinkingLevel"])
      composeRule.runOnIdle { release.complete(Unit) }
      composeRule.waitUntil { model.chatThinkingLevel.value == "high" }
      assertEffortGauge("high", fast = true)
      assertTrue(dialog.isShowing)
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortCancelledDragAndRejectedReleaseRestoreAuthoritativeGauge() =
    withEffortRequests { model, requests, release ->
      val dialog = openEffortSheet()
      val (x, y, time) = startEffortDrag(dialog)
      composeRule.runOnUiThread { sheetTouch(dialog, MotionEvent.ACTION_CANCEL, x, y, time, time + 80) }
      composeRule.waitForIdle()
      assertEquals("A cancelled drag must not dispatch", 0, requests.size)
      assertEffortGauge("low")
      effortSlider().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Low")))

      val (nextX, nextY, nextTime) = startEffortDrag(dialog)
      composeRule.runOnUiThread { sheetTouch(dialog, MotionEvent.ACTION_UP, nextX, nextY, nextTime, nextTime + 80) }
      composeRule.waitUntil { requests.size == 1 }
      composeRule.runOnIdle {
        release.completeExceptionally(GatewayRequestRejected(ErrorShape("FORBIDDEN", "Effort update rejected")))
      }
      composeRule.waitUntil {
        composeRule.runOnIdle { model.chatThinkingLevel.value == "low" && model.chatPendingSessionSettingsKeys.value.isEmpty() }
      }
      assertEffortGauge("low")
      effortSlider().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Low")))
      assertTrue(dialog.isShowing)
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortModelChangeResetsHeldPreviewWithoutReplacingNativeSheet() =
    withEffortRequests { model, requests, release ->
      val dialog = openEffortSheet()
      val staleSelect = checkNotNull(effortSlider().fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
      val (x, y, time) = startEffortDrag(dialog)
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"session":{"key":"${controller.sessionKey.value}","modelProvider":"openai","model":"effort-proof-second"}}""",
        )
      }
      composeRule.waitUntil { model.chatSelectedModelRef.value == "openai/effort-proof-second" }
      composeRule.runOnUiThread { staleSelect(0f) }
      assertEquals("A saved callback must reject the new model before recomposition", 0, requests.size)
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      assertTrue("A model change must preserve the same native sheet", dialog.isShowing)
      assertTrue(dialog === ShadowDialog.getLatestDialog())
      assertEffortGauge("low")
      effortSlider().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Low")))
      composeRule.runOnUiThread { sheetTouch(dialog, MotionEvent.ACTION_UP, x, y, time, time + 80) }
      composeRule.waitForIdle()
      assertEquals("The old model's held gesture cannot commit to the new model", 0, requests.size)
      val (nextX, nextY, nextTime) = startEffortDrag(dialog)
      composeRule.runOnUiThread { sheetTouch(dialog, MotionEvent.ACTION_UP, nextX, nextY, nextTime, nextTime + 80) }
      composeRule.waitUntil { requests.size == 1 }
      composeRule.runOnIdle { release.complete(Unit) }
      composeRule.waitUntil { model.chatThinkingLevel.value == "high" }
      assertTrue(dialog.isShowing)
    }

  private fun assertEffortGauge(
    level: String,
    fast: Boolean = false,
  ) {
    composeRule
      .onNode(hasContentDescription(nativeString("Thinking")) and hasAnyDescendant(hasTestTag("chat-thinking-gauge")), useUnmergedTree = true)
      .assert(
        SemanticsMatcher.expectValue(
          SemanticsProperties.StateDescription,
          chatThinkingChipStateDescription(
            fast,
            level,
            listOf(ChatThinkingLevelOption("off", "off"), ChatThinkingLevelOption("low", "low"), ChatThinkingLevelOption("high", "high")),
          ),
        ),
      )
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortOpeningRejectsHeldSliderReleaseAfterUnsafeRecovery() =
    withEffortRequests { model, requests, release ->
      val editor = composerEditor()
      editor.performTextReplacement("retained effort draft")
      editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(3, 8, false)) }
      val editorId = editor.fetchSemanticsNode().id
      val old = openEffortSheet()
      val (x, y, time) = startEffortDrag(old)
      assertEquals("Preview must not dispatch a request", 0, requests.size)
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        val deliveries = sheetFeatures.deliveries
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
        assertEquals(deliveries + 2, sheetFeatures.deliveries)
        assertTrue("Original UP must reach the still-attached A window", old.isShowing)
        sheetTouch(old, MotionEvent.ACTION_UP, x, y, time, time + 80)
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      assertEquals("A's recognized drag cannot commit after unsafe-to-safe recovery", 0, requests.size)
      composeRule.onNode(isDialog()).assertDoesNotExist()
      editor.assertTextEquals("retained effort draft")
      assertEquals(editorId, editor.fetchSemanticsNode().id)
      assertEquals(TextRange(3, 8), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])

      val fresh = openEffortSheet()
      assertNotSame(old.window, fresh.window)
      composeRule.runOnIdle { runBlocking { sheetFeatures.publish(listOf(testFold(Rect(0, 390, 800, 410)))) } }
      composeRule.waitForIdle()
      assertTrue(Rect(0, 0, 800, 390).contains(effortSheetSurfaceBounds(fresh, renderedPopoverColor)))
      val (freshX, freshY, freshTime) = startEffortDrag(fresh)
      composeRule.runOnUiThread { sheetTouch(fresh, MotionEvent.ACTION_UP, freshX, freshY, freshTime, freshTime + 80) }
      composeRule.waitUntil { requests.size == 1 }
      assertEquals(JsonPrimitive("high"), requests.single().second["thinkingLevel"])
      composeRule.runOnIdle { release.complete(Unit) }
      composeRule.waitUntil { model.chatThinkingLevel.value == "high" }
      assertTrue("A valid remap and a fresh full gesture retain the opening", fresh.isShowing)
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortOpeningBRejectsSavedASelectionAndDismissal() =
    withEffortRequests { _, requests, _ ->
      val open =
        checkNotNull(
          composeRule
            .onNodeWithContentDescription(nativeString("Thinking"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      val old = openEffortSheet()
      val select = checkNotNull(effortSlider().fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
      val fast =
        checkNotNull(
          composeRule
            .onNodeWithContentDescription(nativeString("Fast mode"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      val dismiss =
        checkNotNull(
          composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .fetchSemanticsNode()
            .config[SemanticsActions.Dismiss]
            .action,
        )
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
        assertTrue("B opens before deferred removal of the still-attached A", old.isShowing)
        assertTrue(open())
        // Material's saved actions still belong to attached A, never to logical opening B.
        select(2f)
        fast()
        dismiss()
        old.onBackPressedDispatcher.onBackPressed()
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      val fresh = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
      assertNotSame(old.window, fresh.window)
      assertEquals(0, requests.size)
      assertTrue("A's late dismissal cannot close B", fresh.isShowing)
      assertTrue(fresh === ShadowDialog.getLatestDialog())
      effortSlider().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Low")))
      composeRule.onNodeWithContentDescription(nativeString("Fast mode")).assertIsEnabled().performClick()
      composeRule.waitUntil { requests.size == 1 }
      assertEquals(JsonPrimitive(true), requests.single().second["fastMode"])
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortOpeningRejectsCommandsAfterComposerOwnerChanges() =
    withEffortRequests { model, requests, _ ->
      val owner = model.captureChatShareOwner()
      openEffortSheet()
      val select = checkNotNull(effortSlider().fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
      val fast =
        checkNotNull(
          composeRule
            .onNodeWithContentDescription(nativeString("Fast mode"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      val other = model.chatSessions.value.first { it.key != controller.sessionKey.value }
      composeRule.runOnIdle { model.switchChatSession(other.key, other.ownerAgentId) }
      composeRule.waitUntil { !model.isCurrentChatComposerOwner(owner) }
      composeRule.runOnUiThread {
        select(2f)
        fast()
      }
      composeRule.waitForIdle()
      assertEquals("Old effort actions cannot target either session", 0, requests.size)
      composeRule.onNode(isDialog()).assertDoesNotExist()
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortCommandsRecheckWriteAndFastRunEligibility() =
    withEffortRequests { model, requests, _ ->
      openEffortSheet()
      val select = checkNotNull(effortSlider().fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
      val fast =
        checkNotNull(
          composeRule
            .onNodeWithContentDescription(nativeString("Fast mode"))
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      composeRule.runOnIdle {
        @Suppress("UNCHECKED_CAST")
        val pending =
          ChatController::class.java
            .getDeclaredField("_pendingRunCount")
            .apply { isAccessible = true }
            .get(controller) as MutableStateFlow<Int>
        pending.value = 1
      }
      composeRule.waitUntil { model.pendingRunCount.value > 0 }
      composeRule.runOnUiThread { fast() }
      composeRule.waitForIdle()
      assertEquals("A saved Switch callback must respect a newly active run", 0, requests.size)
      composeRule.onNodeWithText(nativeString("Wait for the current response to finish.")).assertIsDisplayed()
      composeRule.runOnIdle {
        controllerFlow<Int>("_pendingRunCount").value = 0
        runtimeScopes().value = listOf("operator.read")
      }
      composeRule.waitUntil { model.pendingRunCount.value == 0 && "operator.write" !in model.operatorScopes.value }
      composeRule.runOnUiThread {
        select(2f)
        fast()
      }
      composeRule.waitForIdle()
      assertEquals("Effort callbacks must recheck write access", 0, requests.size)
      composeRule.onNodeWithText(nativeString("You have read-only access.")).assertIsDisplayed()
      composeRule.onNodeWithContentDescription(nativeString("Fast mode")).assertIsNotEnabled()
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun unsupportedFastModeCanOnlyClearTheSavedOverride() =
    withEffortRequests { _, requests, _ ->
      openEffortSheet()
      composeRule.runOnIdle {
        val catalog = controllerFlow<List<GatewayModelSummary>>("_modelCatalog")
        catalog.value = catalog.value.map { it.copy(supportsFastMode = false) }
      }
      composeRule.onNodeWithContentDescription(nativeString("Fast mode")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Clear override")).assertIsEnabled().performClick()
      composeRule.waitUntil { requests.size == 1 }
      assertEquals(JsonNull, requests.single().second["fastMode"])
    }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortOpeningPreservesAlreadyAdmittedThinkingEffect() = assertAdmittedEffortEffect(fast = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun effortOpeningPreservesAlreadyAdmittedFastEffect() = assertAdmittedEffortEffect(fast = true)

  private fun assertAdmittedEffortEffect(fast: Boolean) =
    withEffortRequests { model, requests, release ->
      val owner = model.captureChatShareOwner()
      val session = controller.sessionKey.value
      val old = openEffortSheet()
      if (fast) {
        composeRule.onNodeWithContentDescription(nativeString("Fast mode")).assertIsEnabled().performClick()
      } else {
        effortSlider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(2f)) }
      }
      composeRule.waitUntil { requests.size == 1 }
      assertFalse(release.isCompleted)
      composeRule.runOnUiThread {
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
      }
      composeRule.waitForIdle()
      composeRule.onNode(isDialog()).assertDoesNotExist()
      val fresh = openEffortSheet()
      assertNotSame(old.window, fresh.window)
      composeRule.runOnIdle { release.complete(Unit) }
      composeRule.waitUntil { composeRule.runOnIdle { session !in model.chatPendingSessionSettingsKeys.value } }
      val (gateway, payload) = requests.single()
      assertEquals(owner.gatewayStableId, gateway)
      assertEquals(JsonPrimitive(session), payload["key"])
      assertEquals(JsonPrimitive(owner.agentId), payload["agentId"])
      if (fast) {
        assertEquals(JsonPrimitive(true), payload["fastMode"])
        assertTrue(
          model.chatSessions.value
            .first { it.key == session }
            .fastMode
            ?.isEnabled == true,
        )
      } else {
        assertEquals(JsonPrimitive("high"), payload["thinkingLevel"])
        assertEquals("high", model.chatThinkingLevel.value)
      }
      assertTrue("An admitted A request completes without closing or retargeting B", fresh.isShowing)
    }

  private fun effortSlider() = composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

  private fun openEffortSheet(): ComponentDialog {
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(nativeString("Effort")).assertIsDisplayed()
    return checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
  }

  private fun startEffortDrag(dialog: ComponentDialog): Triple<Float, Float, Long> {
    val slider = effortSlider().assertIsEnabled().assertIsDisplayed()
    val bounds = slider.getUnclippedBoundsInRoot()
    val x = bounds.right.value - 8f
    val y = (bounds.top.value + bounds.bottom.value) / 2f
    val time = SystemClock.uptimeMillis()
    composeRule.runOnUiThread {
      assertTrue("The real slider must receive DOWN", sheetTouch(dialog, MotionEvent.ACTION_DOWN, (bounds.left.value + bounds.right.value) / 2f, y, time, time))
      sheetTouch(dialog, MotionEvent.ACTION_MOVE, x, y, time, time + 32)
      sheetTouch(dialog, MotionEvent.ACTION_MOVE, x, y, time, time + 48)
    }
    composeRule.waitForIdle()
    slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("High")))
    return Triple(x, y, time)
  }

  private fun withEffortRequests(
    assertions: (MainViewModel, ConcurrentLinkedQueue<Pair<String, JsonObject>>, CompletableDeferred<Unit>) -> Unit,
  ) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp })
    openComposer()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "agent",
        """{"sessionKey":"${controller.sessionKey.value}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
      )
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"session":{"key":"${controller.sessionKey.value}","thinkingLevel":"low","thinkingLevels":[{"id":"off","label":"off"},{"id":"low","label":"low"},{"id":"high","label":"high"}],"fastMode":false}}""",
      )
    }
    composeRule.runOnIdle { runtimeScopes().value = listOf("operator.read", "operator.write") }
    composeRule.waitUntil {
      model.pendingRunCount.value == 0 && model.chatThinkingLevelSelection.value.options.size == 3 &&
        "operator.write" in model.operatorScopes.value && "operator.admin" !in model.operatorScopes.value
    }
    withSessionPatchRequests { requests, release -> assertions(model, requests, release) }
  }

  private fun withSessionPatchRequests(
    response: (JsonObject) -> String = { payload -> buildJsonObject { put("entry", payload) }.toString() },
    assertions: (ConcurrentLinkedQueue<Pair<String, JsonObject>>, CompletableDeferred<Unit>) -> Unit,
  ) {
    val requests = ConcurrentLinkedQueue<Pair<String, JsonObject>>()
    val release = CompletableDeferred<Unit>()
    val field = ChatController::class.java.getDeclaredField("captureRequestLease").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val original = field.get(controller) as (ChatCacheScope?) -> GatewaySession.RequestLease?
    val capture: (ChatCacheScope?) -> GatewaySession.RequestLease? = { scope ->
      original(scope)?.let { lease ->
        GatewaySession.RequestLease(
          endpointStableId = lease.endpointStableId,
          isCurrentImpl = lease::isCurrent,
          commitIfCurrentImpl = lease::commitIfCurrent,
        ) { method, params, timeout, withEnqueue ->
          if (method == "sessions.patch") {
            val payload = Json.parseToJsonElement(checkNotNull(params)).jsonObject
            withEnqueue { requests.add(lease.endpointStableId to payload) }
            release.await()
            response(payload)
          } else {
            lease.request(method, params, timeout, withEnqueue)
          }
        }
      }
    }
    try {
      field.set(controller, capture)
      assertions(requests, release)
    } finally {
      composeRule.mainClock.autoAdvance = true
      release.complete(Unit)
      field.set(controller, original)
    }
  }

  @Test
  @Config(qualifiers = "en-rUS-w390dp-h844dp-mdpi")
  fun bottomModelSheetSearchesExpandableProviderGroups() {
    showChat(viewportWidth = 390.dp, viewportHeight = { 844.dp })
    composeRule.runOnIdle {
      controllerFlow<String?>("_defaultModelRef").value = "openai/gpt-5.2"
      // Without a current model, the only OpenAI model stays in its provider group.
      controllerFlow<String?>("_selectedModelRef").value = null
    }
    val editor = composerEditor()
    editor.performTextReplacement("Keep this draft")
    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    val window = composeRule.onNode(isDialog()).getUnclippedBoundsInRoot()
    val sheet = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).getUnclippedBoundsInRoot()
    composeRule.onNode(isPopup()).assertDoesNotExist()
    assertEquals("The model sheet sits on the lower window edge", window.bottom.value, sheet.bottom.value, 1f)
    composeRule.onNodeWithText(nativeString("Sign in")).assertDoesNotExist()
    composeRule.onNodeWithText(nativeString("Latest model call")).assertDoesNotExist()
    val provider = composeRule.onNode(hasText("OpenAI") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
    provider.performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Collapsed"))).performClick()
    provider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Expanded")))
    composeRule.onNode(hasText("GPT-5.2") and hasText(nativeString("Default")) and hasClickAction()).assertIsDisplayed()
    composeRule.runOnIdle { controller.handleGatewayEvent("config.changed", "{}") }
    System.getenv("OPENCLAW_CHAT_WORK_PROOF_DIR")?.let { directory ->
      val folder = File(directory).apply { mkdirs() }
      val image =
        composeRule
          .onNodeWithTag("chat-viewport")
          .captureToImage()
          .asAndroidBitmap()
          .copy(Bitmap.Config.ARGB_8888, true)
      composeRule.runOnIdle {
        val root = checkNotNull(checkNotNull(ShadowDialog.getLatestDialog()).window).decorView
        assertEquals(image.width, root.width)
        assertEquals(image.height, root.height)
        root.draw(Canvas(image))
      }
      File(folder, "model-default-change.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    composeRule.onNodeWithText(nativeString("Default")).assertDoesNotExist()
    composeRule
      .onNodeWithText(nativeString("Default model"))
      .performScrollTo()
      .assertIsDisplayed()
      .assertHasClickAction()
    val search = composeRule.onNodeWithContentDescription(nativeString("Search models"))
    search.performScrollTo().performTextReplacement("no-such-model")
    composeRule.onNodeWithText(nativeString("No matching models")).performScrollTo().assertIsDisplayed()
    composeRule.onNode(hasText("GPT-5.2") and hasClickAction() and hasAnyAncestor(isDialog())).assertDoesNotExist()
    search.performScrollTo().performTextReplacement("gPt-5.2")
    composeRule.onNode(hasText("GPT-5.2") and hasClickAction() and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Pin model")).performClick()
    provider.assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Providers")).assertDoesNotExist()
    composeRule.runOnIdle { controllerFlow<List<ai.openclaw.app.GatewayModelSummary>>("_modelCatalog").value = emptyList() }
    composeRule.onNodeWithContentDescription(nativeString("Providers")).assertDoesNotExist()
    editor.assertTextEquals("Keep this draft")
  }

  @Test
  @Config(qualifiers = "w320dp-h533dp-240dpi")
  fun modelSheetScrollsWithinSmallWindowWithLargeText() {
    verifyConstrainedModelSheet(320.dp, 500.dp, 1.5f)
  }

  @Test
  @Config(qualifiers = "w640dp-h320dp-240dpi")
  fun modelSheetScrollsWithinLandscapeWindow() {
    verifyConstrainedModelSheet(640.dp, 300.dp, 1f)
  }

  private fun verifyConstrainedModelSheet(
    width: Dp,
    height: Dp,
    fontScale: Float,
  ) {
    showChat(viewportWidth = width, viewportHeight = { height }, fontScale = { fontScale })
    openComposer()
    updatePermissions(null, pending = false)
    val editor = composerEditor()
    val draftBounds = editor.getUnclippedBoundsInRoot()
    openContextPicker()
    val window = composeRule.onNode(isDialog()).getUnclippedBoundsInRoot()
    val sheet = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).getUnclippedBoundsInRoot()
    assertTrue("Small window must actually constrain the dialog: $window", window.bottom - window.top < 600.dp)
    assertTrue("Context stays inside the native window: $sheet in $window", sheet.left >= window.left && sheet.right <= window.right && sheet.top >= window.top && sheet.bottom <= window.bottom)
    listOf("18.4k", "840", "\$0.023", "\$0.0030", "\$0.0040", "\$0.0015").forEach { value ->
      composeRule.onNodeWithText(value).performScrollTo().assertIsDisplayed()
    }
    composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
    assertActionsThenDismiss()
    openPermissionPicker()
    val permissionSheet = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).getUnclippedBoundsInRoot()
    assertTrue("Permissions stay inside the native window", permissionSheet.left >= window.left && permissionSheet.right <= window.right && permissionSheet.top >= window.top && permissionSheet.bottom <= window.bottom)
    val sheetList = composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
    sheetList.performScrollToNode(hasText(nativeString("Full access")) and hasClickAction())
    composeRule.onNode(hasText(nativeString("Full access")) and hasClickAction()).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Back")).assertIsDisplayed().performClick()
    assertAttachmentsThenDismiss()
    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    val modelSheet = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).getUnclippedBoundsInRoot()
    assertTrue("Models stay inside the native window", modelSheet.left >= window.left && modelSheet.right <= window.right && modelSheet.top >= window.top && modelSheet.bottom <= window.bottom)
    composeRule.onNodeWithContentDescription(nativeString("Search models")).performScrollTo().assertIsDisplayed()
    composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasText(nativeString("Default model")))
    composeRule
      .onNodeWithText(nativeString("Default model"))
      .performScrollTo()
      .assertIsDisplayed()
      .assertHasClickAction()
      .performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertEquals("Sheet interactions preserve draft bounds", draftBounds, editor.getUnclippedBoundsInRoot())
  }

  @Test
  fun contextMenuOpensUnknownUsageAndTracksAccessiblePressureAndRecovery() {
    showChat(viewportHeight = { 640.dp }, fontScale = { 1.5f })
    openComposer()
    val scopes = runtimeScopes()
    composeRule.runOnIdle { scopes.value = listOf("operator.read") }
    composeRule.onNodeWithContentDescription(nativeString("Model")).assertIsNotEnabled()
    composeRule.onNodeWithContentDescription(nativeString("Context")).assertDoesNotExist()
    val context = openContextMenu()
    context.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "109.8k / 272k · 40%"))
    val menuId = composeRule.onNode(isDialog()).fetchSemanticsNode().id
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"session":{"key":"${controller.sessionKey.value}","totalTokens":24000,"totalTokensFresh":true,"contextTokens":200000}}""",
      )
    }
    context.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "24k / 200k · 12%"))
    assertEquals("Usage updates retain the open session menu", menuId, composeRule.onNode(isDialog()).fetchSemanticsNode().id)
    context.assertIsEnabled().performClick()
    composeRule.onNodeWithText("24k / 200k · 12%").assertIsDisplayed()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"session":{"key":"${controller.sessionKey.value}","totalTokens":null,"contextTokens":0}}""",
      )
    }
    composeRule.onNodeWithText(nativeString("Unknown")).assertIsDisplayed()
    composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertDoesNotExist()
    for (percent in listOf(74, 85, 90, 95, 40)) {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"session":{"key":"${controller.sessionKey.value}","totalTokens":${percent * 1000},"totalTokensFresh":true,"contextTokens":100000}}""",
        )
      }
      val summary = "${percent}k / 100k · $percent%"
      composeRule.onNodeWithText(summary).assertIsDisplayed()
      composeRule.onNodeWithContentDescription("${nativeString("Context window")}: $summary").assert(
        SemanticsMatcher("context progress follows the current usage") { node ->
          node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current == percent / 100f
        },
      )
    }
    val old = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    composeRule.runOnIdle { scopes.value = emptyList() }
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertFalse("Revoking read access retires the visible Context window", old.isShowing)
    openContextMenu().assertIsNotEnabled()
    composeRule.runOnIdle { scopes.value = listOf("operator.read") }
    composeRule.onNodeWithText(nativeString("Context")).assertIsEnabled().performClick()
    composeRule.onNodeWithText("40k / 100k · 40%").assertIsDisplayed()
  }

  @Test
  fun nativeTalkFallbackIsVisibleInTheChatScreen() {
    val model = showChat(viewportHeight = { 720.dp }, talkActive = true)
    shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    val service = android.content.ComponentName(app, "TestSpeechRecognitionService")
    shadowOf(app.packageManager).apply {
      addServiceIfNotPresent(service)
      addIntentFilterForService(service, android.content.IntentFilter(android.speech.RecognitionService.SERVICE_INTERFACE))
    }
    @Suppress("UNCHECKED_CAST")
    val manager =
      (
        NodeRuntime::class.java
          .getDeclaredField("talkMode\$delegate")
          .apply { isAccessible = true }
          .get(runtime)
          as Lazy<ai.openclaw.app.voice.TalkModeManager>
      ).value
    // Seed only the existing config cache; startup and status still belong to the real manager.
    val config =
      ai.openclaw.app.voice.TalkModeGatewayConfigParser.parse(
        Json.parseToJsonElement("""{"talk":{"realtime":{"model":"gpt-live-1-codex"}}}""").jsonObject,
      )
    val cacheClass = Class.forName("ai.openclaw.app.voice.TalkConfigCache")
    val cache =
      cacheClass
        .getDeclaredConstructor(config.javaClass, Boolean::class.javaPrimitiveType)
        .apply { isAccessible = true }
        .newInstance(config, true)

    @Suppress("UNCHECKED_CAST")
    val cacheOwner =
      ai.openclaw.app.voice.TalkModeManager::class.java
        .getDeclaredField("configCache")
        .apply { isAccessible = true }
        .get(manager) as java.util.concurrent.atomic.AtomicReference<Any>
    cacheOwner.set(cache)
    composeRule.runOnIdle { manager.setEnabled(true) }
    composeRule.waitUntil { composeRule.runOnIdle { manager.isListening.value } }
    captureComposerProof("native-talk-fallback")
    composeRule.onNodeWithText("Gateway did not advertise GPT-Live relay support", substring = true).assertIsDisplayed()
    assertEquals(manager.statusText.value, model.talkModeStatusText.value)
    composeRule.onNodeWithText(nativeString("Talk stopped")).assertDoesNotExist()
  }

  @Test
  fun compactPickersExposeFullSettingsWithoutExpandingTheComposer() {
    showChat(viewportWidth = 320.dp, fontScale = { 1.5f }, talkActive = true)
    openComposer()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """
        {"reason":"patch","session":{
          "key":"${AndroidScreenshotFixture.mainSessionKey}",
          "thinkingLevel":"ultra",
          "thinkingLevels":[{"id":"off","label":"off"},{"id":"high","label":"high"}],
          "totalTokens":24000,"totalTokensFresh":true,"contextTokens":200000
        }}
        """.trimIndent(),
      )
    }
    val editor = composerEditor()
    val editorBounds = editor.getUnclippedBoundsInRoot()
    val thinking = composeRule.onNodeWithContentDescription(nativeString("Thinking"))
    assertComposerControlsVisible(talkActive = true, thinkingLabel = "Ultra")

    thinking.performClick()
    composeRule.onNode(isDialog()).assertIsDisplayed()
    composeRule.onNode(isPopup()).assertDoesNotExist()
    composeRule.onNodeWithText(nativeString("Effort")).assertIsDisplayed()
    composeRule.onNode(hasText("Ultra") and hasAnyAncestor(isDialog())).assertIsDisplayed().assert(hasClickAction().not())
    composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertDoesNotExist()
    listOf(nativeString("Off"), nativeString("High")).forEach { label ->
      composeRule
        .onNode(hasText(label) and hasClickAction())
        .assertIsDisplayed()
        .assertIsEnabled()
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    }
    composeRule.onNodeWithText(nativeString("Faster responses, higher usage of limits.")).assertIsDisplayed()
    assertEquals("Opening effort must not move or shrink the draft", editorBounds, editor.getUnclippedBoundsInRoot())
    composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { dismiss -> assertTrue(dismiss()) }
    composeRule.onNode(isDialog()).assertDoesNotExist()

    openContextPicker()
    composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Context window"))).assertIsDisplayed()
    composeRule.onNodeWithText("24k / 200k · 12%").assertIsDisplayed()
    listOf(nativeString("Latest run tokens").uppercase(), "18.4k", "840", "\$0.023", nativeString("Cost by type").uppercase(), "\$0.0030", "\$0.0040", nativeString("Cache read"), "\$0.0015").forEach { label ->
      composeRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }
    composeRule.runOnIdle {
      val messages = controllerFlow<List<ChatMessage>>("_messages")
      val latestAssistant = messages.value.indexOfLast { it.role == "assistant" }
      assertTrue("The fixture must contain a real latest assistant message", latestAssistant >= 0)
      messages.value =
        messages.value.mapIndexed { index, message ->
          if (index == latestAssistant) message.copy(cost = ChatMessageCost(total = 0.0123)) else message
        }
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"session":{"key":"${controller.sessionKey.value}","totalTokens":24000,"totalTokensFresh":true,"contextTokens":200000,"inputTokens":18420,"outputTokens":840,"estimatedCostUsd":null}}""",
      )
      assertEquals(
        null,
        controller.sessions.value
          .first { it.key == controller.sessionKey.value }
          .estimatedCostUsd,
      )
    }
    composeRule.onNodeWithText("\$0.012").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Latest model call").uppercase()).performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Est. cost")).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Cost by type").uppercase()).assertDoesNotExist()
    composeRule.onNodeWithText("\$0.023").assertDoesNotExist()
    composeRule.onNodeWithText(nativeString("Default model")).assertDoesNotExist()
    for (cost in listOf(ChatMessageCost(input = 0.0, output = 0.0, cacheRead = 0.0, cacheWrite = 0.0), null)) {
      composeRule.runOnIdle {
        val messages = controllerFlow<List<ChatMessage>>("_messages")
        val latestAssistant = messages.value.indexOfLast { it.role == "assistant" }
        messages.value = messages.value.mapIndexed { index, message -> if (index == latestAssistant) message.copy(cost = cost) else message }
      }
      if (cost != null) {
        composeRule.onNodeWithText(nativeString("Cost by type").uppercase()).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("\$0.00").assertCountEquals(4)
        listOf(nativeString("Cache read"), nativeString("Cache write")).forEach { label ->
          composeRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
      } else {
        composeRule.onNodeWithText(nativeString("Cost by type").uppercase()).assertDoesNotExist()
        composeRule.onAllNodesWithText("\$0.00").assertCountEquals(0)
      }
      composeRule.onNodeWithText(nativeString("Est. cost")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Latest model call").uppercase()).assertDoesNotExist()
    }
    composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { dismiss -> assertTrue(dismiss()) }
    assertActionsThenDismiss()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertEquals("Dismissing composer settings must preserve the draft", editorBounds, editor.getUnclippedBoundsInRoot())
    assertComposerControlsVisible(talkActive = true, thinkingLabel = "Ultra")

    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"reason":"patch","session":{"key":"${AndroidScreenshotFixture.mainSessionKey}","thinkingLevel":"max","thinkingLevels":[{"id":"max","label":"max"}]}}""",
      )
    }
    thinking.assert(
      SemanticsMatcher.expectValue(
        SemanticsProperties.StateDescription,
        nativeString(
          "\$selectedLabel, \$fastModeLabel: \$fastModeState",
          nativeString("Max"),
          nativeString("Fast mode"),
          nativeString("Off"),
        ),
      ),
    )
    thinking.performClick()
    composeRule.onNode(hasText(nativeString("Max")) and hasClickAction() and hasAnyAncestor(isDialog())).assertIsDisplayed().assertIsSelected()
  }

  @Test
  fun effortSliderPreviewsAndCommitsEveryAdvertisedLevel() {
    val options =
      listOf(
        ChatThinkingLevelOption(id = "off", label = "Off"),
        ChatThinkingLevelOption(id = "low", label = "Low"),
        ChatThinkingLevelOption(id = "medium", label = "Medium"),
        ChatThinkingLevelOption(id = "high", label = "High"),
        ChatThinkingLevelOption(id = "xhigh", label = "Extra high"),
      )
    var committedId: String? = null
    val selectedId = mutableStateOf("off")
    composeRule.setContent {
      ClawDesignTheme {
        ChatEffortSliderControl(
          options = options,
          selectedId = selectedId.value,
          enabled = true,
          onSelect = { id ->
            committedId = id
            selectedId.value = id
          },
        )
      }
    }
    val slider = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
    slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, options.first().label))
    composeRule.onNodeWithText(options.first().label).assertIsDisplayed().assert(hasClickAction().not())

    options.drop(1).forEachIndexed { offset, option ->
      val index = offset + 1
      slider.performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> assertTrue(setProgress(index.toFloat())) }
      slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, option.label))
      composeRule.onNodeWithText(option.label).assertIsDisplayed().assert(hasClickAction().not())
      composeRule.runOnIdle { assertEquals(option.id, committedId) }
    }
  }

  @Test
  fun effortSliderRestoresTheAuthoritativeLevelWhenACommitIsRejected() {
    val options =
      listOf(
        ChatThinkingLevelOption(id = "off", label = "Off"),
        ChatThinkingLevelOption(id = "low", label = "Low"),
        ChatThinkingLevelOption(id = "high", label = "High"),
      )
    var attemptedId: String? = null
    composeRule.setContent {
      ClawDesignTheme {
        ChatEffortSliderControl(
          options = options,
          selectedId = "off",
          enabled = true,
          onSelect = { id -> attemptedId = id },
        )
      }
    }
    val slider = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    slider.performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> assertTrue(setProgress(2f)) }

    composeRule.runOnIdle { assertEquals("high", attemptedId) }
    slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
    composeRule.onNodeWithText("Off").assertIsDisplayed()
  }

  @Test
  fun binaryEffortOptionsAreIndividuallyAccessible() {
    val selectedId = mutableStateOf("off")
    val options = listOf(ChatThinkingLevelOption("off", "Off"), ChatThinkingLevelOption("high", "High"))
    composeRule.setContent {
      ClawDesignTheme {
        ChatEffortSliderControl(options, selectedId.value, true) { selectedId.value = it }
      }
    }

    composeRule.onNode(hasText("High") and hasClickAction()).assertIsEnabled().performClick()
    composeRule.runOnIdle { assertEquals("high", selectedId.value) }
    composeRule.onNode(hasText("High") and hasClickAction()).assertIsSelected()
    composeRule.onNode(hasText("Off") and hasClickAction()).performClick()
    composeRule.runOnIdle { assertEquals("off", selectedId.value) }
    composeRule.onNode(hasText("Off") and hasClickAction()).assertIsSelected()
  }

  @Test
  fun unknownEffortCanSelectTheFirstAdvertisedOption() {
    val selectedId = mutableStateOf("future-effort")
    val options =
      listOf(
        ChatThinkingLevelOption("off", "Off"),
        ChatThinkingLevelOption("low", "Low"),
        ChatThinkingLevelOption("high", "High"),
      )
    composeRule.setContent {
      ClawDesignTheme {
        ChatEffortSliderControl(options, selectedId.value, true) { selectedId.value = it }
      }
    }

    composeRule.onNode(hasText("Off") and hasClickAction()).assertIsEnabled().performClick()
    composeRule.runOnIdle { assertEquals("off", selectedId.value) }
  }

  @Test
  fun singleEffortOptionDoesNotClaimAnUnknownSelection() {
    composeRule.setContent {
      ClawDesignTheme {
        ChatEffortSliderControl(
          options = listOf(ChatThinkingLevelOption(id = "high", label = "High")),
          selectedId = "future-effort",
          enabled = true,
          onSelect = {},
        )
      }
    }

    composeRule
      .onNode(hasText("High") and hasClickAction())
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    composeRule.onNodeWithContentDescription(nativeString("Selected")).assertDoesNotExist()
  }

  @Test
  fun fastModeGaugeTracksEffortAndRetainsASeparateFastCue() {
    val direction = mutableStateOf(LayoutDirection.Ltr)
    val width = mutableStateOf(360.dp)
    showChat(currentViewportWidth = { width.value }, viewportHeight = { 640.dp }, layoutDirection = { direction.value })
    openComposer()

    fun publishEffort(
      level: String,
      fastMode: Boolean = true,
    ) {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """
          {"reason":"patch","session":{
            "key":"${AndroidScreenshotFixture.mainSessionKey}",
            "thinkingLevel":"$level",
            "thinkingLevels":[{"id":"off","label":"off"},{"id":"high","label":"high"}],
            "fastMode":$fastMode,"effectiveFastMode":$fastMode
          }}
          """.trimIndent(),
        )
      }
      composeRule.waitForIdle()
    }

    fun capture(label: String) {
      System.getenv("OPENCLAW_CHAT_WORK_PROOF_DIR")?.let { path ->
        val folder = File(path).apply { mkdirs() }
        val image = composeRule.onNodeWithTag("chat-viewport").captureToImage().asAndroidBitmap()
        assertTrue(image.width > 0 && image.height > 0)
        File(folder, "fast-effort-$label.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      }
    }

    fun assertFastBoltInsideWedge() {
      val gauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
      val bolt = composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
      val touchTarget = composeRule.onNodeWithContentDescription(nativeString("Thinking")).fetchSemanticsNode().boundsInRoot
      val pixelsPerDp = composeRule.density.density
      val pivotX = gauge.center.x
      val pivotY = gauge.top + gauge.height * 0.72f
      val innerArcRadius = gauge.width * 0.43f - pixelsPerDp // Half the 2dp stroke sits inside the Fast arc.
      val tipX = bolt.left + bolt.width * 0.58f
      val leftX = bolt.left + bolt.width * 0.2f
      val leftY = bolt.top + bolt.height * 0.56f
      val rightX = bolt.left + bolt.width * 0.86f
      val rightY = bolt.top + bolt.height * 0.38f
      assertTrue("Fast bolt must be legible at 360dp: at least 6.5dp wide", bolt.width + 0.5f >= 6.5f * pixelsPerDp)
      assertTrue("The dial needs room for a readable bolt", gauge.width + 0.5f >= 26f * pixelsPerDp)
      assertTrue("The 48dp touch target must remain intact", touchTarget.width + 0.5f >= 48f * pixelsPerDp)
      assertTrue("Fast bolt must be fully inside the dial", bolt.left > gauge.left && bolt.right < gauge.right && bolt.top > gauge.top && bolt.bottom < gauge.bottom)
      assertTrue("Fast bolt must clear the needle pivot", leftX > pivotX + 1.5f * pixelsPerDp)
      assertTrue("Fast bolt must occupy the right wedge", bolt.top < pivotY && bolt.center.y < pivotY + 1.5f * pixelsPerDp)
      assertTrue("The lower bolt tip must align with the needle pivot", kotlin.math.abs(bolt.bottom - pivotY) <= 0.75f * pixelsPerDp)
      val tipDx = tipX - pivotX
      val tipDy = bolt.top - pivotY
      val rightDx = rightX - pivotX
      val rightDy = rightY - pivotY
      assertTrue("Fast bolt must not cover the Fast arc", maxOf(tipDx * tipDx + tipDy * tipDy, rightDx * rightDx + rightDy * rightDy) < innerArcRadius * innerArcRadius)
      val highNeedleAtTop = pivotX + (pivotY - bolt.top) * 0.5774f + pixelsPerDp // High: 300 degrees, 2dp stroke.
      val highNeedleAtLeft = pivotX + (pivotY - leftY) * 0.5774f + pixelsPerDp
      assertTrue("Fast bolt must not cover the High needle", tipX > highNeedleAtTop && leftX > highNeedleAtLeft)
    }

    publishEffort("off")
    val offGaugeImage = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage()
    val offGauge = offGaugeImage.asAndroidBitmap()
    capture("off")
    assertFastBoltInsideWedge()
    val pixels = offGaugeImage.toPixelMap()
    // The bolt sits below this quadrant; only the Fast zone's own arc paints it.
    val background = pixels[pixels.width - 1, 0]
    val fastZonePixels =
      (pixels.width * 3 / 4 until pixels.width * 19 / 20).sumOf { x ->
        (pixels.height * 3 / 8 until pixels.height / 2).count { y -> kotlin.math.abs(pixels[x, y].luminance() - background.luminance()) > 0.05f }
      }
    assertTrue("The right Fast sector must remain visible independently of the Fast badge", fastZonePixels >= 3)
    val reds =
      (0 until pixels.width).sumOf { x ->
        (0 until pixels.height).count { y -> pixels[x, y].let { it.red > 0.6f && it.red > it.green * 1.4f && it.red > it.blue * 1.2f } }
      }
    assertEquals("Fast mode is a setting, not a failure, so the dial stays neutral", 0, reds)
    publishEffort("high")
    val highGauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage().asAndroidBitmap()
    capture("high")
    assertFalse("Effort changes must move the needle even while Fast stays on", offGauge.sameAs(highGauge))
    composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).assert(
      SemanticsMatcher.expectValue(
        SemanticsProperties.StateDescription,
        chatThinkingChipStateDescription(true, "high", listOf(ChatThinkingLevelOption("off", "off"), ChatThinkingLevelOption("high", "high"))),
      ),
    )

    composeRule.runOnIdle { direction.value = LayoutDirection.Rtl }
    publishEffort("off")
    capture("rtl-off")
    assertFastBoltInsideWedge()
    val fastOnGauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage().toPixelMap()
    publishEffort("off", fastMode = false)
    capture("rtl-fast-off")
    composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).assertDoesNotExist()
    val fastOffGauge = composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).captureToImage().toPixelMap()
    val paintedBoltColumns =
      (0 until fastOnGauge.width).count { x ->
        (0 until fastOnGauge.height).any { y ->
          val on = fastOnGauge[x, y]
          val off = fastOffGauge[x, y]
          on.luminance() > off.luminance() + 0.2f
        }
      }
    assertTrue("Fast bolt must paint at least 3.5dp of width at normal scale", paintedBoltColumns >= 3.5f * composeRule.density.density)
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).assert(
      SemanticsMatcher.expectValue(
        SemanticsProperties.StateDescription,
        chatThinkingChipStateDescription(false, "off", listOf(ChatThinkingLevelOption("off", "off"), ChatThinkingLevelOption("high", "high"))),
      ),
    )

    composeRule.runOnIdle {
      direction.value = LayoutDirection.Ltr
      width.value = 320.dp
    }
    publishEffort("high")
    composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "High, Fast mode: On"))
    capture("compact-high")
    publishEffort("high", fastMode = false)
    composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun unavailableThinkingDoesNotDisplayOrAnnounceStaleEffort() {
    showChat()
    openComposer()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """
        {"reason":"patch","session":{
          "key":"${AndroidScreenshotFixture.mainSessionKey}",
          "thinkingLevel":"high","thinkingLevels":[{"id":"off","label":"off"}],
          "fastMode":true,"effectiveFastMode":true
        }}
        """.trimIndent(),
      )
    }
    composeRule.onNodeWithTag("chat-thinking-gauge", useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithTag("chat-fast-mode-badge", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Thinking")).assert(
      SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unavailable, Fast mode: On"),
    )
  }

  @Test
  fun effortSheetScrollsFastModeIntoViewOnAConstrainedViewport() {
    showChat(viewportWidth = 320.dp, viewportHeight = { 320.dp }, fontScale = { 2f })
    openComposer()
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """
        {"reason":"patch","session":{
          "key":"${AndroidScreenshotFixture.mainSessionKey}",
          "thinkingLevel":"high",
          "thinkingLevels":[{"id":"off","label":"off"},{"id":"low","label":"low"},{"id":"high","label":"high"}]
        }}
        """.trimIndent(),
      )
    }

    composeRule.onNodeWithContentDescription(nativeString("Thinking")).performClick()
    composeRule
      .onNodeWithText(nativeString("Faster responses, higher usage of limits."))
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Fast mode")).assertIsDisplayed()
  }

  @Test
  fun permissionSheetKeepsNativeBackAndDefaultSeparateFromModelSelection() {
    val fontScale = mutableStateOf(1f)
    showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp }, fontScale = { fontScale.value })
    openComposer()

    fun sheetBackOwner() =
      checkNotNull(
        WindowInspector
          .getGlobalWindowViews()
          .asReversed()
          .firstNotNullOfOrNull { it.findViewTreeOnBackPressedDispatcherOwner() },
      )

    updatePermissions(null, pending = false)
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    val permissions = composeRule.onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog()))
    permissions.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Policy default"))).performClick()
    composeRule.onNodeWithText(nativeString("Default model")).assertDoesNotExist()
    composeRule.onNode(isPopup()).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nativeString("Back")).assert(hasAnyAncestor(isDialog()))
    composeRule.onNode(hasText(nativeString("Policy default")) and hasClickAction()).assertIsSelected()
    val initialOwner = composeRule.runOnIdle { sheetBackOwner() }
    composeRule.runOnIdle { fontScale.value = 1.2f }
    composeRule.waitForIdle()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    openPermissionPicker()
    composeRule.runOnIdle {
      val recreatedOwner = sheetBackOwner()
      assertTrue("The dialog must actually be recreated", initialOwner !== recreatedOwner)
      recreatedOwner.onBackPressedDispatcher.onBackPressed()
    }
    assertAttachmentsThenDismiss()
    openPermissionPicker()
    composeRule.onNode(hasText(nativeString("Policy default")) and hasClickAction()).performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()

    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    composeRule.onNodeWithText(nativeString("Policy default")).assertDoesNotExist()
    composeRule
      .onNodeWithText(nativeString("Default model"))
      .performScrollTo()
      .assertIsDisplayed()
      .performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun modelOpeningRevokesHeldTouchBeforeCoalescedRecoveryAndPreservesDraft() = assertTerminalModelInput(keyboard = false)

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun modelOpeningRevokesHeldEnterBeforeCoalescedRecoveryAndPreservesDraft() = assertTerminalModelInput(keyboard = true)

  private fun assertTerminalModelInput(keyboard: Boolean) {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp })
    val editor = composerEditor()
    editor.performTextReplacement("retained selector draft")
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(4, 9, false)) }
    val editorId = editor.fetchSemanticsNode().id
    val before = prefs.modelFavorites.value
    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    composeRule.onNodeWithContentDescription(nativeString("Search models")).performTextReplacement("GPT-5.2")
    composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasContentDescription(nativeString("Pin model")))
    val pin = composeRule.onAllNodesWithContentDescription(nativeString("Pin model"))[0].performScrollTo()
    val bounds = pin.getUnclippedBoundsInRoot()
    val dialogBounds = composeRule.onNode(isDialog()).getUnclippedBoundsInRoot()
    assertTrue(
      "The complete Pin target must remain inside the native window after search expands its provider: $bounds within $dialogBounds",
      bounds.left >= dialogBounds.left && bounds.right <= dialogBounds.right && bounds.top >= dialogBounds.top && bounds.bottom <= dialogBounds.bottom,
    )
    val x = (bounds.left.value + bounds.right.value) / 2f
    val y = (bounds.top.value + bounds.bottom.value) / 2f
    val old = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    if (keyboard) {
      composeRule.runOnIdle { assertTrue(sheetComposeView(old).requestFocusFromTouch()) }
      pin.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
      pin.assertIsFocused()
    }
    val time = SystemClock.uptimeMillis()
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      if (keyboard) {
        assertTrue(checkNotNull(old.window).decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
      } else {
        assertTrue("The real row must consume the original DOWN", sheetTouch(old, MotionEvent.ACTION_DOWN, x, y, time, time))
      }
      val deliveries = sheetFeatures.deliveries
      runBlocking {
        sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
        sheetFeatures.publish(emptyList())
      }
      assertEquals("Both direct producer deliveries precede UP", deliveries + 2, sheetFeatures.deliveries)
      assertTrue("Original UP must reach the still-attached A window", old.isShowing)
      if (keyboard) {
        checkNotNull(old.window).decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
      } else {
        sheetTouch(old, MotionEvent.ACTION_UP, x, y, time, time + 40)
      }
      assertEquals("A's held touch cannot borrow recovered geometry", before, prefs.modelFavorites.value)
    }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    editor.assertTextEquals("retained selector draft")
    assertEquals(editorId, editor.fetchSemanticsNode().id)
    assertEquals(TextRange(4, 9), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])

    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    composeRule.waitForIdle()
    val fresh = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    assertNotSame(old.window, fresh.window)
    composeRule.onNodeWithContentDescription(nativeString("Search models")).performTextReplacement("GPT-5.2")
    composeRule.onNode(hasAnyAncestor(isDialog()) and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasContentDescription(nativeString("Pin model")))
    val freshPin = composeRule.onAllNodesWithContentDescription(nativeString("Pin model"))[0].performScrollTo()
    freshPin.performTouchInput {
      down(center)
      up()
    }
    composeRule.waitForIdle()
    val after = prefs.modelFavorites.value.toSet()
    assertEquals("A fresh complete touch still toggles exactly one favorite", 1, ((before.toSet() - after) + (after - before.toSet())).size)
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun composerPickerReplacementRejectsSavedCommandsAndQueuedRemoval() {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp })
    openComposer()
    composeRule.runOnIdle {
      val session = controller.sessions.value.first { it.key == controller.sessionKey.value }
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"reason":"patch","session":{"key":"${session.key}","sessionId":"${session.sessionId}","agentId":"main","permissionMode":"guarded","permissionModePending":false,"totalTokens":24000,"contextTokens":200000}}""",
      )
    }
    for ((page, actionLabel) in listOf("Model" to "Default model", "Context" to null, "Attachments" to "Permissions", "Permissions" to "Read only")) {
      val triggerLabel =
        when (page) {
          "Attachments", "Permissions" -> "Add attachment"
          "Context" -> "Chat actions"
          else -> page
        }
      val trigger = composeRule.onNodeWithContentDescription(nativeString(triggerLabel))
      val open = checkNotNull(trigger.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
      trigger.performClick()
      if (page == "Context") {
        composeRule.onNodeWithText(nativeString("Context")).performClick()
      }
      if (page == "Permissions") {
        composeRule.onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
      }
      composeRule.waitForIdle()
      val old = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
      val action =
        if (actionLabel == null) {
          checkNotNull(
            composeRule
              .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
              .fetchSemanticsNode()
              .config[SemanticsActions.Dismiss]
              .action,
          )
        } else {
          checkNotNull(
            composeRule
              .onNode(hasText(nativeString(actionLabel)) and hasClickAction())
              .performScrollTo()
              .fetchSemanticsNode()
              .config[SemanticsActions.OnClick]
              .action,
          )
        }
      val search =
        if (page == "Model") {
          composeRule
            .onNodeWithContentDescription(nativeString("Search models"))
            .fetchSemanticsNode()
            .config[SemanticsActions.SetText]
            .action
        } else {
          null
        }
      val beforeModel = controller.selectedModelRef.value
      val beforePermissions =
        controller.sessions.value
          .first { it.key == controller.sessionKey.value }
          .permissionMode
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread {
        runBlocking {
          sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
          sheetFeatures.publish(emptyList())
        }
        // Reopen through the attached toolbar; the old action is still attached until the next frame.
        assertTrue(open())
        action()
        search?.invoke(AnnotatedString("stale search"))
        old.onBackPressedDispatcher.onBackPressed()
        assertEquals(beforeModel, controller.selectedModelRef.value)
        assertEquals(
          beforePermissions,
          controller.sessions.value
            .first { it.key == controller.sessionKey.value }
            .permissionMode,
        )
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      if (page == "Context") {
        composeRule.onNodeWithText(nativeString("Context")).performClick()
        composeRule.runOnIdle { old.onBackPressedDispatcher.onBackPressed() }
      }
      if (page == "Permissions") {
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Add attachment"))).assertIsDisplayed()
        composeRule.onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        composeRule.runOnIdle {
          old.onBackPressedDispatcher.onBackPressed()
        }
      }
      val fresh = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
      assertNotSame(old.window, fresh.window)
      assertTrue(fresh.isShowing)
      assertFalse(old.isShowing)
      when (page) {
        "Model" -> {
          composeRule.onNodeWithText(nativeString("Default model")).assertIsDisplayed()
          composeRule.onNodeWithContentDescription(nativeString("Search models")).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        }

        "Context" -> {
          composeRule.onNodeWithText("24k / 200k · 12%").assertIsDisplayed()
          composeRule.onNodeWithText(nativeString("Latest run tokens").uppercase()).assertIsDisplayed()
        }

        "Attachments" -> {
          composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Add attachment"))).assertIsDisplayed()
          composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, nativeString("Permissions"))).assertDoesNotExist()
          composeRule.onNode(hasText(nativeString("Gallery")) and hasClickAction()).assertIsDisplayed()
        }

        "Permissions" -> {
          composeRule.onNode(hasText(nativeString("Guarded")) and hasClickAction()).assertIsSelected()
        }
      }
      composeRule.runOnIdle { fresh.onBackPressedDispatcher.onBackPressed() }
      when (page) {
        "Permissions" -> assertAttachmentsThenDismiss()
        "Context" -> assertActionsThenDismiss()
        else -> composeRule.onNode(isDialog()).assertDoesNotExist()
      }
    }
  }

  @Test
  fun modelSessionLateRetirementCannotRemoveItsReplacement() {
    val model = showChat()
    val owner =
      ChatModelPickerSessionOwner(chatActivity, chatActivity.window.decorView, (chatActivity as LifecycleOwner).lifecycle) {
        model.isCurrentChatComposerOwner(it)
      }
    lateinit var old: ChatModelPickerSession
    lateinit var fresh: ChatModelPickerSession
    composeRule.runOnUiThread {
      owner.publishFeatures(WindowDisplayFeatureSnapshot(ready = true))
      owner.open(model.captureChatShareOwner(), controller.sessionKey.value)
      old = checkNotNull(owner.visible)
      owner.retire(old)
      owner.open(model.captureChatShareOwner(), controller.sessionKey.value)
      fresh = checkNotNull(owner.visible)
      assertNotSame(old, fresh)
      assertFalse(owner.admit(old))
    }
    composeRule.runOnIdle {
      assertTrue(owner.visible === fresh)
      // Invoke the real production owner, not Material semantics on a detached node.
      owner.retire(old)
      assertFalse(owner.admit(old))
    }
    composeRule.runOnIdle {
      assertTrue(owner.visible === fresh)
      owner.dispose()
    }
  }

  private fun sheetComposeView(dialog: ComponentDialog): View {
    fun find(view: View): View? {
      if (view.parent is DialogWindowProvider) return view
      if (view is ViewGroup) {
        for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
      }
      return null
    }
    return checkNotNull(find(checkNotNull(dialog.window).decorView))
  }

  private fun sheetTouch(
    dialog: ComponentDialog,
    action: Int,
    x: Float,
    y: Float,
    downTime: Long,
    eventTime: Long,
  ): Boolean {
    val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
    try {
      return dialog.dispatchTouchEvent(event)
    } finally {
      event.recycle()
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun modelSelectionPinsNamedDefaultAndKeepsAdmittedEffectOwned() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    var providersOpened = 0
    val model = showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp }, onOpenProvidersModels = { providersOpened++ })
    openComposer()
    val originalOwner = model.captureChatShareOwner()
    val originalSession = controller.sessionKey.value
    composeRule.runOnIdle { controllerFlow<String?>("_defaultModelRef").value = "openai/gpt-5.2" }
    val unavailableReason = AtomicReference<GatewayModelUnavailableReason?>(null)
    val catalogRequests = ConcurrentLinkedQueue<Pair<GatewayModelUnavailableReason?, Job>>()
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      val reason = unavailableReason.get()
      if (method == "models.list") catalogRequests.add(reason to currentCoroutineContext().job)
      val response = originalRequest(gatewayId, method, params)
      if (method == "models.list") {
        val catalog = Json.parseToJsonElement(response).jsonObject
        val models =
          catalog.getValue("models").jsonArray.map { item ->
            val model = item.jsonObject
            if (model["provider"] == JsonPrimitive("openai") && model["id"] == JsonPrimitive("gpt-5.2")) {
              val wireReason =
                when (reason) {
                  GatewayModelUnavailableReason.MissingAuth -> "missing-auth"
                  GatewayModelUnavailableReason.AuthFailed -> "auth-failed"
                  GatewayModelUnavailableReason.Cooldown -> "cooldown"
                  null -> null
                }
              JsonObject(model + mapOf("available" to JsonPrimitive(reason == null), "unavailableReason" to JsonPrimitive(wireReason)))
            } else {
              model
            }
          }
        JsonObject(catalog + ("models" to JsonArray(models))).toString()
      } else {
        response
      }
    }
    requestField.set(controller, request)
    try {
      withSessionPatchRequests(
        response = { """{"entry":{"key":"$originalSession","modelOverride":null},"resolved":{"modelProvider":"openai","model":"gpt-5.2"}}""" },
      ) { admitted, release ->
        val catalog = controllerFlow<List<GatewayModelSummary>>("_modelCatalog")
        // Commands can arrive before models.list finishes; capture the catalog only after its model exists.
        composeRule.waitUntil { composeRule.runOnIdle { catalog.value.any { it.providerQualifiedRef() == "openai/gpt-5.2" } } }
        val availableCatalog = catalog.value

        fun publishAvailability(reason: GatewayModelUnavailableReason?) {
          val expectedCatalog =
            availableCatalog.map {
              if (it.providerQualifiedRef() == "openai/gpt-5.2") it.copy(available = reason == null, unavailableReason = reason) else it
            }
          val previousRequests = catalogRequests.size
          composeRule.runOnIdle {
            // Retire startup reads and publish through the owner instead of racing its catalog writes.
            unavailableReason.set(reason)
            controller.refreshCommands()
          }
          val catalogRefresh =
            object : IdlingResource {
              override val isIdleNow: Boolean
                get() {
                  val requests = catalogRequests.drop(previousRequests).filter { it.first == reason }
                  return requests.isNotEmpty() && requests.all { it.second.isCompleted } &&
                    model.chatModelCatalog.value == expectedCatalog
                }

              override fun getDiagnosticMessageIfBusy(): String =
                "Catalog availability=$reason requests=${catalogRequests.size - previousRequests} " +
                  "published=${model.chatModelCatalog.value.map { it.unavailableReason }}"
            }
          composeRule.registerIdlingResource(catalogRefresh)
          try {
            composeRule.waitForIdle()
          } finally {
            composeRule.unregisterIdlingResource(catalogRefresh)
          }
          composeRule.runOnIdle {
            assertEquals(
              reason,
              model.chatModelCatalog.value
                .first { it.providerQualifiedRef() == "openai/gpt-5.2" }
                .unavailableReason,
            )
          }
        }

        fun openDefaultRow(): SemanticsNodeInteraction {
          composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
          // OpenAI offers only this model, and it already heads the sheet as the current one.
          composeRule.onNode(hasText("OpenAI") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).assertDoesNotExist()
          return composeRule.onNode(hasText(nativeString("Default")) and hasClickAction())
        }

        for (reason in listOf(GatewayModelUnavailableReason.MissingAuth, GatewayModelUnavailableReason.AuthFailed, GatewayModelUnavailableReason.Cooldown)) {
          publishAvailability(reason)
          val row = openDefaultRow()
          val beforeProviders = providersOpened
          if (reason == GatewayModelUnavailableReason.Cooldown) {
            row.assertIsNotEnabled().performClick()
            composeRule.runOnIdle { (checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            assertEquals(beforeProviders, providersOpened)
          } else {
            row.assertIsEnabled().performClick()
            composeRule.runOnIdle { assertEquals("An unavailable default must open Providers", beforeProviders + 1, providersOpened) }
          }
          composeRule.onNode(isDialog()).assertDoesNotExist()
          assertTrue("An unavailable model must not change the override", admitted.isEmpty())
        }

        publishAvailability(null)
        val staleSelect = checkNotNull(openDefaultRow().fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        composeRule.mainClock.autoAdvance = false
        publishAvailability(GatewayModelUnavailableReason.Cooldown)
        composeRule.runOnUiThread {
          assertTrue("The old row remains attached before recomposition", checkNotNull(ShadowDialog.getLatestDialog()).isShowing)
          staleSelect()
          assertTrue("A rendered model must revalidate current availability before selection", admitted.isEmpty())
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.runOnIdle { (checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        publishAvailability(null)
        composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
        composeRule.onNode(hasText(nativeString("Default")) and hasClickAction()).performClick()
        composeRule.waitUntil { admitted.size == 1 }
        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertFalse(release.isCompleted)
        composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
        composeRule.onNodeWithContentDescription(nativeString("Search models")).assertIsDisplayed()
        composeRule.runOnUiThread {
          runBlocking {
            sheetFeatures.publish(listOf(testFold(Rect(0, 0, 800, 800))))
            sheetFeatures.publish(emptyList())
          }
        }
        composeRule.waitForIdle()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
        composeRule.onNodeWithContentDescription(nativeString("Search models")).assertIsDisplayed()
        val fresh = checkNotNull(ShadowDialog.getLatestDialog())
        composeRule.runOnIdle { release.complete(Unit) }
        composeRule.waitUntil { composeRule.runOnIdle { originalSession !in model.chatPendingSessionSettingsKeys.value } }
        assertTrue("Business completion must not close the new selector", fresh.isShowing)
        assertEquals(1, admitted.size)
        val (gateway, payload) = admitted.single()
        assertEquals("A named row pins that model independently of its default badge", JsonPrimitive("openai/gpt-5.2"), payload["model"])
        assertEquals(originalOwner.gatewayStableId, gateway)
        assertEquals(JsonPrimitive(originalSession), payload["key"])
        assertEquals(JsonPrimitive(originalOwner.agentId), payload["agentId"])
        composeRule.onNode(hasText("GPT-5.2") and hasText(nativeString("Default")) and hasClickAction()).assertIsDisplayed()
        composeRule.onNodeWithText(nativeString("Default model")).performScrollTo().performClick()
        composeRule.waitUntil { admitted.size == 2 }
        assertEquals("Only the separate default action clears the override", kotlinx.serialization.json.JsonNull, admitted.last().second["model"])
      }
    } finally {
      requestField.set(controller, originalRequest)
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun modelBackDuringUnplacedPaneChangeRetiresOpeningAndAllowsReopen() {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp })
    openComposer()
    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    composeRule.onNodeWithText(nativeString("Default model")).assertIsDisplayed()
    val old = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      runBlocking { sheetFeatures.publish(listOf(testFold(Rect(390, 0, 410, 800)))) }
      // Both panes are usable, but A's previous placement is no longer authoritative.
      old.onBackPressedDispatcher.onBackPressed()
    }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nativeString("Model")).performClick()
    composeRule.onNodeWithText(nativeString("Default model")).assertIsDisplayed()
    val fresh = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    assertNotSame(old.window, fresh.window)
    composeRule.runOnIdle { fresh.onBackPressedDispatcher.onBackPressed() }
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w800dp-h800dp-mdpi")
  fun contextOpeningWithExistingImeKeepsDraftSelectionAndNativeBack() {
    showChat(viewportWidth = 720.dp, viewportHeight = { 720.dp }, useChatShell = true)
    val editor = composerEditor()
    editor.performClick().performTextReplacement("IME before selector")
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(3, 6, false)) }
    val editorId = editor.fetchSemanticsNode().id
    applyChatImeInsets()
    openContextPicker()
    composeRule.onNodeWithText(nativeString("Latest run tokens").uppercase()).performScrollTo().assertIsDisplayed()
    val dialog = checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog
    composeRule.runOnIdle {
      ViewCompat.dispatchApplyWindowInsets(
        checkNotNull(dialog.window).decorView,
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 220))
          .setVisible(WindowInsetsCompat.Type.ime(), true)
          .build(),
      )
    }
    composeRule.onNodeWithText("\$0.0015").performScrollTo().assertIsDisplayed()
    composeRule.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
    assertActionsThenDismiss()
    editor.assertTextEquals("IME before selector")
    assertEquals(editorId, editor.fetchSemanticsNode().id)
    assertEquals(TextRange(3, 6), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
  }

  @Test
  fun contextMenuRetiresAcrossSessionAndGatewayChangesWithoutSendingDraft() {
    val gatewayId = AndroidScreenshotFixture.gatewayId
    val otherGatewayId = "context-other-gateway"
    for (id in listOf(gatewayId, otherGatewayId)) {
      prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = id, kind = GatewayRegistryEntryKind.MANUAL, name = "Context fixture"))
    }
    prefs.gatewayRegistry.setActive(gatewayId)
    val model = showChat()
    val originalOwner = model.captureChatShareOwner()
    composerEditor().performTextReplacement("Keep this context draft")
    withChatSendRequests { sent ->
      for (switchGateway in listOf(false, true)) {
        val owner = model.captureChatShareOwner()
        val item = openContextMenu()
        if (switchGateway) {
          val staleAction = checkNotNull(item.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
          composeRule.mainClock.autoAdvance = false
          composeRule.runOnUiThread {
            prefs.gatewayRegistry.setActive(otherGatewayId)
            assertFalse(model.isCurrentChatComposerOwner(owner))
            // Deliver the queued click before Compose detaches the old menu row.
            staleAction()
          }
          composeRule.mainClock.autoAdvance = true
        } else {
          composeRule.runOnIdle {
            val other = model.chatSessions.value.first { it.key != owner.sessionKey }
            model.switchChatSession(other.key, other.ownerAgentId)
          }
        }
        composeRule.waitUntil { !model.isCurrentChatComposerOwner(owner) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(nativeString("Context")).assertDoesNotExist()
        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertEquals("Keep this context draft", model.chatComposerState.textDrafts[originalOwner])
        assertTrue(sent.isEmpty())
      }
    }
  }

  private class SheetFeatures : Flow<WindowLayoutInfo> {
    private val collectors = mutableSetOf<FlowCollector<WindowLayoutInfo>>()
    var deliveries = 0
      private set
    private var latest = WindowLayoutInfo(emptyList())

    override suspend fun collect(collector: FlowCollector<WindowLayoutInfo>) {
      collectors.add(collector)
      try {
        collector.emit(latest)
        awaitCancellation()
      } finally {
        collectors.remove(collector)
      }
    }

    suspend fun publish(features: List<DisplayFeature>) {
      latest = WindowLayoutInfo(features)
      check(collectors.isNotEmpty())
      collectors.toList().forEach { it.emit(latest) }
      deliveries++
    }
  }

  @Test
  fun lockedModelPickerExplainsNativeOwnershipAndKeepsOtherControlsAvailable() {
    showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp })
    openComposer()
    val sessionKey = controller.sessionKey.value
    val model = composeRule.onNodeWithContentDescription(nativeString("Model"))
    val defaultModel = hasText(nativeString("Default model")) and hasClickAction()

    for ((runtimeId, label) in listOf("codex" to nativeString("Native Codex model"), "other" to nativeString("Locked session model"))) {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"sessionKey":"$sessionKey","agentId":"main","phase":"message","session":{"key":"$sessionKey","sessionId":"native-model-session","modelSelectionLocked":true,"agentRuntime":{"id":"$runtimeId","source":"session"}}}""",
        )
      }
      model.assertTextEquals(label).assertIsEnabled().performClick()
      composeRule.onNodeWithText(nativeString("Model selection is locked for this session.")).assertIsDisplayed()
      composeRule.onNodeWithContentDescription(nativeString("Providers")).assertDoesNotExist()
      composeRule.onNode(defaultModel).assertDoesNotExist()
      composeRule.onNode(hasText("GPT-5.2") and hasClickAction()).assertDoesNotExist()
      composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { dismiss -> assertTrue(dismiss()) }
      composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
      composeRule.onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog())).assertIsEnabled().performClick()
      composeRule.onNodeWithContentDescription(nativeString("Back")).performClick()
      assertAttachmentsThenDismiss()
      openContextPicker()
      composeRule.onNodeWithText(nativeString("Latest run tokens").uppercase()).assertIsDisplayed()
      composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
      assertActionsThenDismiss()
      composeRule.onNodeWithContentDescription(nativeString("Thinking")).assertIsEnabled()

      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"sessionKey":"$sessionKey","agentId":"main","phase":"message","session":{"key":"$sessionKey","thinkingLevel":"high"}}""",
        )
      }
      model.assertTextEquals(label)
    }

    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"sessionKey":"$sessionKey","agentId":"main","phase":"message","session":{"key":"$sessionKey","modelSelectionLocked":false}}""",
      )
    }
    model.assertTextEquals("GPT-5.2").performClick()
    composeRule.onNode(defaultModel).assertIsEnabled()
  }

  @Test
  fun lockedParentDisablesNewChatInWorktreeUntilUnlocked() {
    showChat(viewportHeight = { 640.dp })
    val sessionKey = controller.sessionKey.value
    composeRule.runOnIdle {
      @Suppress("UNCHECKED_CAST")
      val agents =
        NodeRuntime::class.java
          .getDeclaredField("_gatewayAgents")
          .apply { isAccessible = true }
          .get(runtime) as MutableStateFlow<List<GatewayAgentSummary>>
      agents.value = agents.value.map { it.copy(workspaceGit = true) }
      controller.handleGatewayEvent(
        "agent",
        """{"sessionKey":"$sessionKey","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
      )
    }
    composeRule.onNodeWithContentDescription(nativeString("Chat actions")).performClick()
    val label = app.getString(R.string.new_chat_in_worktree)
    val newChat = composeRule.onNodeWithText(label)
    newChat.assertIsDisplayed().assertIsEnabled()
    assertEquals(
      composeRule.onNodeWithText(nativeString("Dashboard"), useUnmergedTree = true).getUnclippedBoundsInRoot().left,
      composeRule.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot().left,
    )

    for (locked in listOf(true, false)) {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"sessionKey":"$sessionKey","agentId":"main","phase":"message","session":{"key":"$sessionKey","modelSelectionLocked":$locked}}""",
        )
      }
      if (locked) newChat.assertIsNotEnabled() else newChat.assertIsEnabled()
    }
  }

  @Test
  fun pickerImportKeepsSendDisabledUntilCaptionAndAttachmentAreReady() {
    val caption = "Caption for the picked note"
    withDeferredPickerAttachment(caption) { model, attachment, release ->
      val owner = model.captureChatShareOwner()
      val editor = composerEditor()
      editor.assertTextEquals(caption)
      composeRule.onNodeWithText(nativeString("Preparing attachments…")).assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsNotEnabled()
      composeRule.runOnIdle {
        assertEquals(ChatComposerSendStartResult.Unavailable, model.chatComposerState.beginSend(owner).result)
      }

      release.complete(listOf(attachment))
      composeRule.waitUntil {
        composeRule.runOnIdle { model.chatComposerState.attachments.value[owner] == listOf(attachment) }
      }
      composeRule.onNodeWithText(attachment.fileName).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Preparing attachments…")).assertDoesNotExist()
      editor.assertTextEquals(caption)
      composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsEnabled()
      composeRule.runOnIdle {
        val request = requireNotNull(model.chatComposerState.beginSend(owner).request)
        try {
          assertEquals(caption, request.message)
          assertEquals(listOf(attachment), request.attachments)
        } finally {
          model.chatComposerState.completeSend(request, accepted = false)
        }
      }
    }
  }

  @Test
  fun pickedDocumentReadFailureKeepsCaptionAndReportsAnAttachmentFailure() {
    val caption = "Keep this caption if the document is unavailable"
    withDeferredPickerAttachment(caption) { model, attachment, release ->
      val owner = model.captureChatShareOwner()
      release.completeExceptionally(IOException("Synthetic document temporarily unavailable"))
      composeRule.waitUntil {
        composeRule.runOnIdle { owner in model.chatComposerState.attachmentNotices.value }
      }
      composeRule.onNodeWithText(nativeString("Could not stage an attachment for sending.")).assertIsDisplayed()
      composeRule.onNodeWithText(attachment.fileName).assertDoesNotExist()
      composerEditor().assertTextEquals(caption)
      composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsEnabled()
    }
  }

  @Test
  fun attachmentMenuDoesNotRestoreWhileDraftAndExplicitReopeningRemainUsable() {
    val restoration = StateRestorationTester(composeRule)
    showChat(viewportHeight = { 640.dp }, restorationTester = restoration)
    val editor = composerEditor()
    editor.performTextInput("retained menu draft")
    editor.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(4, 4, false)) }
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    composeRule.onNode(isDialog()).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Add attachment")).assertIsDisplayed()
    val rows =
      listOf("Camera", "Gallery", "Files", "Location", "Permissions").map { label ->
        composeRule
          .onNode(hasText(nativeString(label)) and hasClickAction() and hasAnyAncestor(isDialog()))
          .assertIsDisplayed()
          .assertIsEnabled()
          .getUnclippedBoundsInRoot()
      }
    rows.zipWithNext().forEach { (first, second) ->
      assertTrue("Attachment actions form nonoverlapping vertical rows", first.bottom <= second.top)
      assertEquals("Attachment rows share their left edge", first.left.value, second.left.value, 1f)
      assertEquals("Attachment rows share their right edge", first.right.value, second.right.value, 1f)
    }
    rows.forEach { row ->
      assertTrue("Every attachment row retains a complete touch target", row.right - row.left >= 48.dp && row.bottom - row.top >= 48.dp)
    }
    composeRule.onNode(hasText(nativeString("Videos")) and hasAnyAncestor(isDialog())).assertDoesNotExist()
    composeRule.onNode(hasText(nativeString("Location")) and hasClickAction()).performClick()
    composeRule.onNodeWithText(nativeString("Add your current location to the draft. Review it before sending.")).assertIsDisplayed()
    composeRule
      .onNodeWithText(nativeString("Use current location"))
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
    composeRule.onNodeWithText(nativeString("Gallery")).assertDoesNotExist()
    editor.assertTextEquals("retained menu draft")
    assertEquals(TextRange(4), editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    composeRule.onNodeWithContentDescription(nativeString("Back")).assertIsDisplayed().performClick()
    composeRule.onNode(hasText(nativeString("Gallery")) and hasClickAction()).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Use current location")).assertDoesNotExist()
    restoration.emulateSavedInstanceStateRestore()
    composeRule.waitForIdle()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    editor.assertTextEquals("retained menu draft")
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    for (label in listOf("Camera", "Gallery", "Files", "Location", "Permissions")) {
      composeRule.onNode(hasText(nativeString(label)) and hasClickAction() and hasAnyAncestor(isDialog())).assertIsDisplayed()
    }
    composeRule.onNode(hasText(nativeString("Location")) and hasClickAction()).performClick()
    composeRule.runOnIdle {
      (checkNotNull(ShadowDialog.getLatestDialog()) as ComponentDialog).onBackPressedDispatcher.onBackPressed()
    }
    composeRule.onNode(isDialog()).assertDoesNotExist()
    editor.assertTextEquals("retained menu draft")
  }

  @Test
  fun narrowComposerKeepsModelNamesOnOneLineWithLargeTextAndContextUsage() {
    NativeStringResources.setApplicationLocales(LocaleListCompat.forLanguageTags("fr"))
    val fontScale = mutableStateOf(1f)
    val viewModel = showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp }, fontScale = { fontScale.value }, talkActive = true)
    openComposer()
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val modelLabel = AtomicReference("GPT-5.6 Sol")
    val catalogRequests = ConcurrentLinkedQueue<Pair<String, Job>>()
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      val requestedLabel = modelLabel.get()
      if (method == "models.list") catalogRequests.add(requestedLabel to currentCoroutineContext().job)
      val response = originalRequest(gatewayId, method, params)
      if (method == "models.list") {
        val metadata = Json.parseToJsonElement(response).jsonObject
        val models =
          metadata.getValue("models").jsonArray.map { model ->
            JsonObject(model.jsonObject + ("name" to JsonPrimitive(requestedLabel)))
          }
        JsonObject(metadata + ("models" to JsonArray(models))).toString()
      } else {
        response
      }
    }
    requestField.set(controller, request)
    try {
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"reason":"patch","session":{"key":"${AndroidScreenshotFixture.mainSessionKey}","totalTokens":24000,"totalTokensFresh":true,"contextTokens":200000}}""",
        )
      }
      composeRule.onNodeWithContentDescription(nativeString("Context")).assertDoesNotExist()
      openContextPicker()
      composeRule.onNodeWithText("24k / 200k · 12%").assertIsDisplayed()
      composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss) { assertTrue(it()) }
      assertActionsThenDismiss()
      val longName = "A very long model display name for a narrow screen"
      listOf(1f, 1.5f).forEach { scale ->
        composeRule.runOnIdle { fontScale.value = scale }
        listOf("Claude Opus 4.6", "GPT-5.6 Sol", "GPT-5.2", longName).forEach { name ->
          val previousRequests = catalogRequests.size
          composeRule.runOnIdle {
            modelLabel.set(name)
            controller.handleGatewayEvent("chat.metadata.changed", "{}")
          }
          // Metadata refresh runs on IO; its job and Main's bridge must settle before layout assertions.
          val catalogRefresh =
            object : IdlingResource {
              override val isIdleNow: Boolean
                get() {
                  val requests = catalogRequests.drop(previousRequests).filter { it.first == name }
                  return requests.isNotEmpty() && requests.all { it.second.isCompleted } &&
                    viewModel.chatModelCatalog.value.any { it.name == name }
                }

              override fun getDiagnosticMessageIfBusy(): String =
                "Catalog label=$name requests=${catalogRequests.size - previousRequests} " +
                  "published=${viewModel.chatModelCatalog.value.map { it.name }}"
            }
          composeRule.registerIdlingResource(catalogRefresh)
          try {
            composeRule.waitForIdle()
          } finally {
            composeRule.unregisterIdlingResource(catalogRefresh)
          }
          composeRule
            .onAllNodes(hasContentDescription(nativeString("Model")) and hasText(name))
            .assertCountEquals(1)
          assertComposerControlsVisible(talkActive = true, modelLabel = name)
          val label = composeRule.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
          val layouts = mutableListOf<TextLayoutResult>()
          label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
          val layout = layouts.single()
          assertEquals("Model labels must stay on one line: $name", 1, layout.lineCount)
          assertTrue("The model label must not be clipped vertically", layout.multiParagraph.height <= layout.size.height)
          if (name == longName) {
            assertTrue("Long model names must show an ellipsis", layout.isLineEllipsized(0))
          }
        }
      }
    } finally {
      requestField.set(controller, originalRequest)
    }
  }

  @Test
  fun textDraftKeepsDisabledSendWhileAnotherAdmissionIsPending() {
    assertDraftKeepsDisabledSendWhileAdmissionIsPending(text = "Still writing the next message")
  }

  @Test
  fun attachmentOnlyDraftKeepsDisabledSendWhileAnotherAdmissionIsPending() {
    assertDraftKeepsDisabledSendWhileAdmissionIsPending(
      attachment = PendingAttachment(id = "note", fileName = "note.txt", mimeType = "text/plain", base64 = "SGVsbG8="),
    )
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun longAttachmentKeepsRemoveTargetInsideComposerAcrossWidthAndFontScale() {
    val width = mutableStateOf(320.dp)
    val fontScale = mutableStateOf(2f)
    val viewModel =
      showChat(
        viewportHeight = { 640.dp },
        currentViewportWidth = { width.value },
        fontScale = { fontScale.value },
      )
    val owner = viewModel.captureChatShareOwner()
    val attachment =
      PendingAttachment(
        id = "long-document",
        fileName = "release-notes-".repeat(30) + ".txt",
        mimeType = "text/plain",
        base64 = "SGVsbG8=",
      )
    composeRule.runOnIdle { viewModel.chatComposerState.addAttachments(owner, listOf(attachment)) }
    for (viewportWidth in listOf(320.dp, 360.dp)) {
      for (scale in listOf(2f, 1f)) {
        composeRule.runOnIdle {
          width.value = viewportWidth
          fontScale.value = scale
        }
        captureComposerProof("long-attachment-${viewportWidth.value.toInt()}-$scale")
        val composer = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
        val remove = composeRule.onNodeWithContentDescription(nativeString("Remove attachment"))
        val target = remove.assertIsDisplayed().assertHasClickAction().getUnclippedBoundsInRoot()
        assertTrue("The complete remove target must fit without horizontal scrolling: $target in $composer", target.left >= composer.left && target.right <= composer.right)
        assertEquals(48f, (target.right - target.left).value, 0.5f)
        assertEquals(48f, (target.bottom - target.top).value, 0.5f)
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(attachment.fileName).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        assertTrue("A long filename must ellipsize inside the remaining chip width", layouts.single().isLineEllipsized(0))
        assertCompactComposerCircle(remove)
      }
    }
    // Tap outside the painted circle but inside the full target.
    composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).performTouchInput {
      click(Offset(this.width / 2f, 2f))
    }
    composeRule.onNodeWithText(attachment.fileName).assertDoesNotExist()
    composeRule.runOnIdle {
      val remaining = viewModel.chatComposerState.attachments.value[owner]
      assertTrue(remaining.isNullOrEmpty())
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun cameraCapturesAndMixedGalleryPreserveDraftWithoutSending() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val permissionWasGranted = app.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val model = showChat(viewportHeight = { 720.dp })
    val owner = model.captureChatShareOwner()
    val photoBytes = Base64.getDecoder().decode(syntheticLargeChatPhotoBase64())
    // The native result boundary stages these bytes; playable-video decoding is a separate contract.
    val videoBytes = "synthetic camera video payload".toByteArray()
    val messages = model.chatMessages.value
    val outbox = model.chatOutboxItems.value
    val caption = "Review this camera attachment"
    val files = mutableListOf<File>()
    val editor = composerEditor()

    fun openCamera() {
      composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
      composeRule.onNode(hasText(nativeString("Camera")) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
    }
    try {
      shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
      editor.performTextReplacement(caption)
      openCamera()
      val permissionRequest = checkNotNull(shadowOf(chatActivity).lastRequestedPermission)
      assertEquals(listOf(Manifest.permission.CAMERA), permissionRequest.requestedPermissions.toList())
      val permissionActivity = checkNotNull(shadowOf(chatActivity).nextStartedActivityForResult)
      assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", permissionActivity.intent.action)
      assertEquals(permissionRequest.requestCode, permissionActivity.requestCode)
      composeRule.runOnIdle {
        chatActivity.onRequestPermissionsResult(permissionRequest.requestCode, permissionRequest.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
      }
      composeRule.onNodeWithText(nativeString("Permission required")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Cancel")).performClick()
      editor.assertTextEquals(caption)
      assertFalse(model.chatComposerState.hasPendingGatewaySwitchWork(owner))

      shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
      for ((mode, outcome) in listOf("Photos" to "cancelled", "Photos" to "revoked", "Photos" to "captured", "Video" to "captured")) {
        editor.performTextReplacement(caption)
        openCamera()
        composeRule.waitUntil(timeoutMillis = 5_000) {
          shadowOf(chatActivity).peekNextStartedActivityForResult() != null
        }
        val request = checkNotNull(shadowOf(chatActivity).nextStartedActivityForResult)
        assertEquals(ChatCameraActivity::class.java.name, checkNotNull(request.intent.component).className)
        composeRule.onNode(isDialog()).assertDoesNotExist()
        val captureId = checkNotNull(request.intent.getStringExtra(ChatCameraActivity.EXTRA_CAPTURE_ID))
        assertEquals(captureId, UUID.fromString(captureId).toString())
        val directory = File(app.cacheDir, "chat-camera/$captureId")
        assertTrue("A single tap opens the camera with its own output directory", directory.isDirectory)
        val file = File.createTempFile("capture-", if (mode == "Photos") ".jpg" else ".mp4", directory)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        files += directory
        checkNotNull(app.contentResolver.openOutputStream(uri)).use { it.write(if (mode == "Photos") photoBytes else videoBytes) }
        if (outcome == "revoked") {
          composeRule.runOnIdle { runBlocking { model.clearChatComposerGateway(checkNotNull(owner.gatewayStableId)) } }
          editor.performTextReplacement(caption)
        }
        composeRule.runOnIdle {
          assertTrue(
            (chatActivity as ComponentActivity).activityResultRegistry.dispatchResult(
              request.requestCode,
              if (outcome == "cancelled") Activity.RESULT_CANCELED else Activity.RESULT_OK,
              Intent().setData(uri),
            ),
          )
        }
        // Camera import and its directory cleanup run outside Compose's idling registry.
        val cameraImport =
          object : IdlingResource {
            override val isIdleNow: Boolean
              get() = !directory.exists() && !model.chatComposerState.hasPendingImport(owner)

            override fun getDiagnosticMessageIfBusy(): String =
              "Camera $mode/$outcome directoryExists=${directory.exists()} " +
                "pendingImport=${model.chatComposerState.hasPendingImport(owner)}"
          }
        composeRule.registerIdlingResource(cameraImport)
        try {
          composeRule.waitForIdle()
        } finally {
          composeRule.unregisterIdlingResource(cameraImport)
        }
        assertFalse("Camera import removes its temporary capture directory", directory.exists())
        assertFalse("Camera import releases its pending-import gate", model.chatComposerState.hasPendingImport(owner))
        editor.assertTextEquals(caption)
        assertFalse("Camera completion releases its media lease", model.chatComposerState.hasPendingGatewaySwitchWork(owner))
        if (outcome != "captured") {
          assertTrue(
            "Cancelled or revoked camera results cannot attach a photo",
            model.chatComposerState.attachments.value[owner]
              .isNullOrEmpty(),
          )
          composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).assertDoesNotExist()
        } else {
          val attachment =
            model.chatComposerState.attachments.value[owner]
              .orEmpty()
              .single()
          if (mode == "Photos") {
            assertEquals("image/jpeg", attachment.mimeType)
            composeRule.waitForIdle()
            composeRule.onAllNodesWithContentDescription("image/jpeg").assertCountEquals(0)
            imageDecodeDispatcher.scheduler.advanceUntilIdle()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithContentDescription("image/jpeg").assertCountEquals(1)
            captureComposerProof("composer-photo")
            composeRule.onNodeWithContentDescription("image/jpeg").assertIsDisplayed().performClick()
            composeRule.onNodeWithContentDescription(nativeString("Close image preview")).assertIsDisplayed()
            composeRule.onNodeWithText("100%").assertIsDisplayed()
            composeRule.onNodeWithContentDescription(nativeString("Close image preview")).performClick()
          } else {
            assertEquals("video/mp4", attachment.mimeType)
            assertEquals(Base64.getEncoder().encodeToString(videoBytes), attachment.base64)
            composeRule.onNodeWithText(attachment.fileName).assertIsDisplayed()
          }
          composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).performClick()
        }
      }
      composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
      composeRule.onNode(hasText(nativeString("Gallery")) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
      val gallery = checkNotNull(shadowOf(chatActivity).nextStartedActivityForResult)
      assertEquals(MediaStore.ACTION_PICK_IMAGES, gallery.intent.action)
      assertEquals("The system picker must allow both images and videos", null, gallery.intent.type)
      assertTrue("Gallery allows multiple mixed-media selections", gallery.intent.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 1) > 1)
      composeRule.runOnIdle {
        assertTrue((chatActivity as ComponentActivity).activityResultRegistry.dispatchResult(gallery.requestCode, Activity.RESULT_CANCELED, null))
      }
      assertFalse("Cancelling Gallery releases its media lease", model.chatComposerState.hasPendingGatewaySwitchWork(owner))
      composeRule.runOnIdle {
        assertTrue(
          model.chatComposerState.attachments.value[owner]
            .isNullOrEmpty(),
        )
        assertEquals(messages, model.chatMessages.value)
        assertEquals(outbox, model.chatOutboxItems.value)
      }
      editor.assertTextEquals(caption)
    } finally {
      files.forEach { it.deleteRecursively() }
      if (permissionWasGranted) shadowOf(app).grantPermissions(Manifest.permission.CAMERA) else shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
    }
  }

  private fun captureComposerProof(name: String) {
    val directory = System.getenv("OPENCLAW_CHAT_WORK_PROOF_DIR") ?: return
    val folder = File(directory)
    check(folder.isDirectory || folder.mkdirs())
    val image = composeRule.onNodeWithTag("chat-viewport").captureToImage().asAndroidBitmap()
    assertTrue("Capture the complete nonempty ChatScreen", image.width >= 320 && image.height >= 640)
    val file = File(folder, "$name.png")
    check(!file.exists())
    file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
  }

  private fun assertCompactComposerCircle(button: SemanticsNodeInteraction) {
    val target = button.assertIsDisplayed().assertHasClickAction().getUnclippedBoundsInRoot()
    assertEquals("Action width must remain 48dp", 48f, (target.right - target.left).value, 0.5f)
    assertEquals("Action height must remain 48dp", 48f, (target.bottom - target.top).value, 0.5f)
    val pixels = button.captureToImage().toPixelMap()
    val centerX = pixels.width / 2
    val outerY = (pixels.height * 4f / 48f).roundToInt()
    val innerY = (pixels.height * 12f / 48f).roundToInt()
    assertTrue(
      "The 32dp painted circle must leave an unpainted inset inside the 48dp target",
      pixels[centerX, outerY].toArgb() != pixels[centerX, innerY].toArgb(),
    )
    val fill = pixels[centerX, innerY].toArgb()
    val filledRows = (0 until pixels.height).filter { pixels[centerX, it].toArgb() == fill }
    val paintedHeight = (filledRows.last() - filledRows.first() + 1) * 48f / pixels.height
    assertEquals("The visible circle must remain 32dp", 32f, paintedHeight, 1f)
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun composerKeepsItsToolbarAndHeightThroughFocusAndDraftChanges() {
    val viewModel = showChat(viewportHeight = { 640.dp }, useChatShell = true)
    val composer = composeRule.onNodeWithTag("chat-composer-surface")
    val editor = composerEditor()

    fun height() = composer.getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }

    val restingHeight = height()

    fun assertResting() {
      assertEquals("The card retains a steady height", restingHeight, height(), 0.5f)
      assertComposerControlsVisible(primaryAction = "Stop")
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertDoesNotExist()
    }

    /** Shows the keyboard, then dismisses it the way Back does. */
    fun toggleKeyboard() {
      for (imeHeight in listOf(220, 0)) {
        composeRule.runOnIdle {
          ViewCompat.dispatchApplyWindowInsets(
            insetView,
            WindowInsetsCompat
              .Builder()
              .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeHeight))
              .setVisible(WindowInsetsCompat.Type.ime(), imeHeight > 0)
              .build(),
          )
        }
        composeRule.waitForIdle()
      }
    }

    assertTrue("The fixture must have an active run", controller.pendingRunCount.value > 0)
    assertResting()
    captureComposerProof("v5-composer-resting")
    val editorId = editor.fetchSemanticsNode().id
    editor.performClick()
    assertEquals("Focus never moves the toolbar", restingHeight, height(), 0.5f)
    assertComposerControlsVisible(primaryAction = "Stop")
    captureComposerProof("v5-composer-open")
    editor.performTextReplacement("Draft")
    toggleKeyboard()
    assertComposerControlsVisible(primaryAction = "Send")
    editor.performTextReplacement("")
    toggleKeyboard()
    assertResting()

    val owner = viewModel.captureChatShareOwner()
    composeRule.runOnIdle {
      viewModel.chatComposerState.addAttachments(owner, listOf(PendingAttachment(id = "note", fileName = "note.txt", mimeType = "text/plain", base64 = "SGVsbG8=")))
    }
    composeRule.waitForIdle()
    assertComposerControlsVisible(primaryAction = "Send")
    captureComposerProof("v5-composer-attachment")
    composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).performClick()
    composeRule.waitForIdle()
    assertResting()
    assertEquals("Opening and resting keep one editor", editorId, editor.fetchSemanticsNode().id)
  }

  @Test
  fun longProgressPlanKeepsEditorAndStopVisibleAndLastStepReachable() {
    val viewModel = showChat(viewportHeight = { 440.dp })
    openComposer()
    val steps = List(20) { index -> "Step ${index + 1}: verify the Android chat behavior and document the result." }
    showProgressCard(viewModel, steps)

    assertComposerControlsVisible()
    composeRule.onNodeWithContentDescription("Expand progress card").performClick()
    composeRule.onNodeWithText(steps.last()).performScrollTo().assertIsDisplayed()
    backFromSheet()
    assertComposerControlsVisible()
  }

  @Test
  fun workersCollapseIntoOnePillBesideAnAlwaysVisibleProgressPill() {
    val model = showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value
    showProgressCard(model, listOf("Check the final layout"))
    val parent = ChatSessionEntry("agent:main:parent", 3, label = "Release planning", ownerAgentId = "main")
    val chat = ChatSessionEntry(key, 2, label = "Current thread", parentSessionKey = parent.key)
    val running =
      List(4) { index ->
        ChatSessionEntry("agent:main:subagent:worker-$index", 1, label = "Investigating part $index", parentSessionKey = key, hasActiveRun = true, activeRunIds = listOf("run-$index"))
      }
    val finished = ChatSessionEntry("agent:main:subagent:finished", 1, label = "Finished report", parentSessionKey = key, status = "done", endedAt = System.currentTimeMillis())
    val rows = listOf(parent, chat, finished) + running
    composeRule.runOnIdle {
      ReflectionHelpers.callInstanceMethod<Unit>(
        controller,
        "publishSessions",
        ClassParameter.from(List::class.java, rows),
        ClassParameter.from(Boolean::class.javaPrimitiveType, false),
      )
    }
    composeRule.waitUntil { model.chatSessions.value.containsAll(rows) }
    val strip = composeRule.onNodeWithTag("chat-activity-strip")
    val back = composeRule.onNode(hasText(nativeString("Parent: \$title", "Release planning")) and hasAnyAncestor(hasTestTag("chat-activity-strip")))
    val workers = composeRule.onNode(hasText(nativeString("\$count working", 4)) and hasAnyAncestor(hasTestTag("chat-activity-strip")))
    val progress = composeRule.onNodeWithTag("chat-progress-pill")
    for (editing in listOf(false, true)) {
      if (editing) composerEditor().performTextReplacement("Keep this draft")
      val row = strip.assertIsDisplayed().getUnclippedBoundsInRoot()
      val composer = composeRule.onNodeWithTag("chat-composer-surface").getUnclippedBoundsInRoot()
      assertTrue("The strip must be immediately above the composer", composer.top - row.bottom in 0.dp..8.dp)
      assertTrue(strip.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0f)
      composeRule.onNodeWithText("Investigating part 0").assertDoesNotExist()
      for (pill in listOf(back, workers)) {
        val bounds =
          pill
            .performScrollTo()
            .assertIsDisplayed()
            .assertHasClickAction()
            .getUnclippedBoundsInRoot()
        assertTrue("Each pill belongs to the same row", bounds.top >= row.top && bounds.bottom <= row.bottom)
        // Wherever the other pills are scrolled, progress stays whole and in view.
        val fixed = progress.assertIsDisplayed().assertHasClickAction().getUnclippedBoundsInRoot()
        assertTrue("Progress stays inside the composer width: $fixed in $composer", fixed.left >= row.right && fixed.right <= composer.right)
      }
    }

    workers.performClick()
    composeRule.onNodeWithTag("chat-workers-list").assertIsDisplayed()
    composeRule.onNodeWithTag("chat-workers-list").performScrollToNode(hasText("Finished report"))
    composeRule.onNodeWithText("Finished report").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("chat-worker-detail").assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Stop")).assertDoesNotExist()
    backFromSheet()
    composeRule.onNodeWithTag("chat-workers-list").assertIsDisplayed()
    backFromSheet()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertEquals("Looking at workers never leaves the chat", key, model.chatSessionKey.value)
    composerEditor().assertTextEquals("Keep this draft")

    back.performScrollTo().performClick()
    composeRule.waitUntil { model.chatSessionKey.value == parent.key }
  }

  private fun runningWorker(parentKey: String) = ChatSessionEntry("agent:main:subagent:worker", 1, label = "Investigating the layout", parentSessionKey = parentKey, hasActiveRun = true, activeRunIds = listOf("run-worker"), status = "running")

  private fun publishSessionRows(
    model: MainViewModel,
    vararg rows: ChatSessionEntry,
  ) {
    composeRule.runOnIdle {
      ReflectionHelpers.callInstanceMethod<Unit>(
        controller,
        "publishSessions",
        ClassParameter.from(List::class.java, rows.toList()),
        ClassParameter.from(Boolean::class.javaPrimitiveType, false),
      )
    }
    composeRule.waitUntil { model.chatSessions.value.containsAll(rows.toList()) }
  }

  @Test
  fun workerThreadsKeepTheReadingPlaceFromThePillAndFromDetails() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val opened = mutableListOf<Pair<ChatOrigin, ChatDestination>>()
    withReaderHistory(assistantCount = 24, onOpenLinkedChat = { origin, chat -> opened += origin to chat }) { model ->
      val key = model.chatSessionKey.value
      val worker = runningWorker(key)
      publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"), worker)
      readerTranscript().performTouchInput { swipeDown() }
      composeRule.waitForIdle()

      fun openThread() {
        composeRule.onNode(hasText("Investigating the layout") and hasClickAction() and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        // This checks what the action hands over, not where the sheet puts its button.
        composeRule.onNodeWithText(nativeString("Open full thread")).performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        composeRule.waitForIdle()
        composeRule.onNode(isDialog()).assertDoesNotExist()
      }
      composeRule.onNode(hasText(nativeString("\$count working", 1)) and hasAnyAncestor(hasTestTag("chat-activity-strip"))).performScrollTo().performClick()
      openThread()
      // The screenshot Gateway advertises no methods, and Details only opens workers a Gateway can list.
      composeRule.runOnIdle { ReflectionHelpers.getField<MutableStateFlow<Set<String>>>(runtime, "chatPanelMethodsState").value = setOf("sessions.list") }
      composeRule.onNodeWithContentDescription(nativeString("Details and panels")).performClick()
      openThread()

      assertEquals(listOf(worker.key, worker.key), opened.map { it.second.sessionKey })
      val (fromPill, fromDetails) = opened.map { it.first }
      assertTrue("The place above the latest reply is kept", fromPill.reading != null)
      assertEquals("Details returns to the same place as the worker pill", fromPill, fromDetails)
    }
  }

  private fun sendFixtureRunEnd() =
    controller.handleGatewayEvent(
      "agent",
      """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
    )

  private fun endFixtureRun() = composeRule.runOnIdle { sendFixtureRunEnd() }

  /** The confirm button of the open question, not the Stop button behind it. */
  private fun confirmStop() = composeRule.onNode(hasText(nativeString("Stop")) and hasClickAction() and hasAnySibling(hasText(nativeString("Cancel"))))

  /** Records the chat stops that reach the Gateway while [block] runs. */
  private fun withChatStops(block: (model: MainViewModel, key: String, stops: ConcurrentLinkedQueue<JsonObject>) -> Unit) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val stops = ConcurrentLinkedQueue<JsonObject>()
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      if (method == "chat.abort") {
        stops.add(Json.parseToJsonElement(requireNotNull(params)).jsonObject)
        """{"ok":true,"aborted":true}"""
      } else {
        originalRequest(gatewayId, method, params)
      }
    }
    try {
      requestField.set(controller, request)
      block(model, model.chatSessionKey.value, stops)
    } finally {
      requestField.set(controller, originalRequest)
    }
  }

  @Test
  fun aStopTappedAsAWorkerStartsAsksBeforeStoppingTheChat() =
    withChatStops { model, key, stops ->
      publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"))
      val warning = nativeString("This chat stops where it is. Its workers may stop too.")
      val stop = composeRule.onNodeWithContentDescription(nativeString("Stop")).fetchSemanticsNode()
      val tap = checkNotNull(stop.config[SemanticsActions.OnClick].action)
      composeRule.runOnIdle {
        // The worker starts, but the tap lands on the button drawn without it.
        controller.handleGatewayEvent(
          "sessions.changed",
          """{"session":{"key":"agent:main:subagent:worker","agentId":"main","parentSessionKey":"$key","hasActiveRun":true,"activeRunIds":["run-worker"],"status":"running"}}""",
        )
        tap()
      }
      composeRule.onNodeWithText(warning).assertIsDisplayed()
      assertTrue("Asking stops nothing", stops.isEmpty())
      confirmStop().performClick()
      composeRule.waitUntil { stops.isNotEmpty() }
      assertEquals(JsonPrimitive("android-screenshot-active-run"), stops.single()["runId"])
    }

  @Test
  fun stoppingAChatWithWorkersSaysTheyMayStopTooAndNamesItsOneRun() =
    withChatStops { model, key, stops ->
      publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"), runningWorker(key))
      val warning = nativeString("This chat stops where it is. Its workers may stop too.")
      composeRule.onNodeWithContentDescription(nativeString("Stop")).performClick()
      composeRule.onNodeWithText(warning).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Cancel")).performClick()
      composeRule.onNodeWithText(warning).assertDoesNotExist()
      assertTrue("Asking stops nothing", stops.isEmpty())

      composeRule.onNodeWithContentDescription(nativeString("Stop")).performClick()
      confirmStop().performClick()
      composeRule.waitUntil { stops.isNotEmpty() }
      val stopped = stops.single()
      assertEquals(JsonPrimitive("android-screenshot-active-run"), stopped["runId"])

      composeRule.onNodeWithContentDescription(nativeString("Stop")).performClick()
      val confirm = checkNotNull(confirmStop().fetchSemanticsNode().config[SemanticsActions.OnClick].action)
      composeRule.runOnIdle {
        // The run ends, but the tap lands before the question can leave the screen.
        sendFixtureRunEnd()
        confirm()
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithText(warning).assertDoesNotExist()
      assertEquals("A question about a finished run stops nothing", 1, stops.size)
    }

  @Test
  fun withoutStopPermissionTheComposerOnlyShowsWorkAndAnOpenQuestionCannotFire() {
    val model = showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value
    val granted = runtimeScopes().value
    publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"), runningWorker(key))
    val working = nativeString("Working. You can watch this chat but not stop it.")

    fun assertOnlyWorking() {
      for (scopes in listOf(emptyList(), listOf("operator.read"))) {
        composeRule.runOnIdle { runtimeScopes().value = scopes }
        composeRule.onNodeWithContentDescription(working).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(nativeString("Stop")).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(nativeString("Stop a worker")).assertDoesNotExist()
      }
    }
    assertOnlyWorking()
    endFixtureRun()
    assertOnlyWorking()

    composeRule.onNode(hasText(nativeString("\$count working", 1)) and hasAnyAncestor(hasTestTag("chat-activity-strip"))).performScrollTo().performClick()
    composeRule.onNodeWithText("Investigating the layout").performClick()
    composeRule.onNodeWithText(nativeString("You can watch this worker but not stop it.")).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Stop")).assertDoesNotExist()

    composeRule.runOnIdle { runtimeScopes().value = granted }
    composeRule.onNodeWithText(nativeString("Stop")).performClick()
    composeRule.onNodeWithText(nativeString("Stop this worker?")).assertIsDisplayed()
    val confirm = checkNotNull(confirmStop().fetchSemanticsNode().config[SemanticsActions.OnClick].action)
    composeRule.runOnIdle {
      runtimeScopes().value = emptyList()
      confirm()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText(nativeString("Stop this worker?")).assertDoesNotExist()
    assertTrue("No stop was sent", model.chatWorkerStops.value.isEmpty())
  }

  @Test
  fun stopWithOnlyWorkersRunningAsksWhichWorkerInsteadOfAbortingTheChat() {
    val model = showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val key = model.chatSessionKey.value
    val worker = runningWorker(key)
    publishSessionRows(model, ChatSessionEntry(key, 2, label = "Current thread"), worker)
    assertComposerControlsVisible(primaryAction = "Stop")
    endFixtureRun()
    val stopWorker = nativeString("Stop a worker")
    composeRule.onNodeWithContentDescription(nativeString("Start Talk")).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(stopWorker).assertIsDisplayed().assertHasClickAction()
    composerEditor().performTextReplacement("Steer it")
    composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(stopWorker).assertDoesNotExist()
    composerEditor().performTextReplacement("")

    composeRule.onNodeWithContentDescription(stopWorker).performClick()
    composeRule.onNodeWithTag("chat-workers-list").assertIsDisplayed()
    composeRule.onNodeWithText("Investigating the layout").performClick()
    composeRule.onNodeWithTag("chat-worker-detail").assertIsDisplayed()
    backFromSheet()
    backFromSheet()

    publishSessionRows(model, ChatSessionEntry(key, 3, label = "Current thread"), worker.copy(hasActiveRun = false, activeRunIds = emptyList(), status = "done", endedAt = System.currentTimeMillis()))
    composeRule.onNodeWithContentDescription(stopWorker).assertDoesNotExist()
    assertComposerControlsVisible(primaryAction = "Start Talk")
  }

  @Test
  fun progressPillOpensItsPlanInASheetWithoutMovingTheComposer() {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val viewModel = showChat(viewportHeight = { 640.dp })
    showProgressCard(viewModel, listOf("Inspect the Android layout", "Implement the attached panel", "Verify the result"))
    composeRule.onNodeWithContentDescription(nativeString("Paused")).assertDoesNotExist()

    val pill = composeRule.onNodeWithTag("chat-progress-pill")
    val composer = composeRule.onNodeWithTag("chat-composer-surface")
    val editor = composerEditor()
    composeRule.onNodeWithTag("chat-progress-card").assertDoesNotExist()
    val pillBefore = pill.assertIsDisplayed().assertHasClickAction().getUnclippedBoundsInRoot()
    val composerBefore = composer.getUnclippedBoundsInRoot()
    val editorBefore = editor.getUnclippedBoundsInRoot()
    assertTrue("The strip sits above the composer without touching it: $pillBefore $composerBefore", pillBefore.bottom <= composerBefore.top)
    assertTrue("The pill keeps a full touch target", pillBefore.bottom - pillBefore.top >= 48.dp)
    pill.assert(hasText("Step 1 of 3")).assert(hasContentDescription("Step 1 of 3 · 0 complete"))
    composeRule.onNodeWithContentDescription(nativeString("Expand progress card")).performClick()

    composeRule.onNodeWithTag("chat-progress-card").assertIsDisplayed().assert(hasAnyAncestor(isDialog()))
    // The fixture Gateway offers no refresh, so the sheet must not show a button that cannot work.
    composeRule.onNodeWithText(nativeString("Refresh")).assertDoesNotExist()
    assertEquals("Expanding progress must not move the pill", pillBefore.top.value, pill.getUnclippedBoundsInRoot().top.value, 0.5f)
    assertEquals("Expanding progress must not move the composer", composerBefore, composer.getUnclippedBoundsInRoot())
    assertEquals("Expanding progress must not move the editor", editorBefore, editor.getUnclippedBoundsInRoot())
    composeRule.onNodeWithText("Verify the result").assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Paused")).assertDoesNotExist()
    assertComposerControlsVisible()

    val savedCard = viewModel.chatProgressCard.value
    composeRule.runOnIdle {
      controller.handleGatewayEvent(
        "agent",
        """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
      )
    }
    assertComposerControlsVisible(primaryAction = "Start Talk")
    composeRule.onNodeWithContentDescription(nativeString("Paused")).assertIsDisplayed()
    composeRule.onNodeWithText(nativeString("Close")).performClick()
    composeRule.waitUntil { composeRule.onAllNodesWithTag("chat-progress-card").fetchSemanticsNodes().isEmpty() }
    composeRule.onNodeWithContentDescription(nativeString("Paused")).assertIsDisplayed()
    assertEquals(savedCard, viewModel.chatProgressCard.value)

    withChatSendRequests(responseGate = CompletableDeferred()) { requests ->
      composerEditor().performTextReplacement("Start another task")
      composeRule.onNodeWithContentDescription(nativeString("Send")).performClick()
      composeRule.waitUntil {
        composeRule.runOnIdle { requests.isNotEmpty() && viewModel.pendingRunCount.value > 0 }
      }
      composeRule.onNodeWithContentDescription(nativeString("Paused")).assertDoesNotExist()
      assertEquals(savedCard, viewModel.chatProgressCard.value)
      val runId =
        requests
          .single()
          .getValue("idempotencyKey")
          .jsonPrimitive
          .content
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${controller.sessionKey.value}","runId":"$runId","seq":1,"stream":"lifecycle","data":{"phase":"start"}}""",
        )
      }
      composeRule.onNodeWithContentDescription(nativeString("Paused")).assertDoesNotExist()
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${controller.sessionKey.value}","runId":"$runId","seq":2,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      composeRule.onNodeWithContentDescription(nativeString("Paused")).assertIsDisplayed()
      assertEquals(savedCard, viewModel.chatProgressCard.value)
    }
  }

  @Test
  fun progressCardRendersProgressMarkupAsANativeBar() {
    val viewModel = showChat(viewportHeight = { 440.dp })
    showProgressCard(
      viewModel = viewModel,
      steps = emptyList(),
      markdown =
        """
        [Test is running][status]

        <progress aria-label="Test progress" value="2" max="5"></progress>
        40%

        [status]: https://example.com/status
        """.trimIndent(),
    )

    composeRule.onNodeWithContentDescription(nativeString("Expand progress card")).performClick()

    val progress =
      composeRule
        .onNode(hasAnyAncestor(hasTestTag("chat-progress-card")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .config[SemanticsProperties.ProgressBarRangeInfo]
    assertEquals(0.4f, progress.current, 0.001f)
    val statusText =
      composeRule
        .onNodeWithText("Test is running")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .config[SemanticsProperties.Text]
        .single()
    val statusLink = statusText.getLinkAnnotations(0, statusText.length).single().item as LinkAnnotation.Url
    assertEquals("https://example.com/status", statusLink.url)
    composeRule.onNodeWithText("40%").assertIsDisplayed()
    composeRule
      .onNodeWithText("<progress aria-label=\"Test progress\" value=\"2\" max=\"5\"></progress>")
      .assertDoesNotExist()
  }

  @Test
  fun progressCardKeepsWarningAfterDisclosure() {
    val viewModel = showChat(viewportHeight = { 440.dp })
    showProgressCard(
      viewModel = viewModel,
      steps = emptyList(),
      markdown =
        """
        <progress value='2' max='5'></progress>

        <details>
        <summary>Logs</summary>
        body
        </details>Do not ship: tests are failing on Linux
        """.trimIndent(),
    )
    composeRule.onNodeWithContentDescription(nativeString("Expand progress card"), useUnmergedTree = true).performClick()

    composeRule.onNodeWithText("Do not ship: tests are failing on Linux").assertIsDisplayed()
    composeRule.onNode(hasAnyAncestor(hasTestTag("chat-progress-card")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertIsDisplayed()
  }

  @Test
  fun progressCardRendersAdjacentBarsWithoutLeakingMarkup() {
    val viewModel = showChat(viewportHeight = { 440.dp })
    showProgressCard(
      viewModel = viewModel,
      steps = emptyList(),
      markdown =
        """
        <progress aria-label='First' value='2' max='5'></progress>
        <progress aria-label='Second' value='3' max='5'></progress>
        Both checks are running
        """.trimIndent(),
    )
    composeRule.onNodeWithContentDescription(nativeString("Expand progress card")).performClick()

    composeRule.onNodeWithContentDescription("First").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Second").assertIsDisplayed()
    composeRule.onNodeWithText("Both checks are running").assertIsDisplayed()
    composeRule.onNodeWithText("<progress", substring = true).assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun progressPillStaysAboveTheRecorderWhileRecordingVoiceNote() =
    withVoiceNoteRecording(viewportHeight = { 640.dp }, fontScale = { 2f }) {
      captureComposerProof("voice-controls-320-2.0")
      assertCompactComposerCircle(composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")))
      assertCompactComposerCircle(composeRule.onNodeWithContentDescription(nativeString("Finish voice note")))
      composeRule.onNodeWithContentDescription(nativeString("Details")).assertDoesNotExist()

      val recorder = composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")).getUnclippedBoundsInRoot()
      val pill = composeRule.onNodeWithTag("chat-progress-pill").assertIsDisplayed().getUnclippedBoundsInRoot()
      assertTrue("Progress stays reachable above the recorder: $pill $recorder", pill.bottom <= recorder.top)
    }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  fun compactRecorderKeepsProgressAndAttachmentsReachableThroughDetails() {
    val height = mutableStateOf(232.dp)
    val fontScale = mutableStateOf(1f)
    withVoiceNoteRecording(
      viewportHeight = { height.value },
      fontScale = { fontScale.value },
      prepare = { model ->
        val owner = model.captureChatShareOwner()
        composeRule.runOnIdle {
          model.chatComposerState.addAttachments(owner, listOf(PendingAttachment(id = "note", fileName = "note.txt", mimeType = "text/plain", base64 = "SGVsbG8=")))
        }
      },
    ) {
      for (scale in listOf(1f, 2f)) {
        for (paneHeight in listOf(232.dp, 256.dp, 284.dp)) {
          composeRule.runOnIdle {
            fontScale.value = scale
            height.value = paneHeight
          }
          composeRule.waitForIdle()
          val pane = "320x${paneHeight.value.toInt()}dp at ${scale}x"
          composeRule.onNodeWithTag("chat-progress-pill").assertDoesNotExist()
          composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).assertDoesNotExist()
          val viewport = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
          val controls =
            listOf("Details", "Cancel voice note", "Finish voice note").map { label ->
              composeRule
                .onNodeWithContentDescription(nativeString(label))
                .assertIsDisplayed()
                .assertHasClickAction()
                .getUnclippedBoundsInRoot()
            }
          for (bounds in controls) {
            assertEquals("$pane keeps full-width recorder targets", 48f, (bounds.right - bounds.left).value, 0.5f)
            assertEquals("$pane keeps full-height recorder targets", 48f, (bounds.bottom - bounds.top).value, 0.5f)
            assertTrue(
              "$pane keeps recorder controls inside $viewport: $bounds",
              bounds.left >= viewport.left && bounds.right <= viewport.right && bounds.top >= viewport.top && bounds.bottom <= viewport.bottom,
            )
          }
          val elapsed =
            composeRule
              .onNode(hasText(":", substring = true) and hasAnySibling(hasContentDescription(nativeString("Cancel voice note"))))
              .assertIsDisplayed()
              .getUnclippedBoundsInRoot()
          for ((left, right) in listOf(controls[0], elapsed, controls[1], controls[2]).zipWithNext()) {
            assertTrue("$pane must not overlap recorder content: $left $right", left.right <= right.left)
          }

          composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
          composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasTestTag("chat-progress-pill")))
            .performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, 10_000f)) }
          composeRule.onNodeWithTag("chat-progress-pill").performScrollTo().assertIsDisplayed()
          composeRule.onNodeWithContentDescription(nativeString("Remove attachment")).performScrollTo().assertIsDisplayed()
          composeRule.onNodeWithContentDescription(nativeString("Close")).performClick()
          composeRule.onNodeWithContentDescription(nativeString("Finish voice note")).assertIsDisplayed()
        }
      }
    }
  }

  /** Records a voice note beside a progress card, runs [assertions] while it is active, then cancels it. */
  private fun withVoiceNoteRecording(
    viewportHeight: () -> Dp,
    fontScale: () -> Float,
    prepare: (MainViewModel) -> Unit = {},
    assertions: () -> Unit,
  ) {
    val permission = Manifest.permission.RECORD_AUDIO
    val permissionWasGranted = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    shadowOf(app).grantPermissions(permission)
    val lifecycleOwner =
      object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
      }
    try {
      prefs.gatewayRegistry.upsert(
        GatewayRegistryEntry(
          stableId = AndroidScreenshotFixture.gatewayId,
          kind = GatewayRegistryEntryKind.MANUAL,
          name = "Test gateway",
        ),
      )
      prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
      val viewModel = showChat(viewportWidth = 320.dp, viewportHeight = viewportHeight, fontScale = fontScale)
      composeRule.runOnIdle {
        viewModel.attachRuntimeUi(lifecycleOwner, app.permissionRequester)
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${AndroidScreenshotFixture.mainSessionKey}","runId":"android-screenshot-active-run","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
      }
      showProgressCard(viewModel, listOf("Keep voice-note progress independent"))
      prepare(viewModel)
      composeRule
        .onNode(
          SemanticsMatcher("voice-note long press") { node ->
            node.config.getOrNull(SemanticsActions.OnLongClick)?.label == nativeString("Voice options")
          },
        ).performSemanticsAction(SemanticsActions.OnLongClick) { action -> action() }
      composeRule.onNodeWithText(nativeString("Dictation")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Start Talk")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Record voice note")).performClick()
      composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")).assertIsDisplayed()
      assertions()
      composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")).performTouchInput {
        click(Offset(width / 2f, 2f))
      }
      composeRule.onNodeWithContentDescription(nativeString("Cancel voice note")).assertDoesNotExist()
      composerEditor().assertIsDisplayed()
    } finally {
      if (!permissionWasGranted) shadowOf(app).denyPermissions(permission)
    }
  }

  @Test
  fun pendingPermissionsKeepTheirExplanationVisibleAndDisableModeChanges() {
    showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp })
    updatePermissions("guarded", pending = false)
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    val permissions = composeRule.onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog()))
    permissions.assertIsEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Guarded")))

    updatePermissions("read-only", pending = true)
    permissions.assertIsEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Applying permissions…"))).performClick()
    composeRule.onNodeWithContentDescription(nativeString("Back")).assert(hasAnyAncestor(isDialog()))
    composeRule.onNode(hasText(nativeString("Read only")) and hasClickAction()).assertIsSelected().assertIsNotEnabled()
    composeRule.onNodeWithText(nativeString("Applying permissions…"), useUnmergedTree = true).assertIsDisplayed()

    updatePermissions("read-only", pending = false)
    composeRule.onNode(hasText(nativeString("Read only")) and hasClickAction()).assertIsSelected().assertIsEnabled()
    composeRule.onNodeWithText(nativeString("Applying permissions…"), useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nativeString("Back")).performClick()
    assertAttachmentsThenDismiss()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    permissions.assertIsEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, nativeString("Read only")))
  }

  @Test
  fun fullPermissionsRequireAdminEvenWhenOtherModesAreSelectable() {
    showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp })
    updatePermissions("guarded", pending = false)
    composeRule.runOnIdle {
      @Suppress("UNCHECKED_CAST")
      val scopes =
        NodeRuntime::class.java
          .getDeclaredField("_operatorScopes")
          .apply { isAccessible = true }
          .get(runtime) as MutableStateFlow<List<String>>
      scopes.value = listOf("operator.read", "operator.write")
    }
    openPermissionPicker()
    composeRule.onNode(hasText(nativeString("Guarded")) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).assertIsEnabled().assertIsSelected()
    composeRule
      .onNode(hasText(nativeString("Full access")) and hasClickAction())
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsNotEnabled()
    composeRule.onNodeWithText(nativeString("You don’t have permission to turn on Full access."), useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun olderGatewayKeepsModelSelectionButExplainsUnavailablePermissions() {
    showChat(viewportWidth = 320.dp, viewportHeight = { 640.dp })
    openComposer()
    updatePermissions("guarded", pending = false)
    composeRule.runOnIdle {
      ChatController::class.java
        .getDeclaredField("gatewayAdvertisesCapability")
        .apply { isAccessible = true }
        .set(controller, { _: String -> false })
      NodeRuntime::class.java
        .getDeclaredMethod("replaceGatewayCapabilities", Set::class.java, PersonalSessionPinAccess.Verified::class.java)
        .apply { isAccessible = true }
        .invoke(runtime, emptySet<String>(), null)
    }
    openPermissionPicker()
    composeRule.onNodeWithText(nativeString("Update the Gateway to change session permissions.")).assertIsDisplayed()
    composeRule.onNode(hasText(nativeString("Guarded")) and hasClickAction()).performScrollTo().assertIsNotEnabled()
    composeRule.onNodeWithContentDescription(nativeString("Back")).assertIsDisplayed().performClick()
    composeRule.onNodeWithContentDescription(nativeString("Model")).assertIsEnabled().performClick()
    composeRule.onNode(hasText(nativeString("Default model")) and hasClickAction()).performScrollTo().assertIsEnabled()
  }

  private fun updatePermissions(
    mode: String?,
    pending: Boolean,
  ) {
    composeRule.runOnIdle {
      val sessionKey = controller.sessionKey.value
      val sessionId =
        controller.sessions.value
          .firstOrNull { it.key == sessionKey }
          ?.sessionId ?: "permission-layout-session"
      controller.handleGatewayEvent(
        "sessions.changed",
        """{"reason":"patch","session":{"key":"$sessionKey","sessionId":"$sessionId","agentId":"main","permissionMode":${mode?.let { "\"$it\"" } ?: "null"},"permissionModePending":$pending}}""",
      )
    }
  }

  private fun showProgressCard(
    viewModel: MainViewModel,
    steps: List<String>,
    markdown: String? = null,
    current: Int = 0,
  ) {
    val response =
      buildJsonObject {
        put(
          "card",
          buildJsonObject {
            put("sessionKey", JsonPrimitive(controller.sessionKey.value))
            put("revision", JsonPrimitive(1))
            put("updatedAt", JsonPrimitive(System.currentTimeMillis()))
            markdown?.let { put("markdown", JsonPrimitive(it)) }
            put(
              "steps",
              buildJsonArray {
                steps.forEachIndexed { index, step ->
                  add(
                    buildJsonObject {
                      put("step", JsonPrimitive(step))
                      put(
                        "status",
                        JsonPrimitive(
                          if (index == current) {
                            "in_progress"
                          } else if (index < current) {
                            "completed"
                          } else {
                            "pending"
                          },
                        ),
                      )
                    },
                  )
                }
              },
            )
          },
        )
      }.toString()
    val leaseField = ChatController::class.java.getDeclaredField("captureRequestLease").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val captureLease = leaseField.get(controller) as (ChatCacheScope?) -> GatewaySession.RequestLease?
    val progressLease: (ChatCacheScope?) -> GatewaySession.RequestLease? = { gatewayScope ->
      captureLease(gatewayScope)?.let { lease ->
        GatewaySession.RequestLease(
          endpointStableId = lease.endpointStableId,
          isCurrentImpl = lease::isCurrent,
          commitIfCurrentImpl = lease::commitIfCurrent,
        ) { method, params, timeoutMs, withEnqueue ->
          if (method == "progressCard.get") {
            withEnqueue {}
            response
          } else {
            lease.request(method, params, timeoutMs, withEnqueue)
          }
        }
      }
    }
    composeRule.runOnIdle {
      leaseField.set(controller, progressLease)
      controller.handleGatewayEvent(
        "progressCard.changed",
        """{"sessionKey":"${controller.sessionKey.value}","revision":1}""",
      )
    }
    // The UI's ViewModel bridge publishes after the controller's IO result.
    val progressCardRefresh =
      object : IdlingResource {
        override val isIdleNow: Boolean
          get() =
            viewModel.chatProgressCard.value?.let { card ->
              card.revision == 1 && card.markdown == markdown && card.steps.map { it.step } == steps
            } == true

        override fun getDiagnosticMessageIfBusy(): String = "Rendered progress card=${viewModel.chatProgressCard.value} expected steps=$steps markdown=$markdown"
      }
    composeRule.registerIdlingResource(progressCardRefresh)
    try {
      composeRule.waitForIdle()
    } finally {
      composeRule.unregisterIdlingResource(progressCardRefresh)
    }
    assertEquals(
      "The rendered progress card must publish all fixture steps",
      steps,
      viewModel.chatProgressCard.value
        ?.steps
        ?.map { it.step },
    )
  }

  private fun assertPhysicalEnterDuringActiveRun(
    talkActive: Boolean,
    expectedSends: Int,
  ) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(
        stableId = AndroidScreenshotFixture.gatewayId,
        kind = GatewayRegistryEntryKind.MANUAL,
        name = "Test gateway",
      ),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val viewModel = showChat(talkActive = talkActive)
    val owner = viewModel.captureChatShareOwner()
    assertTrue("The fixture must have an active run", controller.pendingRunCount.value > 0)
    assertTrue("The composer must have a routable controller owner", controller.isCurrentComposerOwner(owner))
    withChatSendRequests { sent ->
      val draft = "Physical follow-up"
      val editor = composerEditor()
      editor.performClick()
      editor.performTextReplacement(draft)
      assertComposerControlsVisible(talkActive = talkActive, primaryAction = if (talkActive) "Stop" else "Send")
      if (!talkActive) composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled()
      composeRule.runOnIdle {
        val root = WindowInspector.getGlobalWindowViews().single { it.hasFocus() }
        assertTrue("The focused editor must consume Enter down", root.dispatchKeyEventPreIme(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertTrue("The focused editor must consume Enter up", root.dispatchKeyEventPreIme(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
      }
      composeRule.waitUntil(timeoutMillis = 5_000) {
        composeRule.runOnIdle { owner !in viewModel.chatComposerState.sendStates.value }
      }
      assertEquals(List(expectedSends) { JsonPrimitive(draft) }, sent.map { it["message"] })
      assertEquals("Only an accepted send confirms", List(expectedSends) { HapticFeedbackType.Confirm }, haptics.performed)
      editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(if (expectedSends == 0) draft else "")))
    }
  }

  @Test
  fun sendAcceptedAfterPendingSettingsConfirmsOnce() = assertSendWaitingOnSettings(settingsAccepted = true)

  @Test
  fun sendRejectedByFailedSettingsAfterItStartedStaysSilent() = assertSendWaitingOnSettings(settingsAccepted = false)

  private fun assertSendWaitingOnSettings(settingsAccepted: Boolean) {
    val viewModel = showRoutableChat()
    val owner = viewModel.captureChatShareOwner()
    val draft = "Follow the pending settings"
    withChatSendRequests { sent ->
      withSessionPatchRequests(
        response = { payload ->
          check(settingsAccepted) { "Synthetic settings failure" }
          buildJsonObject { put("entry", payload) }.toString()
        },
      ) { requests, release ->
        composeRule.runOnIdle { controller.setSessionModel(controller.sessionKey.value, "openai/gpt-5.2") }
        composeRule.waitUntil { requests.isNotEmpty() }
        val editor = composerEditor()
        editor.performTextReplacement(draft)
        composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled().performClick()
        composeRule.runOnIdle {
          assertTrue("The send must have started", owner in viewModel.chatComposerState.sendStates.value)
          assertTrue("A started send is not accepted yet", haptics.performed.isEmpty())
        }
        release.complete(Unit)
        awaitSendAdmission(viewModel, owner)
        assertEquals(if (settingsAccepted) listOf(HapticFeedbackType.Confirm) else emptyList<HapticFeedbackType>(), haptics.performed)
        assertEquals(if (settingsAccepted) 1 else 0, sent.size)
        editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(if (settingsAccepted) "" else draft)))
      }
    }
  }

  @Test
  fun sendRejectedByTheOutboxAfterItStartedStaysSilent() {
    val viewModel = showRoutableChat()
    val owner = viewModel.captureChatShareOwner()
    val store = ReflectionHelpers.getField<ChatCommandOutbox>(controller, "commandOutbox")
    val writes = AtomicInteger()
    val failing =
      object : ChatCommandOutbox by store {
        override suspend fun enqueue(
          gatewayId: String,
          sessionKey: String,
          text: String,
          thinkingLevel: String,
          nowMs: Long,
          attachments: List<OutboxAttachmentPayload>,
          gatedEpoch: Long?,
          ownerAgentId: String,
          idempotencyKey: String?,
        ): ChatOutboxEnqueueResult {
          writes.incrementAndGet()
          error("Synthetic outbox failure")
        }
      }
    try {
      ReflectionHelpers.setField(controller, "commandOutbox", failing)
      withChatSendRequests { sent ->
        val editor = composerEditor()
        editor.performTextReplacement("Keep this draft")
        composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled().performClick()
        awaitSendAdmission(viewModel, owner)
        assertEquals("The send must have reached the outbox", 1, writes.get())
        assertTrue(sent.isEmpty())
        assertTrue("A rejected send must stay silent", haptics.performed.isEmpty())
        editor.assertTextEquals("Keep this draft")
      }
    } finally {
      ReflectionHelpers.setField(controller, "commandOutbox", store)
    }
  }

  private fun showRoutableChat(): MainViewModel {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    return showChat(viewportHeight = { 640.dp })
  }

  private fun awaitSendAdmission(
    viewModel: MainViewModel,
    owner: ChatComposerOwner,
  ) {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.runOnIdle { owner !in viewModel.chatComposerState.sendStates.value }
    }
    composeRule.waitForIdle()
  }

  private fun withDeferredPickerAttachment(
    caption: String,
    assertions: (MainViewModel, PendingAttachment, CompletableDeferred<List<PendingAttachment>>) -> Unit,
  ) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(
        stableId = AndroidScreenshotFixture.gatewayId,
        kind = GatewayRegistryEntryKind.MANUAL,
        name = "Test gateway",
      ),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportHeight = { 640.dp })
    val owner = model.captureChatShareOwner()
    val attachment =
      PendingAttachment(
        id = "picked-note",
        fileName = "picked-note.md",
        mimeType = "text/markdown",
        base64 = Base64.getEncoder().encodeToString("# Picked note".toByteArray()),
      )
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<List<PendingAttachment>>()
    composerEditor().performTextReplacement(caption)
    composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsEnabled()
    try {
      composeRule.runOnIdle {
        val authorization = requireNotNull(model.chatComposerState.beginMediaAcquisition(owner))
        model.importChatComposerAttachments(owner, authorization, model.mainSessionKey.value) {
          entered.complete(Unit)
          LoadedChatAttachments(release.await())
        }
      }
      composeRule.waitUntil { entered.isCompleted }
      assertions(model, attachment, release)
    } finally {
      release.complete(emptyList())
    }
  }

  private fun assertDraftKeepsDisabledSendWhileAdmissionIsPending(
    text: String = "",
    attachment: PendingAttachment? = null,
  ) {
    val viewModel = showChat(viewportHeight = { 440.dp })
    val owner = viewModel.captureChatShareOwner()
    composeRule.runOnIdle {
      assertTrue("The prior run must remain active", controller.pendingRunCount.value > 0)
      viewModel.chatComposerState.addAttachments(owner, listOfNotNull(attachment))
    }
    val editor = composerEditor()
    if (text.isNotEmpty()) editor.performTextReplacement(text)
    composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsEnabled()

    val admissionId = composeRule.runOnIdle { requireNotNull(viewModel.chatComposerState.tryBeginTrackedSend(owner)) }
    try {
      composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsNotEnabled()
      composeRule.onNodeWithText(nativeString("Queuing message…")).assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Start Talk").assertDoesNotExist()
    } finally {
      composeRule.runOnIdle { viewModel.chatComposerState.finishTrackedSend(admissionId) }
    }

    composeRule.onNodeWithContentDescription("Send").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithText(nativeString("Queuing message…")).assertDoesNotExist()
    if (text.isNotEmpty()) editor.assertTextEquals(text)
    attachment?.let { composeRule.onNodeWithText(it.fileName).assertIsDisplayed() }
  }

  @Test
  fun connectedEmptyChatDoesNotClaimGatewayOfflineWhileHealthIsPending() =
    withConnectedUnreadyEmptyChat(rejectHealth = false) { _, _, _ ->
      composeRule.onNodeWithText(nativeString("Gateway offline")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Chat not ready")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Use Refresh chat to check Gateway health.")).assertIsDisplayed()
    }

  @Test
  fun connectedEmptyChatDoesNotClaimGatewayOfflineAfterHealthFails() =
    withConnectedUnreadyEmptyChat(rejectHealth = true) { _, _, _ ->
      composeRule.onNodeWithText(nativeString("Gateway offline")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Chat not ready")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Use Refresh chat to check Gateway health.")).assertIsDisplayed()
    }

  @Test
  fun connectedChatWithFailedHealthQueuesAndSendsAfterRecovery() =
    withConnectedUnreadyEmptyChat(rejectHealth = true) { model, sent, recover ->
      val owner = model.captureChatShareOwner()
      val message = "Readiness recovery control"
      val editor = composerEditor()
      editor.performTextReplacement(message)
      assertTrue(haptics.performed.isEmpty())
      composeRule.onNodeWithContentDescription(nativeString("Send")).assertIsEnabled().performClick()
      composeRule.waitUntil {
        composeRule.runOnIdle {
          owner !in model.chatComposerState.sendStates.value &&
            model.chatOutboxItems.value
              .singleOrNull()
              ?.status == ChatOutboxStatus.Queued
        }
      }
      assertEquals(listOf(HapticFeedbackType.Confirm), haptics.performed)
      assertTrue(sent.isEmpty())
      editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
      assertTrue(model.gatewayConnectionDisplay.value.isConnected)
      assertFalse(model.chatHealthOk.value)
      recover()
      composeRule.waitUntil {
        composeRule.runOnIdle { model.chatHealthOk.value && sent.isNotEmpty() }
      }
      assertEquals(listOf(JsonPrimitive(message)), sent.map { it["message"] })
      assertTrue(model.gatewayConnectionDisplay.value.isConnected)
    }

  @Test
  fun emptyChatLabelsFollowHealthRecoveryAndActualDisconnect() =
    withConnectedUnreadyEmptyChat(rejectHealth = false) { model, _, recover ->
      recover()
      composeRule.waitUntil {
        composeRule.runOnIdle {
          model.gatewayConnectionDisplay.value.isConnected && model.chatHealthOk.value &&
            !model.chatHistoryLoading.value && model.chatMessages.value.isEmpty()
        }
      }
      composeRule.onNodeWithText(nativeString("Ready when you are")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Start with a prompt, or use voice.")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Gateway offline")).assertDoesNotExist()
      composeRule.onNodeWithText(nativeString("Chat not ready")).assertDoesNotExist()
      composeRule.runOnUiThread { model.disconnect() }
      composeRule.waitUntil {
        composeRule.runOnIdle {
          !model.gatewayConnectionDisplay.value.isConnected && !model.isConnected.value &&
            !model.chatHealthOk.value && model.chatMessages.value.isEmpty()
        }
      }
      composeRule
        .onNode(
          hasText(nativeString("Gateway offline")) and
            hasAnySibling(hasText(nativeString("Use the recovery options below to reconnect."))),
        ).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Use the recovery options below to reconnect.")).assertIsDisplayed()
      composeRule.onNodeWithText(nativeString("Chat not ready")).assertDoesNotExist()
    }

  private fun withConnectedUnreadyEmptyChat(
    rejectHealth: Boolean,
    assertions: (MainViewModel, ConcurrentLinkedQueue<JsonObject>, () -> Unit) -> Unit,
  ) {
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(
        stableId = AndroidScreenshotFixture.gatewayId,
        kind = GatewayRegistryEntryKind.MANUAL,
        name = "Test gateway",
      ),
    )
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportHeight = { 720.dp })
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val leaseField = ChatController::class.java.getDeclaredField("captureRequestLease").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalLease = leaseField.get(controller) as (ChatCacheScope?) -> GatewaySession.RequestLease?
    val healthEntered = CompletableDeferred<Unit>()
    val releaseHealth = CompletableDeferred<Unit>()
    val healthFinished = CompletableDeferred<Unit>()
    val failHealth = AtomicBoolean(rejectHealth)
    val sent = ConcurrentLinkedQueue<JsonObject>()
    val sessionKey = "agent:main:readiness-empty"
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      when (method) {
        "chat.history" -> {
          """{"sessionId":"readiness-empty","messages":[]}"""
        }

        "question.list" -> {
          """{"questions":[]}"""
        }

        "progressCard.get" -> {
          """{"card":null}"""
        }

        "health" -> {
          healthEntered.complete(Unit)
          try {
            releaseHealth.await()
            check(!failHealth.get()) { "Synthetic health failure" }
            originalRequest(gatewayId, method, params)
          } finally {
            healthFinished.complete(Unit)
          }
        }

        "chat.send" -> {
          val payload = Json.parseToJsonElement(requireNotNull(params)).jsonObject
          sent.add(payload)
          buildJsonObject {
            put("runId", payload.getValue("idempotencyKey"))
            put("status", JsonPrimitive("started"))
          }.toString()
        }

        else -> {
          originalRequest(gatewayId, method, params)
        }
      }
    }
    val captureLease: (ChatCacheScope?) -> GatewaySession.RequestLease? = { scope ->
      originalLease(scope)?.let { lease ->
        GatewaySession.RequestLease(
          endpointStableId = lease.endpointStableId,
          isCurrentImpl = lease::isCurrent,
          commitIfCurrentImpl = lease::commitIfCurrent,
        ) { method, params, timeout, withEnqueue ->
          if (method == "health") {
            withEnqueue {}
            request(lease.endpointStableId, method, params)
          } else {
            lease.request(method, params, timeout, withEnqueue)
          }
        }
      }
    }
    try {
      requestField.set(controller, request)
      leaseField.set(controller, captureLease)
      if (rejectHealth) releaseHealth.complete(Unit)
      composeRule.runOnUiThread { controller.load(sessionKey, ownerAgentId = "main") }
      composeRule.waitUntil {
        composeRule.runOnIdle {
          healthEntered.isCompleted && (!rejectHealth || healthFinished.isCompleted) &&
            model.gatewayConnectionDisplay.value.isConnected && model.isConnected.value &&
            model.chatSessionKey.value == sessionKey && !model.chatHistoryLoading.value &&
            model.chatMessages.value.isEmpty() && !model.chatHealthOk.value &&
            model.pendingRunCount.value == 0 && model.chatOutboxItems.value.isEmpty()
        }
      }
      assertEquals(!rejectHealth, !healthFinished.isCompleted)
      assertTrue(controller.isCurrentComposerOwner(model.captureChatShareOwner()))
      println("CHAT_READINESS connected=true historyComplete=true rows=0 health=false healthFinished=${healthFinished.isCompleted}")
      assertions(model, sent) {
        failHealth.set(false)
        releaseHealth.complete(Unit)
        composeRule.runOnUiThread { controller.refresh() }
      }
    } finally {
      releaseHealth.complete(Unit)
      leaseField.set(controller, originalLease)
      requestField.set(controller, originalRequest)
    }
  }

  private fun withReaderHistory(
    assistantCount: Int,
    assistantText: (Int) -> String = { "Reader answer ${it + 1}" },
    viewportHeight: () -> Dp = { 640.dp },
    viewportWidth: Dp = 360.dp,
    fontScale: () -> Float = { 1f },
    onOpenSidebar: () -> Unit = {},
    useChatShell: Boolean = false,
    displayFeatures: (() -> List<DisplayFeature>)? = null,
    additionalAssistantMessages: () -> List<String> = { emptyList() },
    onRequest: (String) -> Unit = {},
    historyReply: suspend (JsonObject) -> JsonObject = { it },
    userText: String = "Reader prompt",
    inFlightRunId: String? = null,
    onOpenLinkedChat: ((ChatOrigin, ChatDestination) -> Unit)? = null,
    assertions: (MainViewModel) -> Unit,
  ) {
    val sessionKey = "agent:main:reader-history"
    val texts = listOf(userText) + List(assistantCount, assistantText)

    fun history() =
      buildJsonObject {
        put("sessionId", JsonPrimitive("reader-history"))
        inFlightRunId?.let { runId -> put("inFlightRun", buildJsonObject { put("runId", JsonPrimitive(runId)) }) }
        put(
          "messages",
          buildJsonArray {
            (texts + additionalAssistantMessages()).forEachIndexed { index, text ->
              add(
                buildJsonObject {
                  put("role", JsonPrimitive(if (index == 0) "user" else "assistant"))
                  put("content", JsonPrimitive(text))
                },
              )
            }
          },
        )
      }
    val requestField = ChatController::class.java.getDeclaredField("requestGatewayForGateway").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    val originalRequest = requestField.get(controller) as suspend (String, String, String?) -> String
    val request: suspend (String, String, String?) -> String = { gatewayId, method, params ->
      onRequest(method)
      when (method) {
        "chat.history" -> historyReply(history()).toString()
        "question.list" -> """{"questions":[]}"""
        "progressCard.get" -> """{"card":null}"""
        else -> originalRequest(gatewayId, method, params)
      }
    }
    try {
      requestField.set(controller, request)
      // A new selection fences the constructor's earlier screenshot-history load.
      composeRule.runOnUiThread { controller.load(sessionKey, ownerAgentId = "main") }
      val model =
        showChat(
          viewportWidth = viewportWidth,
          viewportHeight = viewportHeight,
          fontScale = fontScale,
          expectedMessageCount = texts.size,
          onOpenSidebar = onOpenSidebar,
          useChatShell = useChatShell,
          displayFeatures = displayFeatures,
          onOpenLinkedChat = onOpenLinkedChat,
        )
      composeRule.waitUntil(timeoutMillis = 5_000) {
        composeRule.runOnIdle {
          val runReady =
            if (inFlightRunId == null) {
              model.pendingRunCount.value == 0
            } else {
              model.pendingRunCount.value == 1 && model.chatSelectedActiveRunPresentation.value.runId == inFlightRunId
            }
          model.chatSessionKey.value == sessionKey &&
            !model.chatHistoryLoading.value && model.chatHealthOk.value &&
            model.chatMessages.value.map { message -> message.content.mapNotNull { it.text }.joinToString("\n") } == texts &&
            runReady && model.chatStreamingAssistant.value?.text == null &&
            model.chatPendingToolCalls.value.isEmpty() &&
            model.chatOutboxItems.value.isEmpty() && model.chatProgressCard.value == null &&
            questionsForSession(model.chatQuestions.value, sessionKey, model.mainSessionKey.value, "main").isEmpty()
        }
      }
      composeRule.waitForIdle()
      assertions(model)
    } finally {
      requestField.set(controller, originalRequest)
    }
  }

  @Test
  fun heldRenamesStayOutsideHistoryAndEachActionUsesItsOwnCommand() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(stableId = AndroidScreenshotFixture.gatewayId, kind = GatewayRegistryEntryKind.MANUAL, name = "Test gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val model = showChat(viewportHeight = { 720.dp })
    val store = ReflectionHelpers.getField<ChatCommandOutbox>(controller, "commandOutbox")
    val gateway = AndroidScreenshotFixture.gatewayId
    val items =
      runBlocking(Dispatchers.IO) {
        for ((title, reason) in listOf("Summer" to OUTBOX_RENAME_CHANGED_ERROR, "Winter" to OUTBOX_RENAME_UNVERIFIED_ERROR)) {
          val queued = store.enqueue(gateway, model.chatSessionKey.value, "/name $title", "low", System.currentTimeMillis(), ownerAgentId = "main", idempotencyKey = title) as ChatOutboxEnqueueResult.Queued
          assertEquals(1, store.updateStatusIfAttempt(queued.item.id, queued.item.attemptVersion, ChatOutboxStatus.Failed, 0, reason))
        }
        store.load(gateway)
      }
    composeRule.runOnIdle {
      controllerFlow<Boolean>("_healthOk").value = false
      controllerFlow<List<ChatOutboxItem>>("_outboxItems").value = items
    }
    val inHistory = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
    for (title in listOf("Summer", "Winter")) {
      composeRule.onNode(hasText(title, substring = true) and inHistory).assertDoesNotExist()
      composeRule.onNodeWithText(title, substring = true).performScrollTo().assertIsDisplayed()
    }
    composeRule.onAllNodesWithText("Retry")[1].performScrollTo().performClick()
    composeRule.waitUntil { composeRule.runOnIdle { model.chatOutboxItems.value.any { it.id == "Winter" && it.status == ChatOutboxStatus.Queued } } }
    composeRule.onNode(hasText("Delete") and !inHistory).performScrollTo().performClick()
    composeRule.waitUntil { composeRule.runOnIdle { model.chatOutboxItems.value.map { it.id } == listOf("Winter") } }
  }

  @Test
  @Config(qualifiers = "en-rUS-w360dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
  fun deliveryTransitionsKeepRoleGeometryInFullChatScreen() =
    withReaderHistory(
      assistantCount = 1,
      assistantText = { "I will keep the summary concise." },
      userText = "Summarize the release checklist.",
      inFlightRunId = "bubble-proof-run",
      viewportHeight = { 800.dp },
    ) { model ->
      val runId = checkNotNull(model.chatSelectedActiveRunPresentation.value.runId)
      val text = "Include the remaining review items."
      val initialMessages = model.chatMessages.value
      val queued =
        ChatOutboxItem(
          id = "bubble-proof-outbox",
          sessionKey = model.chatSessionKey.value,
          text = text,
          thinkingLevel = "low",
          createdAtMs = 0L,
          status = ChatOutboxStatus.Queued,
          retryCount = 0,
          lastError = null,
          ownerAgentId = "main",
          attachments = listOf(ChatOutboxAttachment("notes", "file", "application/pdf", "checklist.pdf", null, 12L)),
        )
      val geometryFailures = mutableListOf<String>()

      fun verifyGeometry(label: String) {
        val transcriptWidth =
          composeRule
            .onNodeWithTag("chat-viewport")
            .fetchSemanticsNode()
            .boundsInRoot.width - with(composeRule.density) { 32.dp.toPx() }
        val reference = composeRule.onNode(hasContentDescription("You") and hasText("Summarize the release checklist.")).fetchSemanticsNode().boundsInRoot
        val actual =
          composeRule
            .onNode(hasContentDescription("You") and hasText(text))
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        val assistant = composeRule.onNode(hasContentDescription("OpenClaw") and hasText("I will keep the summary concise.")).fetchSemanticsNode().boundsInRoot
        // Confirmed attachments have their own wider envelope; the 84% budget belongs to text.
        val textSurface = checkNotNull(composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().parent)
        assertTrue("Measure the visible text surface, not the merged message host", SemanticsProperties.Shape in textSurface.config)
        val textBounds = textSurface.boundsInRoot
        if (textBounds.width > transcriptWidth * 0.84f + 1f || kotlin.math.abs(reference.right - textBounds.right) > 1f) {
          geometryFailures += "$label: user text surface exceeds text budget or differs from confirmed trailing edge: $textBounds vs $reference"
        }
        if (actual.width > transcriptWidth + 1f || kotlin.math.abs(reference.right - actual.right) > 1f) {
          geometryFailures += "$label: user message exceeds transcript width or differs from confirmed trailing edge: $actual vs $reference"
        }
        if (model.chatSelectedActiveRunPresentation.value.count > 0 && model.chatStreamingAssistant.value?.text == null) {
          val typing =
            composeRule
              .onNode(hasContentDescription("OpenClaw") and hasAnyDescendant(hasContentDescription("Working")))
              .assertIsDisplayed()
              .fetchSemanticsNode()
              .boundsInRoot
          if (typing.width > transcriptWidth + 1f || kotlin.math.abs(assistant.left - typing.left) > 1f) {
            geometryFailures += "$label: typing exceeds assistant width or differs from its leading edge: $typing vs $assistant"
          }
        }
      }

      fun capture(name: String) {
        val directory = System.getenv("OPENCLAW_CHAT_WORK_PROOF_DIR") ?: return
        val folder = File(directory)
        check(folder.isDirectory || folder.mkdirs())
        val image = composeRule.onNodeWithTag("chat-viewport").captureToImage().asAndroidBitmap()
        assertEquals(360, image.width)
        assertEquals(800, image.height)
        File(folder, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      }
      ChatOutboxStatus.entries.forEach { status ->
        composeRule.runOnIdle {
          controllerFlow<List<ChatOutboxItem>>("_outboxItems").value =
            listOf(queued.copy(status = status, lastError = if (status == ChatOutboxStatus.Failed) "Connection interrupted; retry when ready." else null))
        }
        composeRule.onNodeWithText("📎 checklist.pdf", useUnmergedTree = true).assertIsDisplayed()
        if (status == ChatOutboxStatus.Queued) capture("queued-and-working")
        if (status == ChatOutboxStatus.Failed) capture("failed-and-working")
        verifyGeometry(status.name)
        if (status == ChatOutboxStatus.Failed) composeRule.onNodeWithText("Retry").assertIsDisplayed() else composeRule.onNodeWithText("Retry").assertDoesNotExist()
        when (status) {
          ChatOutboxStatus.Queued, ChatOutboxStatus.Failed, ChatOutboxStatus.Stopped -> composeRule.onNodeWithText("Delete").assertIsDisplayed()
          ChatOutboxStatus.Sending, ChatOutboxStatus.Accepted -> composeRule.onNodeWithText("Delete").assertDoesNotExist()
        }
      }
      composeRule.runOnIdle {
        controllerFlow<List<ChatOutboxItem>>("_outboxItems").value = listOf(queued.copy(status = ChatOutboxStatus.Failed, ownerAgentId = null))
      }
      composeRule.onNodeWithText("Messages to recover").assertIsDisplayed()
      composeRule.onNodeWithText("Retry").assertDoesNotExist()
      composeRule.onNodeWithText("Delete").assertIsDisplayed()
      capture("recovery")
      verifyGeometry("recovery")
      composeRule.runOnIdle {
        controllerFlow<List<ChatOutboxItem>>("_outboxItems").value = emptyList()
        controllerFlow<List<ChatMessage>>("_messages").value =
          initialMessages + ChatMessage("bubble-proof-confirmed", "user", listOf(ChatMessageContent(text = text), ChatMessageContent(type = "file", fileName = "checklist.pdf")), null)
        controller.handleGatewayEvent(
          "chat",
          """{"sessionKey":"${model.chatSessionKey.value}","runId":"$runId","seq":1,"state":"delta","message":{"role":"assistant","content":[{"type":"text","text":"Two reviews remain before release."}]}}""",
        )
      }
      composeRule.onNodeWithText("OpenClaw · Live", useUnmergedTree = true).assertIsDisplayed()
      capture("streaming")
      verifyGeometry("streaming")
      composeRule.runOnIdle {
        controller.handleGatewayEvent(
          "agent",
          """{"sessionKey":"${model.chatSessionKey.value}","runId":"$runId","seq":2,"stream":"lifecycle","data":{"phase":"end"}}""",
        )
        controllerFlow<List<ChatMessage>>("_messages").value +=
          ChatMessage("bubble-proof-answer", "assistant", listOf(ChatMessageContent(text = "Two reviews remain before release.")), null)
      }
      composeRule.onNodeWithText("Two reviews remain before release.", useUnmergedTree = true).assertIsDisplayed()
      composeRule
        .onNode(
          SemanticsMatcher("voice options remain available") { node ->
            node.config.getOrNull(SemanticsActions.OnLongClick)?.label == nativeString("Voice options")
          },
        ).assertIsDisplayed()
      capture("confirmed")
      verifyGeometry("confirmed")
      assertTrue(geometryFailures.joinToString("\n"), geometryFailures.isEmpty())
    }

  private fun readerMarkerBounds(
    marker: String,
    speaker: String = "OpenClaw",
  ): DpRect {
    val target =
      composeRule.onNode(
        hasText(marker) and hasAnyAncestor(hasContentDescription(nativeString(speaker))),
        useUnmergedTree = true,
      )
    val layouts = mutableListOf<TextLayoutResult>()
    target.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
    val layout = layouts.single()
    assertEquals("The rendered marker must remain intact", marker, layout.layoutInput.text.text)
    val position = target.fetchSemanticsNode().positionInRoot
    val glyphs = marker.indices.filterNot { marker[it].isWhitespace() }.map { layout.getBoundingBox(it).translate(position) }
    assertTrue(
      "Marker glyphs need finite positive geometry: $glyphs",
      glyphs.isNotEmpty() && glyphs.all { it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite() && it.width > 0 && it.height > 0 },
    )
    return with(composeRule.density) {
      DpRect(glyphs.minOf { it.left }.toDp(), glyphs.minOf { it.top }.toDp(), glyphs.maxOf { it.right }.toDp(), glyphs.maxOf { it.bottom }.toDp())
    }
  }

  private fun scrollToSlashCommand(command: String): SemanticsNodeInteraction {
    composeRule.onNodeWithTag("chat-slash-commands").performScrollToNode(hasText(command))
    return composeRule.onNodeWithText(command).performScrollTo()
  }

  private fun readerTranscript() =
    composeRule.onNode(
      SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and hasAnyAncestor(hasTestTag("chat-viewport")),
    )

  private fun readerHeaderControl(label: String) =
    composeRule.onNode(
      hasContentDescription(nativeString(label)) and hasClickAction() and hasAnyAncestor(hasTestTag("chat-viewport")),
    )

  private fun jumpToLatestControl() = readerHeaderControl("Jump to latest")

  private fun assertJumpFloatsAboveComposer() {
    val node = jumpToLatestControl().assertIsDisplayed().assertIsEnabled().fetchSemanticsNode()
    val composer = composeRule.onNodeWithTag("chat-composer-surface").fetchSemanticsNode().boundsInRoot
    val transcript = readerTranscript().fetchSemanticsNode().boundsInRoot
    with(composeRule.density) {
      assertTrue("Jump keeps a 48dp touch height: ${node.touchBoundsInRoot}", node.touchBoundsInRoot.height.roundToInt() >= 48.dp.roundToPx())
      assertEquals("Jump is centered over the composer", composer.center.x, node.boundsInRoot.center.x, 1.5f)
      assertTrue("Jump overlays the transcript: ${node.boundsInRoot} in $transcript", node.boundsInRoot.top >= transcript.top && node.boundsInRoot.bottom <= transcript.bottom)
      assertTrue("Jump sits directly above the composer: ${node.boundsInRoot} over $composer", composer.top - node.boundsInRoot.bottom in 0f..32.dp.toPx())
    }
  }

  private fun assertReaderHeaderControl(label: String): DpRect {
    val bounds = readerHeaderControl(label).assertIsDisplayed().assertIsEnabled().getUnclippedBoundsInRoot()
    val root = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
    val transcript = readerTranscript().getUnclippedBoundsInRoot()
    val retainsTouchTarget =
      with(composeRule.density) {
        (bounds.right - bounds.left).roundToPx() >= 48.dp.roundToPx() &&
          (bounds.bottom - bounds.top).roundToPx() >= 48.dp.roundToPx()
      }
    assertTrue("The full $label target remains at least 48dp: $bounds", retainsTouchTarget)
    assertTrue(
      "The full $label target stays inside the visible root: $bounds within $root",
      bounds.left >= root.left && bounds.right <= root.right && bounds.top >= root.top && bounds.bottom <= root.bottom,
    )
    assertTrue("The $label target stays outside transcript content: $bounds versus $transcript", bounds.bottom <= transcript.top)
    return bounds
  }

  private fun assertReaderHistoryFits(assistantCount: Int): Dp {
    val messages = listOf("You" to "Reader prompt") + (1..assistantCount).map { index -> "OpenClaw" to "Reader answer $index" }
    val rows =
      messages.map { (role, text) ->
        assertReaderMessageVisible(role, text)
        composeRule.onNode(hasContentDescription(nativeString(role)) and hasText(text)).getUnclippedBoundsInRoot()
      }
    val range = readerTranscript().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
    assertEquals("All loaded rows reach the latest edge", 0f, range.value(), 0f)
    assertEquals("All loaded rows fit without scrolling", 0f, range.maxValue(), 0f)
    composeRule.onNodeWithContentDescription(nativeString("Jump to latest")).assertDoesNotExist()
    return rows.maxOf { it.bottom } - rows.minOf { it.top }
  }

  private fun assertReaderMessageVisible(
    role: String,
    text: String,
  ) {
    val bounds =
      composeRule
        .onNode(hasContentDescription(nativeString(role)) and hasText(text))
        .assertIsDisplayed()
        .getUnclippedBoundsInRoot()
    val viewport = readerTranscript().getUnclippedBoundsInRoot()
    val root = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
    assertTrue(
      "The entire $role row stays inside the visible transcript: $bounds within $viewport / $root",
      bounds.right > bounds.left && bounds.bottom > bounds.top &&
        bounds.left >= maxOf(viewport.left, root.left) && bounds.right <= minOf(viewport.right, root.right) &&
        bounds.top >= maxOf(viewport.top, root.top) && bounds.bottom <= minOf(viewport.bottom, root.bottom),
    )
  }

  @Test
  @Config(sdk = [31])
  fun pendingDesktopHandoffReopensWithFreshAuthenticationWithoutResolving() {
    showChat(viewportHeight = { 760.dp })
    val prompt = desktopHandoffPrompt()
    // Seed Gateway-owned state at the native presentation boundary. Parser and settlement
    // behavior are covered through ChatController in ChatDesktopHandoffTest.
    composeRule.runOnIdle { controllerFlow<List<ChatQuestionPrompt>>("_questions").value = listOf(prompt) }
    composeRule.onNode(isDialog()).assertExists()
    composeRule.runOnIdle {
      @Suppress("UNCHECKED_CAST")
      val pages =
        NodeRuntime::class.java
          .getDeclaredField("_gatewayControlPage")
          .apply { isAccessible = true }
          .get(runtime) as MutableStateFlow<GatewayControlPage?>
      pages.value = checkNotNull(pages.value).copy(connectAuth = { _, _ -> JsonObject(emptyMap()) })
    }
    composeRule.onNode(isDialog()).assertExists()
    val firstViewer =
      composeRule.runOnIdle {
        val viewer = mountedDesktopViewer()
        val root = checkNotNull(runtime.gatewayControlPage.value).baseUrl
        assertTrue(viewer.webViewClient.shouldOverrideUrlLoading(viewer, BrowserNavigationRequest(root)))
        viewer
      }
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNode(hasText(nativeString("Open desktop"))).performClick()
    composeRule.onNode(isDialog()).assertExists()
    composeRule.runOnIdle {
      val reopened = mountedDesktopViewer()
      assertNotSame(firstViewer, reopened)
      assertTrue(reopened.url.orEmpty().contains("/focus/desktop/source/desktop-proof"))
    }
    composeRule.onNode(hasContentDescription(nativeString("Back")) and hasAnyAncestor(isDialog())).performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.runOnIdle {
      val retained = controller.questions.value.single()
      assertEquals(ChatQuestionStatus.Pending, retained.status())
      assertTrue(retained.promptOwner === prompt.promptOwner)
    }
  }

  @Test
  @Config(sdk = [31], qualifiers = "w900dp-h180dp-land")
  fun pendingDesktopHandoffKeepsDesktopAndSubmitReachableInShortWindow() {
    showChat()
    val prompt = desktopHandoffPrompt()
    composeRule.runOnIdle { controllerFlow<List<ChatQuestionPrompt>>("_questions").value = listOf(prompt) }
    composeRule.onNode(isDialog()).assertExists()

    composeRule.runOnIdle {
      val viewer = mountedDesktopViewer()
      // Robolectric reports this WebView child as 0x0; its interop host owns the
      // allocated native viewport. Actual WebView pixels are checked on the emulator.
      val nativeHost = checkNotNull(viewer.parent as? View)
      val minimumViewerHeight = with(composeRule.density) { 80.dp.toPx() }
      assertTrue(
        "The desktop host needs room for its 54dp controls and visible remote pixels: " +
          "host=${nativeHost.width}x${nativeHost.height}, root=${viewer.rootView.width}x${viewer.rootView.height}",
        nativeHost.height >= minimumViewerHeight,
      )
    }
    composeRule.onNode(hasText(nativeString("Ready to recheck")) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
    val submit = composeRule.onNode(hasText(nativeString("Submit")) and hasAnyAncestor(isDialog())).assertIsDisplayed()
    val button = submit.getUnclippedBoundsInRoot()
    val dialog = composeRule.onNode(isDialog()).getUnclippedBoundsInRoot()
    assertTrue("Submit stays fully inside the short desktop dialog", button.top >= dialog.top && button.bottom <= dialog.bottom)
    composeRule.onNode(hasContentDescription(nativeString("Back")) and hasAnyAncestor(isDialog())).assertIsDisplayed().performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.runOnIdle {
      assertEquals(
        ChatQuestionStatus.Pending,
        controller.questions.value
          .single()
          .status(),
      )
      assertTrue(
        controller.questions.value
          .single()
          .promptOwner === prompt.promptOwner,
      )
    }
  }

  private fun mountedDesktopViewer(): WebView {
    fun findViewer(view: View): WebView? {
      if (view is WebView) return view
      if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
          findViewer(view.getChildAt(index))?.let { return it }
        }
      }
      return null
    }
    return checkNotNull(WindowInspector.getGlobalWindowViews().asReversed().firstNotNullOfOrNull(::findViewer))
  }

  private fun desktopHandoffPrompt(): ChatQuestionPrompt =
    ChatQuestionPrompt(
      Json.decodeFromString<QuestionRecord>(
        """{
          "id":"desktop-auth-recovery",
          "sessionKey":"${controller.sessionKey.value}",
          "agentId":"main",
          "runId":"original-desktop-run",
          "createdAtMs":1,
          "expiresAtMs":9223372036854775807,
          "status":"pending",
          "questions":[{
            "questionId":"required_action",
            "header":"Manual step",
            "question":"Complete the visible manual step, then return for a fresh check.",
            "desktop":{"source":{"kind":"environment","environmentId":"desktop-proof"}},
            "options":[{"label":"Ready to recheck"},{"label":"Stop this task"}],
            "isOther":false
          }]
        }""",
      ),
    )

  private fun showChat(
    viewportWidth: Dp = 360.dp,
    viewportHeight: () -> Dp = { 400.dp },
    fontScale: () -> Float = { 1f },
    talkActive: Boolean = false,
    expectedMessageCount: Int? = null,
    onOpenSidebar: () -> Unit = {},
    onOpenProvidersModels: () -> Unit = {},
    useChatShell: Boolean = false,
    chatVisible: () -> Boolean = { true },
    currentViewportWidth: () -> Dp = { viewportWidth },
    displayFeatures: (() -> List<DisplayFeature>)? = null,
    viewportOffset: () -> IntOffset = { IntOffset.Zero },
    layoutDirection: () -> LayoutDirection = { LayoutDirection.Ltr },
    restorationTester: StateRestorationTester? = null,
    scene: AndroidScreenshotScene = AndroidScreenshotScene.Chat,
    savedStateHandle: SavedStateHandle = SavedStateHandle(),
    onOpenLinkedChat: ((ChatOrigin, ChatDestination) -> Unit)? = null,
    onComposition: (CompositionData) -> Unit = {},
  ): MainViewModel {
    val viewModel = MainViewModel(app, prefs, savedStateHandle)
    viewModelStore.put("chat", viewModel)
    viewModel.enterScreenshotFixtureMode(scene)
    val setContent = restorationTester?.let { it::setContent } ?: composeRule::setContent
    setContent {
      if (!chatVisible()) return@setContent
      val currentActivity = requireNotNull(LocalActivity.current)
      SideEffect { chatActivity = currentActivity }
      val composition = currentComposer.compositionData
      SideEffect { onComposition(composition) }
      if (scene == AndroidScreenshotScene.Branches) {
        val rootContext = rememberCompositionContext()
        val rootView = LocalView.current
        SideEffect {
          branchRootEffectJob = checkNotNull(rootContext.effectCoroutineContext[Job])
          branchRootView = generateSequence(rootView) { it.parent as? View }.filterIsInstance<AbstractComposeView>().single()
        }
      }
      if (useChatShell) {
        val activity = requireNotNull(LocalActivity.current)
        val view = LocalView.current
        val density = LocalDensity.current
        val imeBottom = WindowInsets.ime.getBottom(density)
        val safeBottom = WindowInsets.safeDrawing.getBottom(density)
        LaunchedEffect(activity) { WindowCompat.setDecorFitsSystemWindows(activity.window, false) }
        SideEffect {
          insetView = view
          observedBottomInsets = imeBottom to safeBottom
        }
      }
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale())) {
        CompositionLocalProvider(
          LocalLayoutDirection provides layoutDirection(),
          LocalHapticFeedback provides haptics,
          LocalChatImageDecodeDispatcher provides imageDecodeDispatcher,
        ) {
          ClawDesignTheme {
            renderedCanvasColor = ClawTheme.colors.canvas
            renderedSheetColor = ClawTheme.colors.surface
            renderedPopoverColor = ClawTheme.colors.surfaceRaised
            renderedDensity = LocalDensity.current
            Box(if (displayFeatures != null) Modifier.fillMaxSize() else Modifier, contentAlignment = AbsoluteAlignment.TopLeft) {
              // The default viewport models a portrait phone after its IME opens.
              Box(
                Modifier
                  .absoluteOffset { viewportOffset() }
                  .size(width = currentViewportWidth(), height = viewportHeight())
                  .background(ClawTheme.colors.canvas)
                  .clipToBounds()
                  .testTag("chat-viewport"),
              ) {
                if (useChatShell) {
                  val features = displayFeatures?.invoke().orEmpty()
                  val shell: @Composable (TabletopPaneBounds?) -> Unit = { panes ->
                    UnifiedChatShellScreen(
                      viewModel = viewModel,
                      showSidebarButton = true,
                      onOpenSidebar = onOpenSidebar,
                      onOpenDashboard = {},
                      onOpenGatewaySettings = {},
                      onOpenProvidersModels = onOpenProvidersModels,
                      allowDesktopHandoffPresentation = true,
                      tabletopPanes = panes,
                      features = features,
                    )
                  }
                  if (displayFeatures != null) {
                    FoldAwareContent(features = features, tabletopEnabled = true) { shell(it.tabletop) }
                  } else {
                    shell(null)
                  }
                } else {
                  ChatScreen(
                    viewModel = viewModel,
                    talkActive = talkActive,
                    showSidebarButton = true,
                    onOpenSidebar = onOpenSidebar,
                    onToggleTalk = {},
                    onOpenDashboard = {},
                    onOpenGatewaySettings = {},
                    onOpenProvidersModels = onOpenProvidersModels,
                    onOpenLinkedChat = onOpenLinkedChat ?: { _, chat -> viewModel.switchChatSession(chat.sessionKey, chat.agentId) },
                  )
                }
              }
            }
          }
        }
      }
    }
    composeRule.waitUntil {
      // IO can publish after setContent idles; drain Android Main before reading ViewModel bridges.
      composeRule.runOnIdle {
        viewModel.chatCommands.value.size == 6 && !viewModel.chatHistoryLoading.value &&
          (if (expectedMessageCount == null) viewModel.chatMessages.value.size >= 24 else viewModel.chatMessages.value.size == expectedMessageCount)
      }
    }
    return viewModel
  }

  private fun backFromSheet() {
    composeRule.onNode(isDialog()).assertIsDisplayed()
    composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    composeRule.waitForIdle()
  }

  private fun assertActionsThenDismiss() {
    composeRule.onNode(hasText(nativeString("Chat actions")) and hasAnyAncestor(isDialog())).assertIsDisplayed()
    composeRule.onNode(hasText(nativeString("Context")) and hasClickAction()).assertExists()
    backFromSheet()
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  private fun assertAttachmentsThenDismiss() {
    composeRule.onNode(hasText(nativeString("Gallery")) and hasAnyAncestor(isDialog())).assertExists()
    backFromSheet()
    composeRule.onNode(isDialog()).assertDoesNotExist()
  }

  @Test
  fun permissionShieldIsDirectButAttachmentPermissionsReturnOneLevel() {
    showChat()
    updatePermissions(null, pending = false)
    for (direct in listOf(true, false)) {
      for (button in listOf(true, false)) {
        if (direct) {
          composeRule.onNodeWithContentDescription(nativeString("Permissions")).assertIsEnabled().performClick()
        } else {
          openPermissionPicker()
        }
        val back = composeRule.onNodeWithContentDescription(nativeString("Back"))
        if (direct) back.assertDoesNotExist() else back.assertIsDisplayed()
        if (button && !direct) back.performClick() else backFromSheet()
        if (direct) composeRule.onNode(isDialog()).assertDoesNotExist() else assertAttachmentsThenDismiss()
      }
    }
  }

  @Test
  fun savedPermissionsBackCannotRestoreAttachmentsAfterReopeningTheSameChat() {
    showChat()
    updatePermissions(null, pending = false)
    openPermissionPicker()
    val button = composeRule.onNodeWithContentDescription(nativeString("Back")).fetchSemanticsNode()
    val back = checkNotNull(button.config[SemanticsActions.OnClick].action)
    composeRule.runOnIdle {
      controllerFlow<Long>("chatSelectionGeneration").value += 2
      back()
    }
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    assertAttachmentsThenDismiss()
  }

  private fun openContextMenu(): SemanticsNodeInteraction {
    if (composeRule.onAllNodesWithContentDescription(nativeString("Chat actions")).fetchSemanticsNodes().isEmpty()) {
      composeRule.onNodeWithContentDescription(nativeString("Details")).performClick()
    }
    composeRule.onNodeWithContentDescription(nativeString("Chat actions")).assertIsDisplayed().performClick()
    return composeRule.onNodeWithText(nativeString("Context")).performScrollTo().assertIsDisplayed()
  }

  private fun openContextPicker() {
    openContextMenu().assertIsEnabled().performClick()
  }

  private fun openPermissionPicker() {
    composeRule.onNodeWithContentDescription(nativeString("Add attachment")).performClick()
    composeRule
      .onNode(hasContentDescription(nativeString("Permissions")) and hasAnyAncestor(isDialog()))
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsEnabled()
      .performClick()
  }

  private fun openComposer() {
    composerEditor().performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
    composeRule.waitForIdle()
  }

  private fun composerEditor() = composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-viewport")))

  private fun assertComposerControlsVisible(
    talkActive: Boolean = false,
    thinkingLabel: String = nativeString("Low"),
    modelLabel: String = "GPT-5.2",
    primaryAction: String? = "Stop",
  ) {
    val viewport = composeRule.onNodeWithTag("chat-viewport").getUnclippedBoundsInRoot()
    val editorNode = composerEditor().assertIsDisplayed()
    val editor = editorNode.getUnclippedBoundsInRoot()
    assertTrue("Editor must retain a visible line: $editor inside $viewport", editor.bottom > editor.top)
    val compact = composeRule.onAllNodesWithContentDescription(nativeString("Details")).fetchSemanticsNodes().isNotEmpty()
    composeRule.onNodeWithContentDescription(nativeString("Permissions")).assertIsDisplayed()
    composeRule.onNodeWithContentDescription(nativeString("Context")).assertDoesNotExist()
    val settings =
      if (compact) listOf(composeRule.onNodeWithContentDescription(nativeString("Details")).assertIsDisplayed().assertHasClickAction()) else emptyList()
    val controls =
      settings +
        (listOfNotNull(primaryAction) + if (talkActive) listOf("End Talk") else emptyList()).map { label ->
          composeRule.onNodeWithContentDescription(nativeString(label)).assertIsDisplayed().assertHasClickAction()
        } +
        listOf(
          composeRule.onNodeWithContentDescription(nativeString("Add attachment")).assertIsDisplayed().assertHasClickAction(),
          composeRule.onNodeWithContentDescription(nativeString("Permissions")).assertIsDisplayed().assertHasClickAction(),
          composeRule
            .onNodeWithContentDescription(nativeString("Model"))
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertTextEquals(modelLabel),
          composeRule
            .onNodeWithContentDescription(nativeString("Thinking"))
            .assertIsDisplayed()
            .assertHasClickAction()
            .assert(
              SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                nativeString(
                  "\$selectedLabel, \$fastModeLabel: \$fastModeState",
                  thinkingLabel,
                  nativeString("Fast mode"),
                  nativeString("Off"),
                ),
              ),
            ),
        )
    val controlBounds = controls.map { it.getUnclippedBoundsInRoot() }.toMutableList()
    if (talkActive) {
      val mic = composeRule.onNode(hasContentDescription(nativeString("Mute microphone")) or hasContentDescription(nativeString("Unmute microphone")))
      mic.assertIsDisplayed().assertHasClickAction()
    }
    val primary = primaryAction?.let { composeRule.onNodeWithContentDescription(nativeString(it)).getUnclippedBoundsInRoot() }
    val dictation =
      composeRule.onNode(
        SemanticsMatcher("dictation control") { node ->
          node.config.getOrNull(SemanticsActions.OnClick)?.label == nativeString("Dictation")
        },
      )
    val voice =
      if (talkActive) {
        dictation.assertDoesNotExist()
        composeRule.onNodeWithContentDescription(nativeString("End Talk")).getUnclippedBoundsInRoot()
      } else {
        dictation.assertIsDisplayed().getUnclippedBoundsInRoot().also { controlBounds += it }
      }
    primary?.let {
      assertTrue("Voice stays before the primary action", voice.right <= it.left)
      assertEquals("Voice and the primary action stay together", voice.top.value, it.top.value, 1f)
    }
    if (compact) assertTrue("Details stays beside the editor", controlBounds.first().left >= editor.right)
    controlBounds.drop(settings.size).forEach { bounds ->
      assertTrue("Every toolbar control stays below the full-width editor", bounds.top >= editor.bottom)
    }
    for ((index, first) in controlBounds.withIndex()) {
      for (second in controlBounds.drop(index + 1)) {
        assertTrue(
          "Touch targets must not overlap: $first and $second",
          first.right <= second.left || second.right <= first.left || first.bottom <= second.top || second.bottom <= first.top,
        )
      }
    }
    controlBounds.forEach { bounds ->
      val retainsTouchTarget =
        with(composeRule.density) {
          (bounds.right - bounds.left).roundToPx() >= 48.dp.roundToPx() &&
            (bounds.bottom - bounds.top).roundToPx() >= 48.dp.roundToPx()
        }
      assertTrue("Composer controls must retain their touch targets: $bounds inside $viewport", retainsTouchTarget)
    }
    for (bounds in listOf(editor) + controlBounds) {
      assertTrue("Composer control must stay below the viewport top", bounds.top >= viewport.top)
      assertTrue("Composer control must stay above the viewport bottom", bounds.bottom <= viewport.bottom)
      assertTrue("Composer control must stay inside the viewport's left edge", bounds.left >= viewport.left)
      assertTrue("Composer control must stay inside the viewport's right edge", bounds.right <= viewport.right)
    }
  }

  @Test
  fun typingInComposerDoesNotRecomposeChatScreen() {
    showChat(viewportWidth = 360.dp, viewportHeight = { 640.dp })
    val agents = ReflectionHelpers.getField<MutableStateFlow<List<GatewayAgentSummary>>>(runtime, "_gatewayAgents")
    var agentListReads = 0
    val backing = listOf(GatewayAgentSummary("main", "Atlas", null))
    val countingAgents =
      object : AbstractList<GatewayAgentSummary>() {
        override val size: Int get() = backing.size

        override fun get(index: Int): GatewayAgentSummary = backing[index]

        override fun iterator(): Iterator<GatewayAgentSummary> {
          agentListReads += 1
          return backing.iterator()
        }
      }
    composeRule.runOnIdle { agents.value = countingAgents }
    composeRule.waitForIdle()
    val readsBeforeTyping = agentListReads
    assertTrue("Expected initial ChatScreen composition to read gatewayAgents", readsBeforeTyping > 0)

    composerEditor().performTextReplacement("h")
    composerEditor().performTextReplacement("he")
    composerEditor().performTextReplacement("hel")
    composerEditor().performTextReplacement("hell")
    composerEditor().performTextReplacement("hello")
    composeRule.waitForIdle()

    composerEditor().assertTextEquals("hello")
    assertComposerControlsVisible(primaryAction = "Send")
    assertEquals(
      "Typing in the composer should not recompose ChatScreen",
      readsBeforeTyping,
      agentListReads,
    )
  }

  private fun setApplicationRuntime(value: NodeRuntime?) {
    NodeApp::class.java
      .getDeclaredField("runtimeInstance")
      .apply { isAccessible = true }
      .set(app, value)
  }
}
