package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.chat.ChatCacheScope
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.drainWithMainLooper
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.gateway.GatewayRegistryEntryKind
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SessionsScreenGestureTest {
  @get:Rule val composeRule = createComposeRule()

  private val models = ViewModelStore()
  private val mounted = mutableStateOf(true)
  private val performed = mutableListOf<HapticFeedbackType>()
  private val lists = ConcurrentLinkedQueue<JsonObject>()
  private val patches = ConcurrentLinkedQueue<JsonObject>()
  private var rows = listOf("Alpha" to 3, "Bravo" to 2, "Charlie" to 1)
  private var held: CompletableDeferred<Unit>? = null
  private var connected = true
  private var patchFailure: String? = null
  private lateinit var prefs: SecurePrefs
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private var previousScale: String? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    prefs = SecurePrefs(app, app.getSharedPreferences("threads-gesture-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(AndroidScreenshotFixture.gatewayId, GatewayRegistryEntryKind.MANUAL, "Synthetic Gateway"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    drainWithMainLooper { runtime.chat.sessions.first { it.isNotEmpty() } }
    val original = ReflectionHelpers.getField<suspend (String, String?) -> String>(runtime.chat, "requestGateway")
    val request: suspend (String, String?) -> String = { method, params ->
      when (method) {
        "sessions.list" -> {
          lists.add(Json.parseToJsonElement(requireNotNull(params)).jsonObject)
          held?.await()
          rows.joinToString(prefix = """{"sessions":[""", postfix = "]}") { (label, rank) ->
            """{"key":"agent:main:${label.lowercase()}","agentId":"main","sessionId":"id-$label","label":"$label","updatedAt":${1_700_000_000_000 + rank * 60_000}}"""
          }
        }

        "sessions.patch" -> {
          patches.add(Json.parseToJsonElement(requireNotNull(params)).jsonObject)
          patchFailure?.let { error(it) }
          """{"ok":true}"""
        }

        else -> {
          original(method, params)
        }
      }
    }
    val scoped: suspend (String, String, String?) -> String = { _, method, params -> request(method, params) }
    ReflectionHelpers.setField(runtime.chat, "requestGateway", request)
    ReflectionHelpers.setField(runtime.chat, "requestGatewayForGateway", scoped)
    val captureLease: (ChatCacheScope?) -> GatewaySession.RequestLease? = { scope ->
      if (connected) {
        GatewaySession.RequestLease(scope?.gatewayId.orEmpty(), advertisedCapabilities = setOf("personal-session-pins")) { method, params, _, enqueue ->
          enqueue {}
          request(method, params)
        }
      } else {
        null
      }
    }
    ReflectionHelpers.setField(runtime.chat, "captureRequestLease", captureLease)
    ReflectionHelpers
      .getField<MutableStateFlow<PersonalSessionPinAccess>>(runtime, "personalSessionPinAccessState")
      .value = PersonalSessionPinAccess.Verified(ownSessionsOnly = false)
    model = MainViewModel(app, prefs, SavedStateHandle())
    models.put("threads-gesture", model)
    ReflectionHelpers.getField<MutableStateFlow<NodeRuntime?>>(model, "runtimeRef").value = runtime
  }

  @After
  fun tearDown() {
    held?.complete(Unit)
    composeRule.runOnIdle { mounted.value = false }
    models.clear()
    try {
      closeNodeRuntimeTestFixture(runtime)
    } finally {
      Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
    }
  }

  @Test
  fun pullingDownReloadsTheThreadListOnce() {
    show(scale = 0f)
    val before = lists.size
    rows = listOf("Delta" to 9) + rows
    pull(300f)
    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Delta").fetchSemanticsNodes().isNotEmpty() }
    composeRule.waitForIdle()
    assertEquals(before + 1, lists.size)
    assertTrue("A pull is not a committed action", performed.isEmpty())
  }

  @Test
  fun shortPullAndUpwardScrollDoNotReload() {
    show(scale = 0f)
    val before = lists.size
    pull(40f)
    pull(-300f)
    assertEquals(before, lists.size)
    assertTrue("Scrolling must stay silent", performed.isEmpty())
  }

  @Test
  fun repeatedPullsShareTheRefreshInFlight() {
    show(scale = 0f)
    val before = lists.size
    held = CompletableDeferred()
    pull(300f)
    composeRule.waitUntil(10_000) { lists.size == before + 1 }
    pull(300f)
    assertEquals(before + 1, lists.size)
    held?.complete(Unit)
    held = null
    composeRule.waitForIdle()
  }

  @Test
  fun switchingGatewaysDropsTheOldRefreshAndItsSpinner() {
    show(scale = 0f)
    val oldRequest = CompletableDeferred<Unit>()
    held = oldRequest
    val before = lists.size
    pull(300f)
    composeRule.waitUntil(10_000) { lists.size == before + 1 }
    composeRule.onNode(refreshSpinner).assertExists()

    // Reads after the switch wait on their own answer, so only the old Gateway stays stalled on the old one.
    val newRequest = CompletableDeferred<Unit>()
    held = newRequest
    val switched = lists.size
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry("other-gateway", GatewayRegistryEntryKind.MANUAL, "Other Gateway"))
    composeRule.runOnIdle { prefs.gatewayRegistry.setActive("other-gateway") }
    composeRule.waitUntil(10_000) { composeRule.onAllNodes(refreshSpinner).fetchSemanticsNodes().isEmpty() }

    // Roster loads are serialized, so the new read can only start if the switch ended the stalled one.
    pull(300f)
    composeRule.onNode(refreshSpinner).assertExists()
    composeRule.waitUntil(10_000) { lists.size > switched }
    assertTrue("The new read must not need the old answer", oldRequest.isActive)

    // A late old answer cannot end the new Gateway's refresh.
    oldRequest.complete(Unit)
    composeRule.mainClock.advanceTimeBy(2_000)
    composeRule.waitForIdle()
    composeRule.onNode(refreshSpinner).assertExists()
    newRequest.complete(Unit)
    composeRule.waitUntil(10_000) { composeRule.onAllNodes(refreshSpinner).fetchSemanticsNodes().isEmpty() }
  }

  @Test
  fun filterChipsTickOnlyWhenTheChoiceChanges() {
    show(scale = 0f)
    composeRule.onNodeWithContentDescription("Filter and sort").performClick()
    composeRule.onNodeWithText("Active").performClick()
    composeRule.runOnIdle { assertTrue(performed.isEmpty()) }
    composeRule.onNodeWithText("Snoozed").performClick()
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.ContextClick), performed) }
  }

  @Test
  fun rowMenuPinAndArchiveEachGiveOneConfirmation() {
    show(scale = 0f)
    openMenu("Bravo")
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.LongPress), performed) }
    composeRule.onNodeWithText("Pin").performClick()
    composeRule.waitUntil(10_000) { patches.any { it["pinned"] == JsonPrimitive(true) } }
    assertOneConfirmation()

    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Charlie").fetchSemanticsNodes().isNotEmpty() }
    performed.clear()
    openMenu("Charlie")
    composeRule.onNodeWithText("Archive").performClick()
    composeRule.waitUntil(10_000) { patches.any { it["archived"] == JsonPrimitive(true) } }
    assertOneConfirmation()
  }

  @Test
  fun disconnectedPinAndArchiveStaySilent() {
    show(scale = 0f)
    connected = false
    assertRowActionRejected("Bravo", "Pin", "not connected")
    assertRowActionRejected("Charlie", "Archive", "not connected")
    assertTrue("Neither action may reach the Gateway", patches.isEmpty())
  }

  @Test
  fun pinAndArchiveRefusedByTheGatewayStaySilent() {
    show(scale = 0f)
    patchFailure = "refused by gateway"
    assertRowActionRejected("Bravo", "Pin", "refused by gateway")
    assertRowActionRejected("Charlie", "Archive", "refused by gateway")
    assertEquals(2, patches.size)
  }

  @Test
  fun sidebarDragPinConfirmsOnceWhenAccepted() {
    showSidebar()
    dragUp("Bravo")
    composeRule.waitUntil(10_000) { patches.any { it["pinned"] == JsonPrimitive(true) } }
    assertOneConfirmation()
  }

  @Test
  fun disconnectedSidebarDragPinStaysSilent() {
    showSidebar()
    connected = false
    dragUp("Bravo")
    assertRejectedInSilence("not connected")
    assertTrue(patches.isEmpty())
  }

  private fun assertRowActionRejected(
    label: String,
    action: String,
    error: String,
  ) {
    clearError()
    performed.clear()
    openMenu(label)
    composeRule.onNodeWithText(action).performClick()
    assertRejectedInSilence(error)
  }

  private fun clearError() {
    ReflectionHelpers.getField<MutableStateFlow<String?>>(runtime.chat, "_errorText").value = null
  }

  private fun assertRejectedInSilence(error: String) {
    composeRule.waitUntil(10_000) {
      runtime.chat.errorText.value
        ?.contains(error) == true
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertEquals("Only the long press may buzz", listOf(HapticFeedbackType.LongPress), performed) }
  }

  private fun assertOneConfirmation() {
    composeRule.waitUntil(10_000) { HapticFeedbackType.Confirm in performed }
    composeRule.waitForIdle()
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.LongPress, HapticFeedbackType.Confirm), performed) }
  }

  private fun dragUp(label: String) {
    composeRule.onNodeWithText(label).performTouchInput {
      down(center)
      advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
      repeat(4) { moveBy(Offset(0f, -20f)) }
      up()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun reorderedRowsSlideWhenAnimationsAreOn() {
    show(scale = 1f)
    val positions = reorderAndSample()
    assertTrue("Expected intermediate positions, saw $positions", positions.distinct().size > 2)
  }

  @Test
  fun reorderedRowsJumpWhenAnimationsAreOff() {
    show(scale = 0f)
    val positions = reorderAndSample()
    assertEquals("Only the old and new positions are allowed, saw $positions", 2, positions.distinct().size)
  }

  private fun reorderAndSample(): List<Float> {
    val start = top("Charlie")
    rows = listOf("Alpha" to 3, "Bravo" to 2, "Charlie" to 9)
    composeRule.mainClock.autoAdvance = false
    drainWithMainLooper {
      model.reloadChatSessionWindow()
      model.chatSessions.first { sessions -> sessions.any { it.key == "agent:main:charlie" && it.updatedAtMs == 1_700_000_540_000 } }
    }
    val positions = mutableListOf(start)
    repeat(30) {
      composeRule.mainClock.advanceTimeByFrame()
      positions += top("Charlie")
    }
    composeRule.mainClock.autoAdvance = true
    assertTrue("Charlie must move up", positions.last() < start)
    return positions
  }

  private fun top(label: String) =
    composeRule
      .onNodeWithText(label)
      .getUnclippedBoundsInRoot()
      .top.value

  private fun openMenu(label: String) {
    composeRule.onNodeWithText(label).performTouchInput { longClick() }
    composeRule.waitForIdle()
  }

  private fun pull(distance: Float) {
    composeRule.onNodeWithTag("threads-pull-to-refresh").performTouchInput {
      val start = Offset(center.x, height * 0.6f)
      swipe(start, start + Offset(0f, distance), 300)
    }
    composeRule.waitForIdle()
  }

  private fun showSidebar() {
    prefs.setSidebarRecentExpanded(false)
    render(scale = 0f) {
      val sessions by model.chatSessions.collectAsState()
      OpenClawSidebar(
        viewModel = model,
        agents = emptyList(),
        selectedAgentId = "main",
        sessions = sessions,
        activeSessionKey = "agent:main:alpha",
        activeDestination = SidebarDestination.Home,
        connection = GatewayConnectionDisplay(true, "Connected", null),
        visible = true,
        showCloseButton = false,
        onClose = {},
        onDragActiveChange = {},
        onNewSession = {},
        onSelectAgent = {},
        onSelectSession = {},
        onSelectCatalogSession = {},
        onCreateCatalogSession = {},
        onSelectDestination = {},
        onOpenChat = {},
      )
    }
    composeRule.onNodeWithText("Recent").performClick()
    awaitRows()
  }

  private fun show(scale: Float) {
    render(scale) { SessionsScreen(model, showSidebarButton = false, onOpenSidebar = {}, onOpenChat = {}) }
    awaitRows()
  }

  private fun awaitRows() {
    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Charlie").fetchSemanticsNodes().isNotEmpty() }
    composeRule.waitForIdle()
  }

  private fun render(
    scale: Float,
    content: @Composable () -> Unit,
  ) {
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    val recorder =
      object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
          performed += hapticFeedbackType
        }
      }
    composeRule.setContent {
      if (mounted.value) {
        CompositionLocalProvider(LocalHapticFeedback provides recorder) {
          ClawDesignTheme(content = content)
        }
      }
    }
  }

  private companion object {
    val refreshSpinner = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate)
  }
}
