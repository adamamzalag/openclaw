package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.HomeDestination
import ai.openclaw.app.MainActivity
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.gateway.GatewayEndpoint
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.gateway.GatewayRegistryEntryKind
import android.content.Context
import android.content.Intent
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShellGatewayNavigationTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  @Config(qualifiers = "w400dp-h800dp-mdpi")
  fun ordinaryLauncherOpensTheConnectedChatAndBackReturnsToOverview() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val previous = app.peekRuntime()
    val prefs = app.prefs
    ReflectionHelpers.setField(prefs, "securePrefsOverride", app.getSharedPreferences("launcher-test", Context.MODE_PRIVATE))
    prefs.setOnboardingCompleted(true)
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry(AndroidScreenshotFixture.gatewayId, GatewayRegistryEntryKind.MANUAL, "Fixture"))
    prefs.gatewayRegistry.setActive(AndroidScreenshotFixture.gatewayId)
    val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val controller = Robolectric.buildActivity(MainActivity::class.java, launcher)
    val originalAutoAdvance = composeRule.mainClock.autoAdvance
    try {
      composeRule.mainClock.autoAdvance = false
      controller.setup()
      val deadline = System.currentTimeMillis() + 5_000L
      while (composeRule.onAllNodesWithContentDescription("Show Sidebar").fetchSemanticsNodes().isEmpty()) {
        if (System.currentTimeMillis() >= deadline) break
        org.robolectric.shadows.ShadowLooper
          .idleMainLooper()
        composeRule.mainClock.advanceTimeBy(100L)
        Thread.sleep(20L)
      }
      composeRule.onNodeWithContentDescription("Show Sidebar").assertIsDisplayed()
      composeRule.onNodeWithTag("chat-composer-surface").assertIsDisplayed()
      composeRule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
      org.robolectric.shadows.ShadowLooper
        .idleMainLooper()
      composeRule.mainClock.advanceTimeBy(500L)
      composeRule.waitForIdle()
      composeRule.onNodeWithContentDescription("Search").assertIsDisplayed()
      composeRule.onNodeWithTag("chat-composer-surface").assertDoesNotExist()
    } finally {
      composeRule.mainClock.autoAdvance = originalAutoAdvance
      controller.pause().stop().destroy()
      bindNodeRuntimeTestFixture(app, previous)
      closeNodeRuntimeTestFixture(runtime)
    }
  }

  @Test
  fun singleGatewayFooterReturnsToOriginWithSystemBack() {
    verifyGatewayReturn(gatewayCount = 1, systemBack = true)
  }

  @Test
  fun manageGatewaysReturnsToOriginWithHeaderBack() {
    verifyGatewayReturn(gatewayCount = 2, systemBack = false)
  }

  @Test
  fun onlyAnUnobstructedChatTabCountsAsVisible() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val originalRuntime = app.peekRuntime()
    val prefs = SecurePrefs(app, app.getSharedPreferences("shell-chat-visible-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Settings)
    val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    val models = ViewModelStore().apply { put("shell-chat-visible", model) }
    val mounted = mutableStateOf(true)
    val windowFocused = mutableStateOf(true)
    val windowInfo =
      object : WindowInfo {
        override val isWindowFocused: Boolean get() = windowFocused.value
      }

    val originalAutoAdvance = composeRule.mainClock.autoAdvance

    fun pumpFrames() {
      composeRule.mainClock.advanceTimeBy(250L)
      composeRule.waitForIdle()
    }

    fun open(destination: HomeDestination) {
      composeRule.runOnUiThread { model.requestHomeDestination(destination) }
      pumpFrames()
    }

    try {
      composeRule.mainClock.autoAdvance = false
      model.enterScreenshotFixtureMode(AndroidScreenshotScene.Settings)
      composeRule.setContent {
        CompositionLocalProvider(LocalWindowInfo provides windowInfo) {
          if (mounted.value) ShellScreen(viewModel = model)
        }
      }
      pumpFrames()
      assertFalse(runtime.chatVisible.value)

      open(HomeDestination.Chat)
      assertTrue(runtime.chatVisible.value)

      composeRule.runOnUiThread { windowFocused.value = false }
      pumpFrames()
      assertFalse(runtime.chatVisible.value)

      composeRule.runOnUiThread { windowFocused.value = true }
      pumpFrames()
      assertTrue(runtime.chatVisible.value)

      open(HomeDestination.Connect)
      assertFalse(runtime.chatVisible.value)
      open(HomeDestination.Chat)
      assertTrue(runtime.chatVisible.value)

      composeRule.runOnUiThread { mounted.value = false }
      pumpFrames()
      assertFalse(runtime.chatVisible.value)
    } finally {
      composeRule.runOnUiThread { mounted.value = false }
      composeRule.mainClock.advanceTimeByFrame()
      composeRule.mainClock.autoAdvance = originalAutoAdvance
      models.clear()
      bindNodeRuntimeTestFixture(app, originalRuntime)
      closeNodeRuntimeTestFixture(runtime)
      AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    }
  }

  private fun verifyGatewayReturn(
    gatewayCount: Int,
    systemBack: Boolean,
  ) {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val originalRuntime = app.peekRuntime()
    val storage = app.getSharedPreferences("shell-gateway-navigation-${UUID.randomUUID()}", Context.MODE_PRIVATE)
    val prefs = SecurePrefs(app, storage)
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Settings)
    val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    val model = MainViewModel(app, prefs, SavedStateHandle())
    val models = ViewModelStore()
    models.put("shell-gateway-navigation", model)
    val mounted = mutableStateOf(true)
    lateinit var backDispatcher: OnBackPressedDispatcher
    try {
      model.enterScreenshotFixtureMode(AndroidScreenshotScene.Settings)
      repeat(gatewayCount) { index ->
        val endpoint = GatewayEndpoint.manual("127.0.0.1", 19000 + index, false)
        prefs.gatewayRegistry.upsert(
          GatewayRegistryEntry(
            stableId = endpoint.stableId,
            kind = GatewayRegistryEntryKind.MANUAL,
            name = "Navigation gateway $index",
            host = endpoint.host,
            port = endpoint.port,
            tls = false,
          ),
        )
      }
      composeRule.setContent {
        backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
        if (mounted.value) ShellScreen(viewModel = model)
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithContentDescription("Search settings").performClick()
      composeRule.waitForIdle()
      composeRule.onNode(hasSetTextAction()).performTextReplacement("Providers")
      val searchResults = hasScrollAction() and hasAnyDescendant(hasSetTextAction())
      val providersResult =
        composeRule.onNode(
          hasText("Providers & Models") and hasClickAction() and hasAnyAncestor(searchResults),
        )
      providersResult.performScrollTo()
      providersResult.performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithText("Review provider readiness\nand configured models.").assertIsDisplayed()

      composeRule.onNodeWithTag("sidebar-gateway-control").performClick()
      composeRule.waitForIdle()
      if (gatewayCount > 1) {
        composeRule.onNodeWithText("Manage Gateways").performClick()
        composeRule.waitForIdle()
      }
      composeRule.onNodeWithText("Connection between this phone and OpenClaw.").assertIsDisplayed()
      composeRule.runOnIdle {
        assertNull(model.requestedHomeDestination.value)
        assertNull(model.requestedSettingsRoute.value)
      }
      if (systemBack) {
        composeRule.runOnIdle { backDispatcher.onBackPressed() }
      } else {
        composeRule.onNodeWithContentDescription("Back").performClick()
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithText("Review provider readiness\nand configured models.").assertIsDisplayed()

      // A plain Settings tab request must still clear the previous detail origin.
      composeRule.runOnIdle { model.requestHomeDestination(HomeDestination.Settings) }
      composeRule.waitForIdle()
      composeRule.onNodeWithContentDescription("Search settings").assertIsDisplayed()
      composeRule.runOnIdle { backDispatcher.onBackPressed() }
      composeRule.waitForIdle()
      composeRule.onNodeWithContentDescription("Search").assertIsDisplayed()
      composeRule.onNodeWithText("Review provider readiness\nand configured models.").assertDoesNotExist()
    } finally {
      composeRule.runOnIdle { mounted.value = false }
      models.clear()
      bindNodeRuntimeTestFixture(app, originalRuntime)
      closeNodeRuntimeTestFixture(runtime)
      AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    }
  }
}
