package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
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
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private var previousScale: String? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    val prefs = SecurePrefs(app, app.getSharedPreferences("threads-gesture-${UUID.randomUUID()}", Context.MODE_PRIVATE))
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
      GatewaySession.RequestLease(scope?.gatewayId.orEmpty(), advertisedCapabilities = setOf("personal-session-pins")) { method, params, _, enqueue ->
        enqueue {}
        request(method, params)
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
  fun filterChipsTickOnlyWhenTheChoiceChanges() {
    show(scale = 0f)
    composeRule.onNodeWithText("Recent").performClick()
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
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.LongPress, HapticFeedbackType.Confirm), performed) }

    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Charlie").fetchSemanticsNodes().isNotEmpty() }
    performed.clear()
    openMenu("Charlie")
    composeRule.onNodeWithText("Archive").performClick()
    composeRule.waitUntil(10_000) { patches.any { it["archived"] == JsonPrimitive(true) } }
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.LongPress, HapticFeedbackType.Confirm), performed) }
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

  private fun show(scale: Float) {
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
          ClawDesignTheme {
            SessionsScreen(model, showSidebarButton = false, onOpenSidebar = {}, onOpenChat = {})
          }
        }
      }
    }
    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Charlie").fetchSemanticsNodes().isNotEmpty() }
    composeRule.waitForIdle()
  }
}
