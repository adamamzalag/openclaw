package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.AppearanceThemeMode
import ai.openclaw.app.GatewayNodeCapabilityApproval
import ai.openclaw.app.GatewayNodesDevicesSummary
import ai.openclaw.app.GatewayPairedDeviceSummary
import ai.openclaw.app.GatewayPendingDeviceSummary
import ai.openclaw.app.HomeDestination
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.ui.design.assertCompleteText
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.renderedLabelContrast
import ai.openclaw.app.ui.sessions.SessionViewOptions
import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.UUID

/** Exercises the real shell -> Overview boundary with an isolated, in-memory runtime. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi", instrumentedPackages = ["ai.openclaw.app.AndroidScreenshotFixture"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverviewLayoutTest {
  private val composeRule = createComposeRule()
  private val models = ViewModelStore()
  private lateinit var app: NodeApp
  private lateinit var prefs: SecurePrefs
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private var previousRuntime: NodeRuntime? = null
  private var restoreAnimatorScale: (() -> Unit)? = null
  private val evidence by lazy {
    File("build/outputs/overview-layout", UUID.randomUUID().toString()).also { check(it.mkdirs()) }
  }

  @get:Rule
  val fixtureRules: RuleChain =
    RuleChain
      .outerRule(
        object : ExternalResource() {
          override fun after() {
            try {
              models.clear()
            } finally {
              try {
                if (::runtime.isInitialized) closeNodeRuntimeTestFixture(runtime)
              } finally {
                try {
                  if (::app.isInitialized) bindNodeRuntimeTestFixture(app, previousRuntime)
                } finally {
                  AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
                  restoreAnimatorScale?.invoke()
                }
              }
            }
          }
        },
      ).around(composeRule)

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    previousRuntime = app.peekRuntime()
    val resolver = app.contentResolver
    val originalScale = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    restoreAnimatorScale = { Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalScale) }
    Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    prefs = SecurePrefs(app, app.getSharedPreferences("overview-layout-" + UUID.randomUUID(), Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    model = MainViewModel(app, prefs, SavedStateHandle())
    models.put("overview", model)
    model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
  }

  @Test
  fun settingsDescriptionsSitBelowTheirTitlesWhileStatusesStayTrailing() {
    model.requestHomeDestination(HomeDestination.Settings)
    composeRule.setContent { ShellScreen(model) }
    composeRule.onNodeWithText("Phone Capabilities").performScrollTo()
    capture("settings-rows")

    fun bounds(label: String) = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val phone = bounds("Phone Capabilities")
    val description = bounds("Permissions and shared capabilities")
    assertEquals(phone.left, description.left, 1f)
    assertTrue(description.top >= phone.bottom)
    val voice = bounds("Voice")
    assertTrue(bounds("Speaker on").left >= voice.right)
  }

  @Test
  fun workspaceRowsAreOrderedAndRecentThreadsOpenTheRightChat() {
    composeRule.setContent { ShellScreen(model) }
    composeRule.waitUntil { model.chatSessions.value.isNotEmpty() }
    composeRule.onNodeWithContentDescription("Show Sidebar").assertHasClickAction()
    composeRule.onNodeWithContentDescription("Search").assertHasClickAction()
    val inOverview = hasAnyAncestor(hasScrollToIndexAction())
    composeRule.onNode(inOverview and hasText("Molty") and hasText("Working")).assertIsDisplayed().assertHasClickAction()
    val rows =
      listOf("Approvals", "Gateway", "Nodes", "Automations", "Files").map { label ->
        val row = composeRule.onNode(inOverview and hasText(label) and hasClickAction()).assertIsDisplayed().fetchSemanticsNode()
        assertTrue("$label must span the phone content width", row.size.width >= 320)
        assertEquals("$label must use a 48dp row", 48, row.size.height)
        row.boundsInRoot
      }
    rows.zipWithNext().forEach { (before, after) ->
      assertEquals(before.left, after.left, 1f)
      assertTrue("Workspace rows must stack", after.top >= before.bottom)
    }
    val online =
      composeRule
        .onNodeWithTag("overview-gateway-online", useUnmergedTree = true)
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .boundsInRoot
    assertTrue("A connected Gateway shows its dot on its own row", online.center.y in rows[1].top..rows[1].bottom)
    capture("status-list")
    composeRule.onNodeWithText("All threads").assertHasClickAction()
    val title = AndroidScreenshotFixture.primarySessionTitle
    composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
    val thread = composeRule.onNode(inOverview and hasText(title) and hasClickAction() and hasAnyAncestor(hasTestTag("overview-recent"))).performScrollTo().assertIsDisplayed()
    capture("recent-threads")
    thread.performClick()
    composeRule.onNodeWithTag("chat-composer-surface").assertIsDisplayed()
    assertTrue(model.chatSessionKey.value.endsWith("discord:release-planning"))
  }

  @Test
  @Config(qualifiers = "en-rUS-w320dp-h800dp-mdpi")
  fun narrowOverviewKeepsBothActionsAndWorkspaceReadableAtDoubleTextSize() {
    composeRule.setContent {
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) { ShellScreen(model) }
    }
    composeRule.waitUntil { model.chatSessions.value.isNotEmpty() }
    val actions = listOf("Resume chat", "Talk")
    val bounds =
      actions.map { label ->
        val button =
          composeRule
            .onNodeWithText(label)
            .assertHasClickAction()
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val rect = button.boundsInRoot
        assertTrue("$label must remain fully tappable", rect.height >= 48 && rect.width >= 48 && rect.left >= 0 && rect.right <= 320)
        rect
      }
    assertTrue(bounds.first().right <= bounds.last().left)
    assertEquals(bounds.first().top, bounds.last().top, 1f)
    capture("narrow-double-text")
    for (label in actions + listOf("Working", "Approvals", "Gateway", "Online", "Nodes", "1 online", "Automations", "Files", "All threads")) {
      composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
      composeRule.onNodeWithText(label, useUnmergedTree = true).assertCompleteText(label)
    }
  }

  @Test
  fun nodesRowPreservesPairingSummariesWithoutListedNodes() {
    val pending =
      (1..2).map { index ->
        GatewayPendingDeviceSummary(
          requestId = "request-$index",
          deviceId = "pending-device-$index",
          displayName = "Pending phone $index",
          remoteIp = null,
          roles = listOf("node"),
          scopes = emptyList(),
          requestedAtMs = null,
          repair = false,
        )
      }
    val paired =
      listOf(
        GatewayPairedDeviceSummary(
          deviceId = "paired-device",
          displayName = "Paired phone",
          remoteIp = null,
          roles = listOf("node"),
          scopes = emptyList(),
          tokenCount = 0,
          activeTokenCount = 0,
        ),
      )
    val cases =
      listOf(
        GatewayNodesDevicesSummary(emptyList(), pending, emptyList()) to "2 pending",
        GatewayNodesDevicesSummary(emptyList(), emptyList(), paired) to "1 paired",
        GatewayNodesDevicesSummary(emptyList(), pending, paired) to "2 pending",
        GatewayNodesDevicesSummary(emptyList(), emptyList(), emptyList()) to "None paired",
      )
    composeRule.setContent { ShellScreen(model) }
    val failures = mutableListOf<String>()
    for ((index, case) in cases.withIndex()) {
      val (summary, expected) = case
      composeRule.runOnIdle {
        ReflectionHelpers.getField<MutableStateFlow<GatewayNodesDevicesSummary>>(runtime, "_nodesDevicesSummary").value = summary
      }
      val row =
        composeRule
          .onNodeWithText("Nodes")
          .performScrollTo()
          .assertIsDisplayed()
          .assertHasClickAction()
      capture("pairing-without-nodes-$index")
      val labels = row.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
      if (expected !in labels || (expected != "None paired" && "None paired" in labels)) {
        failures += "Expected $expected in Nodes row, found $labels"
      }
    }
    assertTrue(failures.joinToString("\n"), failures.isEmpty())
  }

  @Test
  fun resumeUsesPrimaryAndTalkFloatsOnTheCardSurfaceAcrossThemes() {
    composeRule.setContent { ShellScreen(model) }
    for (dark in listOf(true, false)) {
      composeRule.runOnIdle { prefs.setAppearanceThemeMode(if (dark) AppearanceThemeMode.Dark else AppearanceThemeMode.Light) }
      val colors = clawColorsForTheme(dark = dark, accentArgb = null)
      capture(if (dark) "primary-dark" else "primary-light")
      for ((label, expected) in listOf("Resume chat" to colors.primary, "Talk" to colors.surface)) {
        val button = composeRule.onNodeWithText(label).assertIsDisplayed().assertHasClickAction()
        val pixels = button.captureToImage().toPixelMap()
        assertTrue("$label must retain its 48dp target", pixels.height >= 48 && pixels.width >= 48)
        val actual = pixels[pixels.width / 2, 4]
        assertTrue("$label fill: expected $expected, found $actual", listOf(expected.red - actual.red, expected.green - actual.green, expected.blue - actual.blue).all { kotlin.math.abs(it) < 0.01f })
      }
    }
    val session = model.chatSessionKey.value
    composeRule.onNodeWithText("Resume chat").performClick()
    composeRule.onNodeWithTag("chat-composer-surface").assertIsDisplayed()
    assertEquals(session, model.chatSessionKey.value)
  }

  @Test
  fun drawerAndThreadsOpenGlobalSearch() {
    composeRule.setContent { ShellScreen(model) }
    composeRule.onNodeWithTag("sidebar-open-overview").performClick()
    composeRule.onNodeWithTag("sidebar-search-toggle").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("search-results").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Close search").performClick()
    composeRule.onNodeWithText("All threads").performScrollTo().performClick()
    // The header owns search, so the filter sheet does not repeat it.
    composeRule.onNode(hasContentDescription("Filter and sort") and !hasAnyAncestor(hasTestTag("sidebar-drawer"))).performClick()
    composeRule.onNodeWithText("Group by").assertIsDisplayed()
    for (gone in listOf("Search threads", "Off", "On")) composeRule.onNodeWithText(gone).assertDoesNotExist()
    composeRule.onNodeWithText("Done").performClick()
    composeRule.onNodeWithTag("threads-search-toggle").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("search-results").assertIsDisplayed()
  }

  @Test
  fun filteredThreadsSearchInPlaceWhileActiveOpensGlobalSearch() {
    composeRule.setContent { ShellScreen(model) }
    composeRule.onNodeWithText("All threads").performScrollTo().performClick()
    val toggle = composeRule.onNodeWithTag("threads-search-toggle")
    val globalSearch = composeRule.onNodeWithTag("search-results")
    for (status in SessionFilter.entries - SessionFilter.Recent) {
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = status)) }
      toggle.performClick()
      globalSearch.assertDoesNotExist()
      composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
      toggle.performClick()
      composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
    }
    // Sorting and grouping still list every active thread, so only the status decides.
    for (options in listOf(SessionViewOptions(newest = false, folders = false), SessionViewOptions())) {
      composeRule.runOnIdle { model.setSessionViewOptions(options) }
      toggle.performClick()
      globalSearch.assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Close search").performClick()
      globalSearch.assertDoesNotExist()
    }
  }

  @Test
  fun talkOpensTheConversationWithVoiceControls() {
    composeRule.setContent { ShellScreen(model) }
    composeRule.onNodeWithText("Talk").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("chat-composer-surface").assertIsDisplayed()
  }

  @Test
  fun statusValuesKeepReadableContrastAndGatewayRecoveryAcrossThemes() {
    composeRule.setContent { ShellScreen(model) }
    for ((row, label) in listOf("Gateway" to "Online", "Nodes" to "Review node access", "Gateway" to "Offline")) {
      composeRule.runOnIdle {
        when (label) {
          "Review node access" -> {
            val nodes = ReflectionHelpers.getField<MutableStateFlow<GatewayNodesDevicesSummary>>(runtime, "_nodesDevicesSummary")
            nodes.value = nodes.value.copy(nodes = nodes.value.nodes.map { it.copy(approvalState = GatewayNodeCapabilityApproval.Unapproved) })
          }

          "Offline" -> {
            composeRule.onNodeWithTag("overview-gateway-online", useUnmergedTree = true).assertExists()
            runtime.disconnect()
          }
        }
      }
      for (dark in listOf(true, false)) {
        composeRule.runOnIdle { prefs.setAppearanceThemeMode(if (dark) AppearanceThemeMode.Dark else AppearanceThemeMode.Light) }
        val control = composeRule.onNode(hasText(row) and hasText(label)).assertIsDisplayed().assertHasClickAction()
        val text = composeRule.onNodeWithText(label, useUnmergedTree = true)
        val contrast = renderedLabelContrast(label = text, container = control)
        assertTrue("$label dark=$dark must retain at least 4.5:1 rendered contrast: ${contrast.ratio}", contrast.ratio >= 4.5f)
        capture("status-" + label.replace(' ', '-') + if (dark) "-dark" else "-light")
      }
    }
    composeRule.onNodeWithTag("overview-gateway-online", useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNode(hasText("Gateway") and hasText("Offline")).performClick()
    composeRule.onAllNodesWithText("Gateway")[0].assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Back").performClick()
    composeRule.onNodeWithText("Resume chat").assertIsDisplayed()
  }

  private fun capture(name: String) {
    val image = composeRule.onRoot().captureToImage().asAndroidBitmap()
    assertTrue("Capture must include the full phone root", image.width == app.resources.configuration.screenWidthDp && image.height >= 700)
    File(evidence, "$name.png").outputStream().use { stream ->
      assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
    }
    println("OVERVIEW_LAYOUT_PROOF " + File(evidence, "$name.png").absolutePath)
  }
}
