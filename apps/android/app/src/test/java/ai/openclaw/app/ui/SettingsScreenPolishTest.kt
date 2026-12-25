package ai.openclaw.app.ui

import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.io.File
import java.util.UUID
import kotlin.math.abs

/** Writes a picture for review when a proof directory is set; otherwise does nothing. */
internal fun capturePolishProof(
  node: SemanticsNodeInteraction,
  name: String,
) {
  val directory = System.getenv("OPENCLAW_POLISH_PROOF_DIR") ?: return
  val target = File(directory, "$name.png").also { requireNotNull(it.parentFile).mkdirs() }
  target.outputStream().use { assertTrue(node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenPolishTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val store = ViewModelStore()
  private val mounted = mutableStateOf(true)
  private val dark = mutableStateOf(false)
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private lateinit var view: View
  private var canvas = Color.Unspecified
  private var surface = Color.Unspecified
  private var originalRuntime: NodeRuntime? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    originalRuntime = app.peekRuntime()
    val prefs = SecurePrefs(app, app.getSharedPreferences("settings-polish-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    model = MainViewModel(app, prefs, SavedStateHandle()).also { store.put("polish", it) }
    ReflectionHelpers.getField<MutableStateFlow<NodeRuntime?>>(model, "runtimeRef").value = runtime
  }

  @After
  fun tearDown() {
    try {
      composeRule.runOnIdle { mounted.value = false }
    } finally {
      store.clear()
      bindNodeRuntimeTestFixture(app, originalRuntime)
      closeNodeRuntimeTestFixture(runtime)
    }
  }

  @Test
  fun notificationsScrollUnderAFadeAndClearTheNavigationBar() {
    show { SettingsDetailScreen(model, SettingsRoute.Notifications, onBack = {}) }
    composeRule.runOnIdle {
      ViewCompat.dispatchApplyWindowInsets(
        view,
        WindowInsetsCompat
          .Builder()
          .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
          .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
          .build(),
      )
    }
    val list = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    for (mode in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = mode }
      val theme = if (mode) "dark" else "light"
      list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
      composeRule.waitForIdle()
      capturePolishProof(composeRule.onRoot(), "notifications-top-$theme")
      list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 230f) }
      composeRule.waitForIdle()
      capturePolishProof(composeRule.onRoot(), "notifications-scrolled-$theme")
      val top =
        list
          .getUnclippedBoundsInRoot()
          .top.value
          .toInt()
      val pixels = composeRule.onRoot().captureToImage().toPixelMap()
      assertTrue("Scrolled content dissolves at the top edge", (0 until pixels.width).all { close(pixels[it, top], canvas) })
      assertTrue("Content below the fade stays visible", (0 until pixels.width).any { !close(pixels[it, top + 24], canvas) })

      list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
      composeRule.waitForIdle()
      capturePolishProof(composeRule.onRoot(), "notifications-end-$theme")
      val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
      assertEquals("The list runs behind the navigation bar", screen.bottom, list.getUnclippedBoundsInRoot().bottom)
      val end = composeRule.onRoot().captureToImage().toPixelMap()
      val clear = NAVIGATION_BAR + 16
      assertTrue("Navigation bar plus 16dp stays empty", (1 until clear).all { rowIsCanvas(end, end.height - it) })
      assertTrue("The last card ends right above that gap", (clear..clear + 4).any { !rowIsCanvas(end, end.height - it) })
    }
  }

  @Test
  fun automationsPairMatchingButtonsAndDescribeTheirSchedule() {
    ReflectionHelpers.setField(runtime, "gatewayAdvertisedMethods", setOf("cron.add"))
    ReflectionHelpers.getField<MutableStateFlow<List<String>>>(runtime, "_operatorScopes").value = listOf("operator.admin")
    show { SettingsDetailScreen(model, SettingsRoute.CronJobs, onBack = {}) }
    composeRule.waitUntil { runtime.operatorAdminScopeAvailable.value }
    composeRule.onNodeWithText("Every day · ", substring = true).assertExists()
    for (mode in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = mode }
      composeRule.waitForIdle()
      capturePolishProof(composeRule.onRoot(), "automations-${if (mode) "dark" else "light"}")
      val pixels = composeRule.onRoot().captureToImage().toPixelMap()
      val buttons = listOf("New automation", "Refresh").map { composeRule.onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
      val (add, refresh) = buttons
      assertEquals(add.top, refresh.top)
      for (bounds in buttons) {
        assertTrue("$bounds", bounds.width.value >= 48f && bounds.height.value >= 48f)
        // Inside the circle, left of the glyph.
        val x = bounds.left.value.toInt() + 9
        assertTrue("Both sit on a floating circle", close(pixels[x, ((bounds.top + bounds.bottom).value / 2).toInt()], surface))
      }
    }
  }

  @Test
  fun drawerRowsDissolveAboveTheFooter() {
    val sessions =
      List(40) { index -> ChatSessionEntry(key = "agent:main:chat-$index", updatedAtMs = 1_000L + index, displayName = "Conversation number $index", sessionId = "session-$index") }
    show {
      OpenClawSidebar(
        viewModel = model,
        agents = emptyList(),
        selectedAgentId = "main",
        sessions = sessions,
        activeSessionKey = "agent:main:chat-1",
        activeDestination = null,
        connection = GatewayConnectionDisplay(true, "Connected", null),
        visible = true,
        showCloseButton = true,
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
    val list = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    for (mode in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = mode }
      composeRule.waitForIdle()
      val background = if (mode) surface else canvas
      val edge =
        list
          .getUnclippedBoundsInRoot()
          .bottom.value
          .toInt()
      // Wherever a row lands, its last line of pixels has reached the footer's own background.
      repeat(4) { step ->
        val pixels = composeRule.onRoot().captureToImage().toPixelMap()
        if (step == 0) capturePolishProof(composeRule.onRoot(), "drawer-${if (mode) "dark" else "light"}")
        assertTrue("step $step", (0 until pixels.width).all { close(pixels[it, edge - 1], background, tolerance = 0.06f) })
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 13f) }
        composeRule.waitForIdle()
      }
    }
    composeRule.onNodeWithTag("sidebar-new-chat").assertExists()
  }

  private fun rowIsCanvas(
    pixels: PixelMap,
    y: Int,
  ): Boolean = (0 until pixels.width).all { close(pixels[it, y], canvas) }

  private fun close(
    actual: Color,
    expected: Color,
    tolerance: Float = 0.03f,
  ): Boolean = maxOf(abs(actual.red - expected.red), abs(actual.green - expected.green), abs(actual.blue - expected.blue)) <= tolerance

  private fun show(content: @Composable () -> Unit) {
    composeRule.setContent {
      val activity = requireNotNull(LocalActivity.current)
      view = LocalView.current
      LaunchedEffect(activity) { WindowCompat.setDecorFitsSystemWindows(activity.window, false) }
      if (mounted.value) {
        ClawDesignTheme(dark = dark.value) {
          canvas = ClawTheme.colors.canvas
          surface = ClawTheme.colors.surface
          content()
        }
      }
    }
    composeRule.waitForIdle()
  }

  private companion object {
    const val STATUS_BAR = 24
    const val NAVIGATION_BAR = 24
  }
}
