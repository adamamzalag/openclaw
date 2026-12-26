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
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShellKeyboardTest {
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
    val prefs = SecurePrefs(app, app.getSharedPreferences("shell-keyboard-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    model = MainViewModel(app, prefs, SavedStateHandle())
    models.put("shell-keyboard", model)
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

  private var hides = 0
  private val keyboard =
    object : SoftwareKeyboardController {
      override fun show() = Unit

      override fun hide() {
        hides += 1
      }
    }

  @Test
  fun onlyATargetOrAFingerPullingItOpenCountsAsOpening() {
    val closed = -360f
    assertFalse("At rest", isSidebarOpening(DrawerValue.Closed, closed, dragOrigin = null))
    assertFalse("Touched but not moved", isSidebarOpening(DrawerValue.Closed, closed, dragOrigin = closed))
    assertFalse("Before the first layout", isSidebarOpening(DrawerValue.Closed, Float.NaN, dragOrigin = Float.NaN))
    assertFalse("A rotation re-anchors the closed drawer", isSidebarOpening(DrawerValue.Closed, -346f, dragOrigin = null))
    assertFalse("Pushed shut", isSidebarOpening(DrawerValue.Closed, -200f, dragOrigin = -120f))
    assertTrue("First pixel of an edge swipe", isSidebarOpening(DrawerValue.Closed, closed + 1f, dragOrigin = closed))
    assertTrue("Opened by a button", isSidebarOpening(DrawerValue.Open, closed, dragOrigin = null))
  }

  @Test
  fun theMenuButtonPutsTheKeyboardAwayAndKeepsTheDraft() {
    openChatWithDraft()
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
    assertInputReleased()
    composeRule.runOnIdle { dispatcher.onBackPressed() }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    composer().assertTextEquals(DRAFT).assertIsNotFocused()
  }

  @Test
  fun anEdgeSwipePutsTheKeyboardAwayWhileTheFingerIsStillDown() {
    openChatWithDraft()
    composeRule.onRoot().performTouchInput {
      down(Offset(4f, 300f))
      repeat(4) { moveBy(Offset(12f, 0f), delayMillis = 16) }
    }
    composeRule.waitForIdle()
    assertInputReleased()
    composeRule.onRoot().performTouchInput {
      repeat(4) { moveBy(Offset(-12f, 0f), delayMillis = 100) }
      up()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
    composer().assertTextEquals(DRAFT)
  }

  @Test
  fun typingAndScrollingWithTheDrawerClosedKeepTheKeyboard() {
    openChatWithDraft()
    composer().performTextReplacement("$DRAFT and more")
    composeRule.onRoot().performTouchInput {
      down(Offset(200f, 300f))
      repeat(4) { moveBy(Offset(0f, 12f), delayMillis = 16) }
      up()
    }
    composeRule.waitForIdle()
    assertEquals(0, hides)
    composer().assertIsFocused()
  }

  @Test
  fun leavingSearchReturnsToTheUntouchedDraftWithoutAKeyboard() {
    openChatWithDraft()
    for (leave in listOf<() -> Unit>(
      { composeRule.onNodeWithContentDescription("Close search").performClick() },
      { composeRule.runOnIdle { dispatcher.onBackPressed() } },
      {
        composeRule.onNode(hasText("Pages") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).performClick()
        composeRule.onNodeWithText("Open Chat").performClick()
      },
    )) {
      composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("sidebar-search-toggle").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("search-dock").assertIsDisplayed()
      composeRule.runOnIdle { hides = 0 }
      leave()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("search-dock").assertDoesNotExist()
      composeRule.onNodeWithTag("sidebar-drawer").assertIsNotDisplayed()
      assertInputReleased()
      composer().assertIsDisplayed().assertTextEquals(DRAFT)
    }
  }

  private fun assertInputReleased() {
    composeRule.runOnIdle { assertTrue("The keyboard must be put away", hides > 0) }
    composer().assertIsNotFocused()
  }

  private fun composer() = composeRule.onNode(hasSetTextAction() and hasText(DRAFT, substring = true))

  private fun openChatWithDraft() {
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    composeRule.setContent {
      dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
        if (mounted.value) ShellScreen(viewModel = model)
      }
    }
    composeRule.waitForIdle()
    composeRule.runOnIdle { model.requestHomeDestination(HomeDestination.Chat) }
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performClick().performTextReplacement(DRAFT)
    composer().assertIsFocused()
    composeRule.runOnIdle { hides = 0 }
  }

  private companion object {
    const val DRAFT = "Keep this draft"
  }
}
