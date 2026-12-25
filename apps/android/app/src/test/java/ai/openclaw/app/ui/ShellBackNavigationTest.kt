package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.HomeDestination
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.closeNodeRuntimeTestFixture
import android.content.Context
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShellBackNavigationTest {
  @get:Rule val composeRule = createComposeRule()

  private val models = ViewModelStore()
  private val mounted = mutableStateOf(true)
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private lateinit var dispatcher: OnBackPressedDispatcher
  private var previousRuntime: NodeRuntime? = null
  private var previousScale: String? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    previousRuntime = app.peekRuntime()
    val prefs = SecurePrefs(app, app.getSharedPreferences("shell-back-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    model = MainViewModel(app, prefs, SavedStateHandle())
    models.put("shell-back", model)
    model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
  }

  @After
  fun tearDown() {
    composeRule.runOnIdle { mounted.value = false }
    composeRule.mainClock.advanceTimeByFrame()
    models.clear()
    Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
    bindNodeRuntimeTestFixture(app, previousRuntime)
    closeNodeRuntimeTestFixture(runtime)
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
  }

  @Test
  fun backWhileTheDrawerIsStillOpeningClosesItAndStaysInChat() {
    composeRule.mainClock.autoAdvance = false
    openChat(scale = 1f)
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
    composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
    composeRule.runOnUiThread {
      assertTrue("The system must not receive Back mid-animation", dispatcher.hasEnabledCallbacks())
      dispatcher.onBackPressed()
    }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    assertStillInChat()
  }

  @Test
  fun repeatedBackDuringAnInterruptedOpeningStaysInChatUntilTheDrawerIsGone() {
    composeRule.mainClock.autoAdvance = false
    openChat(scale = 1f)
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
    composeRule.runOnUiThread { dispatcher.onBackPressed() }
    repeat(2) {
      repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
      composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
      composeRule.runOnUiThread { dispatcher.onBackPressed() }
    }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    assertStillInChat()

    composeRule.runOnUiThread { dispatcher.onBackPressed() }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.onNodeWithTag("sidebar-open-overview").assertIsDisplayed()
  }

  @Test
  fun backRightAfterNavigatingWithTheDrawerClosedIsNotSwallowed() {
    composeRule.mainClock.autoAdvance = false
    openChat(scale = 1f)
    composeRule.runOnUiThread { model.requestHomeDestination(HomeDestination.Chat) }
    repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
    composeRule.runOnUiThread { dispatcher.onBackPressed() }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.onNodeWithTag("sidebar-open-overview").assertIsDisplayed()
  }

  @Test
  fun backClosesAnOpenDrawerBeforeLeavingChat() {
    openChat(scale = 0f)
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
    composeRule.runOnIdle { dispatcher.onBackPressed() }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    assertStillInChat()
  }

  @Test
  fun cancelledBackStaysInChatAndACompletedOneReturnsToOverview() {
    openChat(scale = 0f)
    drag()
    composeRule.runOnIdle { dispatcher.dispatchOnBackCancelled() }
    composeRule.waitForIdle()
    assertStillInChat()

    drag()
    composeRule.runOnIdle { dispatcher.onBackPressed() }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-open-overview").assertIsDisplayed()
    composeRule.runOnIdle { assertFalse("Overview is the root", dispatcher.hasEnabledCallbacks()) }
  }

  private fun openChat(scale: Float) {
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    composeRule.setContent {
      dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      if (mounted.value) ShellScreen(viewModel = model)
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle { model.requestHomeDestination(HomeDestination.Chat) }
    if (scale > 0f) composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.waitForIdle()
    assertStillInChat()
  }

  private fun assertStillInChat() {
    composeRule.onNodeWithTag("sidebar-open-overview").assertDoesNotExist()
    composeRule.onNodeWithContentDescription("Show Sidebar").assertIsDisplayed()
  }

  private fun drag() {
    composeRule.runOnIdle {
      dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.6f, BackEventCompat.EDGE_LEFT))
    }
    composeRule.waitForIdle()
  }
}
