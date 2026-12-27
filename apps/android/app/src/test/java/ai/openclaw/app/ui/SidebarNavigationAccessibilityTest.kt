package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.AndroidScreenshotScene
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.GatewayExecApprovalInboxState
import ai.openclaw.app.GatewayExecApprovalSummary
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.SessionCatalog
import ai.openclaw.app.SessionCatalogEntry
import ai.openclaw.app.SessionCatalogHost
import ai.openclaw.app.SessionCatalogState
import ai.openclaw.app.SidebarLayoutMode
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.chat.ChatSessionAgentStatus
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.defaultSidebarPageOrder
import ai.openclaw.app.gateway.GatewaySessionRouting
import ai.openclaw.app.gateway.Question
import ai.openclaw.app.gateway.QuestionRecord
import ai.openclaw.app.i18n.NativeStringResources
import ai.openclaw.app.i18n.verbatimText
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.sessions.SessionGrouping
import ai.openclaw.app.ui.sessions.SessionViewOptions
import ai.openclaw.app.ui.sidebar.SIDEBAR_RECENT_FIRST_LIMIT
import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Exercises actions on the production sidebar, including its ViewModel and persisted preferences. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w320dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidebarNavigationAccessibilityTest {
  @get:Rule val composeRule = createComposeRule()
  private val models = ViewModelStore()
  private val mounted = mutableStateOf(true)
  private val activeDestination = mutableStateOf<SidebarDestination?>(null)
  private val selections = mutableListOf<SidebarDestination>()
  private val selectedSessions = mutableListOf<String>()
  private var newChats = 0
  private lateinit var app: NodeApp
  private lateinit var prefs: SecurePrefs
  private lateinit var runtime: NodeRuntime
  private lateinit var model: MainViewModel
  private var previousRuntime: NodeRuntime? = null
  private var previousScale: String? = null
  private var editing = false
  private lateinit var inputModeManager: InputModeManager
  private lateinit var backDispatcher: OnBackPressedDispatcher
  private val personalizedOrder = listOf("agents", "work", "home", "skills", "threads")

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    app
      .getSharedPreferences("openclaw.node", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    prefs = newPrefs()
    prefs.setDisplayName("OpenClaw")
    previousRuntime = app.peekRuntime()
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    bindNodeRuntimeTestFixture(app, runtime)
    model = MainViewModel(app, prefs, SavedStateHandle()).also { models.put("sidebar", it) }
    previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    NativeStringResources.install(app)
    NativeStringResources.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
  }

  @After
  fun tearDown() {
    composeRule.runOnIdle { mounted.value = false }
    models.clear()
    try {
      closeNodeRuntimeTestFixture(runtime)
    } finally {
      bindNodeRuntimeTestFixture(app, previousRuntime)
      Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
      NativeStringResources.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
    }
  }

  @Test
  fun compactSidebarTargetsDoNotRouteEdgeTapsToAdjacentActions() {
    prefs.setSidebarRecentExpanded(false)
    showSidebar(sessions = listOf(ChatSessionEntry(key = "agent:main:favorite", displayName = "Favorite", updatedAtMs = 10, pinned = true)))
    composeRule.onNodeWithText("Favorite").assertIsDisplayed()
    val pinned = composeRule.onNodeWithText("Pinned")
    val pinnedCenter = pinned.fetchSemanticsNode().boundsInRoot.center
    // A 44dp row can report expanded touch bounds, but the next row wins this tap.
    composeRule.onRoot().performTouchInput {
      click(pinnedCenter + Offset(0f, 23.dp.toPx()))
    }
    pinned.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    composeRule.onNodeWithText("Favorite").assertDoesNotExist()
    composeRule.onNodeWithText("Recent").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    pinned.performClick()

    // Nothing shares the More row: its far edge expands it, and the editor waits inside.
    composeRule.onNodeWithTag("sidebar-pages-menu").assertDoesNotExist()
    composeRule.onNodeWithTag("sidebar-more-pages").performTouchInput { click(centerRight - Offset(2f, 0f)) }
    composeRule.onNodeWithTag("sidebar-more-pages").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    composeRule.onNode(isPopup()).assertDoesNotExist()
    composeRule.onNodeWithText("Customize pages").performScrollTo().performTouchInput { click(centerRight - Offset(2f, 0f)) }
    composeRule.onNode(hasText("Customize pages") and hasAnyAncestor(isDialog())).assertIsDisplayed()
    composeRule.runOnIdle { assertTrue(selections.isEmpty()) }
  }

  @Test
  fun visibleRowsSkipHiddenSlotsPersistMovesAndRetainNavigation() {
    prefs.setSidebarPageOrder(personalizedOrder)
    prefs.setSidebarVisiblePages(listOf("agents", "home", "threads"))
    showSidebar()
    capture("normal-sidebar")
    assertActions("Agents", "Move down")
    assertActions("Home", "Move up", "Move down")
    assertActions("Threads", "Move up")
    composeRule.onNodeWithText("Overview").assertDoesNotExist()
    composeRule.onNodeWithText("Skills").assertDoesNotExist()
    val home = composeRule.onNodeWithText("Home").assertIsSelected()
    // Keyboard focus is unavailable in touch mode; TalkBack node identity is checked separately.
    composeRule.runOnIdle { assertTrue(inputModeManager.requestInputMode(InputMode.Keyboard)) }
    home.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
    val homeId = home.fetchSemanticsNode().id
    invokeMove("Home", "Move up")
    assertPersisted(listOf("home", "work", "agents", "skills", "threads"), listOf("agents", "home", "threads"))
    assertActions("Home", "Move down")
    assertEquals(homeId, home.fetchSemanticsNode().id)
    home.assertIsSelected().assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
    invokeMove("Home", "Move down")
    assertPersisted(personalizedOrder, listOf("agents", "home", "threads"))
    home.performClick()
    composeRule.runOnIdle { assertEquals(listOf(SidebarDestination.Home), selections) }
    capture("normal-sidebar-restored")
  }

  @Test
  fun editorMovesHiddenPagesInFullOrderWithoutTogglingPinsOrNavigating() {
    prefs.setSidebarPageOrder(personalizedOrder)
    prefs.setSidebarVisiblePages(listOf("home"))
    showSidebar()
    assertActions("Home")
    composeRule.onNodeWithTag("sidebar-more-pages").performClick()
    composeRule.onNodeWithTag("sidebar-pages-menu").performScrollTo().performClick()
    composeRule.onNodeWithText("Settings").assertDoesNotExist()
    editing = true
    capture("editor", dialog = true)
    assertActions("Agents", "Move down")
    assertActions("Overview", "Move up", "Move down")
    assertActions("Threads", "Move up", "Move down")
    invokeMove("Overview", "Move up")
    assertPersisted(listOf("work", "agents", "home", "skills", "threads"), listOf("home"))
    assertActions("Overview", "Move down")
    row("Overview").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not pinned"))
    row("Overview").performClick()
    assertPersisted(listOf("work", "agents", "home", "skills", "threads"), listOf("work", "home"))
    row("Overview").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Pinned"))
    row("Overview").performClick()
    row("Home").performClick()
    assertPersisted(listOf("work", "agents", "home", "skills", "threads"), listOf("home"))
    composeRule.runOnIdle { assertTrue(selections.isEmpty()) }
  }

  @Test
  fun retainedActionRechecksLatestOrderAndVisibilityBeforeReportingHandled() {
    prefs.setSidebarPageOrder(personalizedOrder)
    prefs.setSidebarVisiblePages(personalizedOrder)
    showSidebar()
    val moveUp = actions("Overview").single { it.label == "Move up" }
    composeRule.runOnIdle {
      assertTrue(moveUp.action())
      assertFalse("Already at the boundary; stale action must not report success", moveUp.action())
      model.setSidebarVisiblePages(listOf("home"))
      assertFalse("Hidden source has no visible move", moveUp.action())
    }
    assertPersisted(listOf("work", "agents", "home", "skills", "threads"), listOf("home"))
    assertActions("Home")
  }

  @Test
  fun defaultsResetAndOfflineSettingsUseTheExistingShellNavigation() {
    composeRule.setContent {
      if (mounted.value) {
        backDispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
        ShellScreen(model)
      }
    }
    composeRule.onNodeWithTag("sidebar-open-overview").assertIsDisplayed().performClick()
    capture("default-sidebar")
    assertDefaultRows()
    assertFalse(model.gatewayConnectionDisplay.value.isConnected)
    val settings = composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed().assertIsEnabled()
    val gear = settings.fetchSemanticsNode()
    assertTrue("Settings touch target", gear.size.width >= 48 && gear.size.height >= 48)
    settings.performClick()
    composeRule.onNodeWithContentDescription("Search settings").assertIsDisplayed()
    capture("offline-settings")
    composeRule.runOnIdle { backDispatcher.onBackPressed() }
    composeRule.onNodeWithTag("sidebar-open-overview").assertIsDisplayed().performClick()
    sidebarRow("Threads").performClick()
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    composeRule.onNodeWithContentDescription("Settings").performClick()
    composeRule.onNodeWithContentDescription("Search settings").assertIsDisplayed()
    composeRule.runOnIdle { backDispatcher.onBackPressed() }
    composeRule.onNodeWithContentDescription("Show Sidebar").performClick()
    sidebarRow("Threads").assertIsSelected()
    composeRule.runOnIdle {
      model.setSidebarPageOrder(personalizedOrder)
      model.setSidebarVisiblePages(listOf("agents", "work", "home"))
    }
    assertPersisted(personalizedOrder, listOf("agents", "work", "home"))
    sidebarRow("Agents").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar-more-pages").performClick()
    composeRule.onNodeWithTag("sidebar-pages-menu").performScrollTo().performClick()
    composeRule.onNodeWithText("Reset pinned items").performScrollTo().performClick()
    // The sheet stays open to show what the reset did.
    composeRule
      .onNode(hasText("Threads") and hasAnyAncestor(isDialog()))
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Pinned"))
    composeRule.onNodeWithText("Done").performScrollTo().performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.onNodeWithTag("sidebar-more-pages").performScrollTo().performClick()
    assertDefaultRows()
    assertPersisted(listOf("home", "threads", "skills", "work"), listOf("home", "threads"))
    capture("reset-sidebar")
  }

  @Test
  @Config(qualifiers = "en-rUS-w1000dp-h1000dp-mdpi")
  fun homeSwitchesFromAnotherThreadToTheMainChat() {
    AndroidScreenshotFixture.configure(AndroidScreenshotScene.Home)
    val routing = runtime.chat.sessionRouting as MutableStateFlow<GatewaySessionRouting?>
    model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
    composeRule.setContent {
      if (mounted.value) ShellScreen(model)
    }

    fun permanentRow(label: String) = composeRule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("sidebar-permanent")))
    permanentRow(AndroidScreenshotFixture.primarySessionTitle).performClick()
    composeRule.runOnIdle { assertEquals("discord:release-planning", model.chatSessionKey.value) }
    capture("before-home-tap")
    permanentRow(AndroidScreenshotFixture.primarySessionTitle).assertIsSelected()
    permanentRow("Home").assertIsNotSelected()
    permanentRow("Threads").performClick()
    permanentRow("Threads").assertIsSelected()
    permanentRow(AndroidScreenshotFixture.primarySessionTitle).assertIsNotSelected()
    permanentRow(AndroidScreenshotFixture.primarySessionTitle).performClick()
    composeRule.runOnIdle {
      assertTrue(model.chatSessions.value.none { it.key == "agent:main:main" })
      routing.value = GatewaySessionRouting("agent:main:main", "main")
    }
    permanentRow("Home").performClick()
    composeRule.runOnIdle { assertEquals("agent:main:main", model.chatSessionKey.value) }
    permanentRow("Home").assertIsSelected()

    composeRule.runOnIdle { routing.value = null }
    permanentRow("Home").assertIsSelected()
    permanentRow(AndroidScreenshotFixture.primarySessionTitle).performClick()
    composeRule.runOnIdle { assertEquals("discord:release-planning", model.chatSessionKey.value) }
    permanentRow("Home").performClick()
    composeRule.runOnIdle {
      assertEquals("agent:main:main", model.chatSessionKey.value)
      assertNull(runtime.chat.sessionRouting.value)
      runtime.chat.onGatewayScopeChanging()
    }
    composeRule.runOnIdle { assertNull(model.homeSessionRouting.value) }
  }

  @Test
  fun childSessionsOpenFromTheirParentsDisclosure() {
    val parent = ChatSessionEntry(key = "agent:main:dashboard:release", displayName = "Release planning", updatedAtMs = 50, lastActivityAt = 50)
    val child =
      ChatSessionEntry(
        key = "agent:main:subagent:changelog",
        displayName = "Draft changelog",
        updatedAtMs = 90,
        lastActivityAt = 90,
        parentSessionKey = parent.key,
        status = "running",
        hasActiveRun = true,
      )
    val other = ChatSessionEntry(key = "agent:main:dashboard:notes", displayName = "Product notes", updatedAtMs = 40, lastActivityAt = 40)
    showSidebar(sessions = listOf(parent, child, other), activeSessionKey = other.key)
    composeRule.onNodeWithText("Recent").performClick()
    // The collapsed section announces its hidden child's work with its expansion state.
    composeRule
      .onNodeWithText("Recent")
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed, Working"))
      .performClick()

    composeRule.onNodeWithText("Release planning").assertIsDisplayed()
    composeRule.onNodeWithText("Product notes").assertIsDisplayed()
    composeRule.onNodeWithText("Draft changelog").assertDoesNotExist()
    val toggle = composeRule.onNodeWithTag("sidebar-session-children-toggle")
    toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Expand child sessions")))
    // The collapsed parent still shows that its child is working.
    composeRule
      .onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working") and
          hasAnyAncestor(hasTestTag("sidebar-session-children-toggle")),
        useUnmergedTree = true,
      ).assertExists()
    capture("child-sessions-collapsed")

    toggle.performClick()
    toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Collapse child sessions")))
    val childRow = composeRule.onNodeWithText("Draft changelog").assertIsDisplayed()

    // Unmerged titles report the text position rather than the full-width row.
    fun title(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot
    assertTrue("The child sits below its parent", title("Draft changelog").y > title("Release planning").y)
    assertTrue("The child is indented", title("Draft changelog").x > title("Release planning").x)
    assertTrue("Product notes follows the parent's children", title("Product notes").y > title("Draft changelog").y)
    capture("child-sessions-expanded")
    composeRule.onNodeWithText("Pinned").assertDoesNotExist()
    composeRule.onNodeWithText("Home").assertIsNotSelected()
    composeRule.onNodeWithText("Product notes").assertIsSelected().assertHeightIsEqualTo(48.dp)
    composeRule.onNode(hasText("Product notes") and hasText("OpenClaw")).assertDoesNotExist()
    childRow.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")).assert(!hasText("Working"))
    childRow.performClick()
    composeRule.runOnIdle { assertEquals(listOf(child.key), selectedSessions) }

    toggle.performClick()
    composeRule.onNodeWithText("Draft changelog").assertDoesNotExist()
  }

  @Test
  fun anOpenChildSessionKeepsItsPinnedParentExpandedUntilCollapsed() {
    val parent = ChatSessionEntry(key = "agent:main:dashboard:release", displayName = "Release planning", updatedAtMs = 50, lastActivityAt = 50, pinned = true)
    val child =
      ChatSessionEntry(
        key = "agent:main:subagent:changelog",
        displayName = "Draft changelog",
        updatedAtMs = 90,
        lastActivityAt = 90,
        parentSessionKey = parent.key,
      )
    prefs.setSidebarRecentExpanded(false)
    showSidebar(sessions = listOf(parent, child), activeSessionKey = child.key)
    composeRule.onNodeWithText("Draft changelog").assertIsDisplayed().assertIsSelected()
    composeRule.onNodeWithText("Pinned").performClick()
    composeRule.onNodeWithText("Pinned").assertIsSelected()
    composeRule.onNodeWithText("Recent").performClick()
    composeRule.onNodeWithText("Draft changelog").assertDoesNotExist()
    composeRule.onNodeWithText("Pinned").performClick()
    composeRule.onNodeWithTag("sidebar-session-children-toggle").performClick()
    composeRule.onNodeWithText("Draft changelog").assertDoesNotExist()
    composeRule.onNodeWithText("Release planning").assertIsSelected()
  }

  @Test
  fun collapsedFoldersOnlyReportRequestsAndChildWorkHiddenFromRecent() {
    model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
    val visible =
      (1..SIDEBAR_RECENT_FIRST_LIMIT).map {
        ChatSessionEntry(key = "agent:main:dashboard:$it", displayName = "Plan $it", updatedAtMs = 100L + it, category = "Work")
      }
    val filed = ChatSessionEntry(key = "agent:main:dashboard:filed", updatedAtMs = 1, category = "Work")
    val child = ChatSessionEntry(key = "agent:main:subagent:child", updatedAtMs = 2, parentSessionKey = filed.key, hasActiveRun = true)
    val group = ChatSessionEntry(key = "agent:main:group:plans", updatedAtMs = 3, kind = "group")
    val entry = SessionCatalogEntry("codex", "host", "thread", status = "idle", archived = false, sessionKey = "agent:main:catalog", canContinue = true)
    val catalog = SessionCatalog("codex", "Codex", listOf(SessionCatalogHost("host", "Host", true, listOf(entry))))
    ReflectionHelpers.getField<MutableStateFlow<Boolean>>(runtime, "_sessionCatalogAvailable").value = true
    ReflectionHelpers.getField<MutableStateFlow<SessionCatalogState>>(runtime, "_sessionCatalogState").value = SessionCatalogState(agentId = "main", catalogs = listOf(catalog))
    val inbox = ReflectionHelpers.getField<MutableStateFlow<GatewayExecApprovalInboxState>>(runtime, "mutableExecApprovalInbox")
    val approvals =
      listOf(visible.first().key, child.key, group.key, entry.sessionKey).mapIndexed { index, key ->
        GatewayExecApprovalSummary(
          id = "approval-$index",
          sessionKey = key,
          commandText = verbatimText("Request $index"),
          allowedDecisions = listOf("allow-once", "deny"),
          createdAtMs = index.toLong(),
          expiresAtMs = null,
        )
      }
    inbox.value = GatewayExecApprovalInboxState(approvals)
    showSidebar(sessions = visible + filed + child + group, modalDrawer = true)
    val folders = composeRule.onNodeWithText("Folders")
    composeRule.onNodeWithText("Work").performScrollTo().assertIsDisplayed()
    folders.performScrollTo().performClick()
    composeRule.onNodeWithText("Work").assertDoesNotExist()
    capture("folders-approvals")
    folders.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed, Working"))
    val onFolders = hasAnyAncestor(hasText("Folders"))
    composeRule.onNode(onFolders and hasContentDescription("3 approvals need review\nRequest 1\n+2 more")).assertIsDisplayed()
    val question =
      QuestionRecord(
        id = "ask",
        sessionKey = filed.key,
        agentId = "main",
        createdAtMs = 10,
        expiresAtMs = Long.MAX_VALUE,
        status = "pending",
        questions = listOf(Question(questionId = "q", header = "Plan", question = "Which day?", options = emptyList())),
      )
    composeRule.runOnIdle {
      inbox.value = GatewayExecApprovalInboxState()
      runtime.chat.handleGatewayEvent("question.requested", Json.encodeToString(question))
    }
    composeRule.onNode(onFolders and hasContentDescription("Waiting for answer\nWhich day?")).assertIsDisplayed()
    capture("folders-question")
    folders.performClick()
    composeRule.onNode(onFolders and hasContentDescription("Waiting for answer\nWhich day?")).assertDoesNotExist()
  }

  @Test
  fun failedRunIconUsesTheDangerColor() {
    showSidebar(sessions = listOf(ChatSessionEntry(key = "agent:main:dashboard:failed", updatedAtMs = 1, status = "failed")))
    val icon = composeRule.onNodeWithContentDescription("Run failed", useUnmergedTree = true).captureToImage().toPixelMap()
    val danger = clawColorsForTheme(dark = true, accentArgb = null).danger
    assertTrue("Failed run icon must use danger", (0 until icon.width).any { x -> (0 until icon.height).any { y -> icon[x, y] == danger } })
  }

  @Test
  fun compactDrawerFitsAgentPickerAndFooterAtDoubleFontScale() {
    showSidebar(modalDrawer = true, agents = listOf(GatewayAgentSummary("main", "Ada", null)), fontScale = 2f)
    val root =
      composeRule
        .onRoot()
        .assertWidthIsEqualTo(320.dp)
        .fetchSemanticsNode()
        .boundsInRoot
    val controls =
      listOf(
        composeRule.onNodeWithText("Ada"),
        composeRule.onNodeWithTag("sidebar-search-toggle"),
        composeRule.onNodeWithContentDescription("Filter and sort"),
        composeRule.onNodeWithContentDescription("Settings"),
        composeRule.onNodeWithTag("sidebar-gateway-control"),
        composeRule.onNodeWithTag("sidebar-new-chat"),
      )
    val bounds =
      controls.map { control ->
        val node = control.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode()
        val box = node.boundsInRoot
        assertEquals(node.size.width.toFloat(), box.width, 0.01f)
        assertEquals(node.size.height.toFloat(), box.height, 0.01f)
        assertTrue("$box must fit inside $root", root.intersect(box) == box && box.width >= 48f && box.height >= 48f)
        box
      }
    bounds.forEachIndexed { index, box -> assertFalse(bounds.drop(index + 1).any(box::overlaps)) }
    composeRule.onNodeWithContentDescription("Hide Sidebar").assertDoesNotExist()
    capture("compact-agent")
    for (label in listOf("Ada", "New chat")) {
      val layouts = mutableListOf<TextLayoutResult>()
      val text = composeRule.onNodeWithText(label, useUnmergedTree = true)
      text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      val layout = layouts.single()
      val visible = text.fetchSemanticsNode().boundsInRoot
      assertEquals(1, layout.lineCount)
      assertFalse("$label must not truncate", layout.isLineEllipsized(0))
      assertTrue("$label must fit horizontally", layout.multiParagraph.maxIntrinsicWidth <= visible.width)
      assertTrue("$label must fit vertically", layout.multiParagraph.height <= visible.height)
    }
  }

  @Test
  fun phoneDrawerReachesFiledChatsFromRecentAndSwitchesToFoldersWithoutTouchingTheirOrder() {
    val filed =
      (1..16).map { index ->
        ChatSessionEntry(key = "agent:main:dashboard:filed-$index", displayName = "Filed $index", updatedAtMs = 100L - index, lastActivityAt = 100L - index, category = "Work")
      }
    val loose = ChatSessionEntry(key = "agent:main:dashboard:loose", displayName = "Loose chat", updatedAtMs = 200, lastActivityAt = 200)
    val failed = loose.copy(key = "agent:main:dashboard:failed", displayName = "Failed chat", updatedAtMs = 150, lastActivityAt = 150, status = "failed", unread = true)
    val home = ChatSessionEntry(key = "agent:main:main", displayName = "Main chat", updatedAtMs = 300, lastActivityAt = 300)
    showSidebar(sessions = filed + loose + failed + home, activeSessionKey = filed.first().key, modalDrawer = true)
    capture("recent-first")
    composeRule.onNodeWithText("Pinned").assertDoesNotExist()
    composeRule.onNodeWithText("Main chat").assertDoesNotExist()
    composeRule.onNodeWithTag("sidebar-attention-count", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("Threads").assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Needs you: 1")))
    composeRule.onNodeWithText("Filed 1").assertIsDisplayed().assertIsSelected()

    // Fifteen conversations, then the handoff to the full list.
    composeRule.onNodeWithText("Filed 13").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Filed 14").assertDoesNotExist()
    composeRule.onNodeWithText("View all threads").performScrollTo().performClick()
    composeRule.runOnIdle { assertEquals(listOf(SidebarDestination.Threads), selections) }

    val folder = composeRule.onNodeWithText("Work").performScrollTo()
    folder.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).assert(hasText("16"))
    capture("recent-first-folders")
    val folders = composeRule.onNodeWithText("Folders").performScrollTo()
    folders.performClick()
    folder.assertDoesNotExist()
    folders.performClick()
    folder.performScrollTo().performClick()
    // The folder repeats the open chat, but only Recent marks it.
    assertEquals(1, composeRule.onAllNodes(hasText("Filed 1") and isSelected()).fetchSemanticsNodes().size)
    assertEquals(2, composeRule.onAllNodesWithText("Filed 1").fetchSemanticsNodes().size)

    val savedOrder = model.sessionGroupCatalog.value
    composeRule.onNodeWithContentDescription("Filter and sort").performClick()
    for (group in listOf("Status", "Sort", "Group by")) composeRule.onNodeWithText(group).assertExists()
    for (gone in listOf("Search sessions", "Off", "On", "Sidebar layout", "Recent first", "By folder")) composeRule.onNodeWithText(gone).assertDoesNotExist()
    composeRule.onNodeWithText("Done").performScrollTo().performClick()
    // A retired ByFolder preference saved by an older version must not trap phone users out of Recent first.
    composeRule.runOnIdle { model.setSidebarLayoutMode(SidebarLayoutMode.ByFolder) }
    composeRule.onNodeWithText("Recent").performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    composeRule.onNodeWithText("Folders").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Work").performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    composeRule.onNodeWithContentDescription("New folder").assertExists()
    composeRule.onNodeWithContentDescription("Folder actions: Work").assertExists()
    composeRule.runOnIdle {
      assertEquals(savedOrder, model.sessionGroupCatalog.value)
    }
  }

  @Test
  fun aFilteredDrawerListsItsMatchesAndLeavesTheEverydayArrangementAlone() {
    val snoozed = ChatSessionEntry(key = "agent:main:dashboard:later", displayName = "Later chat", updatedAtMs = 100, category = "Work", snoozedUntil = Long.MAX_VALUE / 2)
    val loose = ChatSessionEntry(key = "agent:main:dashboard:loose", displayName = "Loose chat", updatedAtMs = 200)
    val looseSnoozed = snoozed.copy(key = "agent:main:dashboard:loose-later", displayName = "Loose later", category = null)
    prefs.setSidebarRecentExpanded(false)
    showSidebar(sessions = listOf(snoozed, loose, looseSnoozed), activeSessionKey = loose.key, modalDrawer = true)
    composeRule.onNodeWithText("Later chat").assertDoesNotExist()

    composeRule.onNodeWithContentDescription("Filter and sort").performClick()
    composeRule.onNodeWithText("Snoozed").performClick()
    composeRule.onNodeWithText("Done").performClick()
    composeRule.waitForIdle()
    capture("filtered")
    composeRule.onNodeWithText("Later chat").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Loose later").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Loose chat").assertDoesNotExist()
    composeRule.onNodeWithText("Recent").assertDoesNotExist()
    composeRule.onNodeWithText("Ungrouped").performScrollTo().performClick()
    composeRule.onNodeWithText("Loose later").assertDoesNotExist()

    composeRule.onNodeWithContentDescription("Filter and sort, filters applied").performClick()
    composeRule.onNodeWithText("Reset").performClick()
    composeRule.onNodeWithText("Done").performClick()
    composeRule.onNodeWithText("Recent").performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    composeRule.runOnIdle { assertFalse(newPrefs().sidebarRecentExpanded.value) }
  }

  @Test
  fun aFilteredDrawerSearchesInPlaceWhileTheEverydayDrawerOpensGlobalSearch() {
    var commands = 0
    showSidebar(modalDrawer = true, onOpenCommand = { commands++ })
    composeRule.onNodeWithTag("sidebar-search-toggle").performClick()
    composeRule.runOnIdle { assertEquals(1, commands) }
    composeRule.onNodeWithTag("sidebar-search").assertDoesNotExist()
    composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Archived)) }
    composeRule.onNodeWithTag("sidebar-search-toggle").performClick()
    composeRule.onNodeWithTag("sidebar-search").assertIsDisplayed()
    composeRule.runOnIdle { assertEquals(1, commands) }
    composeRule.onNodeWithTag("sidebar-search-toggle").performClick()
    composeRule.onNodeWithTag("sidebar-search").assertDoesNotExist()
  }

  @Test
  fun aBusyRowKeepsItsTitleLineForTheTitle() {
    val now = System.currentTimeMillis()
    val title = "Improving the Android drawer"
    val parent =
      ChatSessionEntry(
        key = "agent:main:dashboard:busy",
        displayName = title,
        updatedAtMs = now - 425_000L,
        unread = true,
        status = "running",
        hasActiveRun = true,
        agentStatus = ChatSessionAgentStatus("Running tests", expiresAt = now + 600_000L),
      )
    val children = (1..3).map { ChatSessionEntry(key = "agent:main:subagent:$it", displayName = "Worker $it", updatedAtMs = now, parentSessionKey = parent.key) }
    showSidebar(sessions = children + parent, activeSessionKey = "agent:main:dashboard:other", modalDrawer = true)
    capture("busy-row")
    val layouts = mutableListOf<TextLayoutResult>()
    val text = composeRule.onNodeWithText(title, useUnmergedTree = true)
    text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    assertFalse("The whole title fits even on a 320dp screen", layouts.single().isLineEllipsized(0))
    val titleBounds = text.fetchSemanticsNode().boundsInRoot
    assertTrue("The title gets most of the row, not ${titleBounds.width}", titleBounds.width >= 220f)
    val time = composeRule.onNodeWithTag("sidebar-session-time", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("The time shares the title's line", time.center.y in titleBounds.top..titleBounds.bottom)

    val toggle = composeRule.onNodeWithTag("sidebar-session-children-toggle").assert(hasText("3"))
    val chip = toggle.fetchSemanticsNode()
    assertTrue("The child count sits under the title", chip.boundsInRoot.top >= titleBounds.bottom)
    val target = chip.touchBoundsInRoot
    assertTrue("The chip keeps a full target: $target", target.width >= 48f && target.height >= 48f)
    // Just above the painted chip still toggles it, rather than opening the chat.
    composeRule.onRoot().performTouchInput { click(Offset(chip.boundsInRoot.center.x, chip.boundsInRoot.top - 6.dp.toPx())) }
    composeRule.onNodeWithText("Worker 1").assertIsDisplayed()
    composeRule.runOnIdle { assertTrue(selectedSessions.isEmpty()) }
    capture("busy-row-expanded")
  }

  @Test
  fun aRowWithNothingToExplainKeepsItsChildCountOnTheTitleLine() {
    val now = System.currentTimeMillis()
    val parent = ChatSessionEntry(key = "agent:main:dashboard:plain", displayName = "Release", updatedAtMs = now - 425_000L, status = "running", hasActiveRun = true)
    val child = ChatSessionEntry(key = "agent:main:subagent:1", displayName = "Worker 1", updatedAtMs = now, parentSessionKey = parent.key)
    showSidebar(sessions = listOf(child, parent), activeSessionKey = "agent:main:dashboard:other", modalDrawer = true)
    capture("plain-parent-row")
    composeRule
      .onNodeWithText("Release")
      .assertHeightIsEqualTo(48.dp)
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working"))
    val title = composeRule.onNodeWithText("Release", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val chip = composeRule.onNodeWithTag("sidebar-session-children-toggle").fetchSemanticsNode()
    assertTrue("The count follows the title", chip.boundsInRoot.left >= title.right && chip.boundsInRoot.center.y in title.top..title.bottom)
    val target = chip.touchBoundsInRoot
    assertTrue("The chip keeps a full target: $target", target.width >= 48f && target.height >= 48f)
    composeRule.onNodeWithTag("sidebar-session-children-toggle").performClick()
    composeRule.onNodeWithText("Worker 1").assertIsDisplayed()
    composeRule.runOnIdle { assertTrue(selectedSessions.isEmpty()) }
  }

  @Test
  fun homeKeepsItsStatusBehindMorePages() {
    prefs.setSidebarVisiblePages(listOf("threads"))
    val home = ChatSessionEntry(key = "agent:main:main", displayName = "Main chat", updatedAtMs = 300, status = "running", hasActiveRun = true)
    showSidebar(sessions = listOf(home), modalDrawer = true)
    val working = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")
    val more = composeRule.onNodeWithTag("sidebar-more-pages")
    more.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed, Working"))
    assertEquals(1, composeRule.onAllNodes(working, useUnmergedTree = true).fetchSemanticsNodes().size)
    more.performClick()
    more.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    composeRule.onNodeWithText("Home").assert(working)
  }

  @Test
  fun moreIsSelectedOnlyWhileItHidesTheOpenPageAndFillsTheWholeRow() {
    prefs.setSidebarVisiblePages(listOf("home", "threads"))
    activeDestination.value = SidebarDestination.Skills
    showSidebar(modalDrawer = true)
    capture("more-selected")
    val more = composeRule.onNodeWithTag("sidebar-more-pages").assertIsSelected()
    val home = composeRule.onNodeWithText("Home").assertIsNotSelected()
    val moreBounds = more.fetchSemanticsNode().boundsInRoot
    val homeBounds = home.fetchSemanticsNode().boundsInRoot
    assertEquals(homeBounds.left to homeBounds.right, moreBounds.left to moreBounds.right)
    val filled = more.captureToImage().toPixelMap()
    val plain = home.captureToImage().toPixelMap()
    assertEquals("One fill across the row", filled[filled.width / 2, 4], filled[filled.width - 20, 4])
    assertTrue(filled[filled.width / 2, 4] != plain[plain.width / 2, 4])

    more.performClick().assertIsNotSelected()
    capture("more-expanded")
    composeRule.onNodeWithText("Skills").assertIsSelected()
    more.performClick().assertIsSelected()
    composeRule.runOnIdle { activeDestination.value = SidebarDestination.Home }
    more.assertIsNotSelected()
    home.assertIsSelected()
  }

  @Test
  fun sessionRowsAlignTimesWithOptionalStatusAndOnlyMarkPinsOutsidePinned() {
    val now = System.currentTimeMillis()

    fun chat(
      name: String,
      minutes: Long,
    ) = ChatSessionEntry(key = "agent:main:dashboard:$name", displayName = name, updatedAtMs = now - minutes * 60_000L - 5_000L)
    val sessions =
      listOf(
        chat("Pinned chat", 2).copy(pinned = true),
        chat("Unread chat", 61).copy(unread = true),
        chat("Parent chat", 12),
        chat("Child chat", 13).copy(parentSessionKey = "agent:main:dashboard:Parent chat"),
        chat("Filed chat", 60 * 24 * 3).copy(category = "Work", status = "failed"),
      )
    showSidebar(sessions = sessions)
    capture("session-track")
    val times = composeRule.onAllNodesWithTag("sidebar-session-time", useUnmergedTree = true).fetchSemanticsNodes()
    assertEquals(setOf("2m", "1h", "12m", "3d"), times.map { it.config[SemanticsProperties.Text].single().text }.toSet())
    assertEquals("Times end on one line", 1, times.map { it.boundsInRoot.right }.distinct().size)
    val slots = composeRule.onAllNodesWithTag("sidebar-session-slot", useUnmergedTree = true).fetchSemanticsNodes()
    assertEquals("Only unread and failed rows need indicators", 2, slots.size)
    assertEquals("Slots keep one 16dp column", setOf(16 to 16), slots.map { it.size.width to it.size.height }.toSet())
    val markedTimes =
      slots.map { slot ->
        val time = times.single { it.boundsInRoot.center.y in slot.boundsInRoot.top..slot.boundsInRoot.bottom }
        assertTrue("Indicators precede the timestamp", slot.boundsInRoot.right <= time.boundsInRoot.left)
        time.config[SemanticsProperties.Text].single().text
      }
    assertEquals(setOf("1h", "3d"), markedTimes.toSet())
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText("2m", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    assertEquals(
      "tnum",
      layouts
        .single()
        .layoutInput.style.fontFeatureSettings,
    )

    composeRule.onNodeWithText("Pinned").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Pinned", useUnmergedTree = true).assertDoesNotExist()
    // A flat list has no Pinned heading, so the row says it.
    composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(folders = false)) }
    composeRule.onNodeWithContentDescription("Pinned", useUnmergedTree = true).assertExists()
  }

  @Test
  fun rowsWithAndWithoutASessionIdShareOneTimeAndStatusTrack() {
    model.enterScreenshotFixtureMode(AndroidScreenshotScene.Home)
    val now = System.currentTimeMillis()

    fun chat(
      name: String,
      sessionId: String?,
    ) = ChatSessionEntry(key = "agent:main:dashboard:$name", displayName = name, updatedAtMs = now - 125_000L, sessionId = sessionId, status = "failed")
    val managed = listOf("Managed chat", "Managed child", "Managed catalog")
    val unmanaged = listOf("Local chat", "Local child", "Local catalog")
    val sessions =
      (managed.map { chat(it, "id-$it") } + unmanaged.map { chat(it, null) }).map { session ->
        if (session.displayName.orEmpty().endsWith("child")) session.copy(parentSessionKey = "agent:main:dashboard:Managed chat") else session
      }
    val entries =
      listOf("Managed catalog", "Local catalog", null).map { live ->
        SessionCatalogEntry("codex", "host", live ?: "Unadopted catalog", status = "idle", archived = false, sessionKey = live?.let { "agent:main:dashboard:$it" }, canContinue = true)
      }
    val catalog = SessionCatalog("codex", "Codex", listOf(SessionCatalogHost("host", "Host", true, entries)))
    ReflectionHelpers.getField<MutableStateFlow<Boolean>>(runtime, "_sessionCatalogAvailable").value = true
    ReflectionHelpers.getField<MutableStateFlow<SessionCatalogState>>(runtime, "_sessionCatalogState").value = SessionCatalogState(agentId = "main", catalogs = listOf(catalog))
    showSidebar(connected = true, sessions = sessions, activeSessionKey = "agent:main:dashboard:Managed child")
    composeRule.onNodeWithText("Codex").performScrollTo().performClick()
    capture("mixed-id-track")
    for (title in managed) assertEquals("$title can be managed", "Chat actions", actions(title).firstOrNull()?.label)
    for (title in unmanaged + "Unadopted catalog") assertActions(title)

    // Unclipped, so a row scrolled out of view still counts.
    fun track(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { it.positionInRoot.x to it.positionInRoot.x + it.size.width }
    val times = track("sidebar-session-time")
    assertEquals("Every session row shows its time", 6, times.size)
    assertEquals("Times share one track", 1, times.distinct().size)
    val slots = track("sidebar-session-slot")
    assertEquals("Only the six failed sessions show status, not the idle catalog", 6, slots.size)
    assertEquals("Status slots share one track", 1, slots.distinct().size)
  }

  @Test
  fun footerControlsKeepFullTargetsAndNewChatIsNotDrawnAsASelection() {
    showSidebar(modalDrawer = true)
    val button = composeRule.onNodeWithTag("sidebar-new-chat").assertIsDisplayed().assert(hasText("New chat"))
    val bounds = button.fetchSemanticsNode().boundsInRoot
    assertTrue("New chat touch target", bounds.height >= 48f && bounds.width >= 48f)
    val gateway = composeRule.onNodeWithTag("sidebar-gateway-control").assertIsDisplayed()
    gateway.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Offline"))
    val settings = composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    for (control in listOf(gateway, settings)) {
      control.assertHasClickAction().assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
    }
    val home =
      composeRule
        .onNodeWithText("Home")
        .assertIsSelected()
        .captureToImage()
        .toPixelMap()
    val pill = button.captureToImage().toPixelMap()
    val plain = composeRule.onNodeWithText("Threads").captureToImage().toPixelMap()
    assertTrue(home[home.width / 2, 4] != plain[plain.width / 2, 4])
    val raised = clawColorsForTheme(dark = true, accentArgb = null).surfaceRaised
    assertEquals("New chat is a raised capsule", raised.toArgb(), pill[pill.width / 2, 6].toArgb())
    assertEquals(plain[plain.width / 2, 4], pill[pill.width / 2, 0])
    button.performClick()
    composeRule.runOnIdle { assertEquals(1, newChats) }
  }

  private fun sidebarRow(label: String) = composeRule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("sidebar-drawer")))

  private fun assertDefaultRows() {
    val rows =
      listOf("Home", "Threads", "More…").map {
        sidebarRow(it)
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .positionInRoot.y
      }
    assertTrue("Home and Threads lead, with every other page behind More", rows.zipWithNext().all { (a, b) -> a < b })
    sidebarRow("Skills").assertDoesNotExist()
    sidebarRow("Overview").assertDoesNotExist()
    sidebarRow("Settings").assertDoesNotExist()
  }

  private fun newPrefs() = SecurePrefs(app, app.getSharedPreferences("sidebar-reorder-secure", Context.MODE_PRIVATE))

  @Test
  fun emptyPinnedShelfKeepsTheGatewayUpgradeHint() {
    showSidebar(connected = true)
    composeRule.onNodeWithText("Pinned").assertIsDisplayed()
    composeRule.onNodeWithText("Update the Gateway to change personal session pins.").assertIsDisplayed()
  }

  @Test
  fun metadataViewShowsPreviewResetsAndOpensThreads() {
    val session = ChatSessionEntry("chat", 100, displayName = "Test chat", projectId = "Mobile", lastMessagePreview = "An update")
    model.setSessionViewOptions(SessionViewOptions(grouping = SessionGrouping.Project, preview = true))
    showSidebar(sessions = listOf(session), fontScale = 1.5f)
    composeRule.onNodeWithText("Project · Newest first", substring = true).performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Mobile").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("An update").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Reset filters").performScrollTo().performClick()
    composeRule.runOnIdle { assertEquals(SessionViewOptions(), model.sessionViewOptions.value) }
    composeRule.onNodeWithText("An update").assertDoesNotExist()
    composeRule.onNodeWithText("View all sessions").performScrollTo().performClick()
    composeRule.runOnIdle { assertEquals(SidebarDestination.Threads, selections.last()) }
  }

  private fun showSidebar(
    connected: Boolean = false,
    sessions: List<ChatSessionEntry> = emptyList(),
    activeSessionKey: String = "main",
    modalDrawer: Boolean = false,
    agents: List<GatewayAgentSummary> = emptyList(),
    fontScale: Float = 1f,
    onOpenCommand: (() -> Unit)? = null,
  ) {
    composeRule.setContent {
      if (mounted.value) {
        inputModeManager = LocalInputModeManager.current
        DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
          ClawDesignTheme {
            OpenClawSidebar(
              viewModel = model,
              agents = agents,
              selectedAgentId = "main",
              sessions = sessions,
              activeSessionKey = activeSessionKey,
              activeDestination = activeDestination.value ?: SidebarDestination.Home.takeIf { activeSessionKey == "main" },
              connection = GatewayConnectionDisplay(connected, if (connected) "Connected" else "Offline", null),
              visible = true,
              showCloseButton = modalDrawer,
              onClose = {},
              onDragActiveChange = {},
              onNewSession = { newChats++ },
              onSelectAgent = {},
              onSelectSession = { selectedSessions += it.key },
              onSelectCatalogSession = {},
              onCreateCatalogSession = {},
              onSelectDestination = { selections += it },
              onOpenCommand = onOpenCommand,
              onOpenChat = {},
            )
          }
        }
      }
    }
  }

  private fun row(label: String) = composeRule.onNode(if (editing) hasText(label) and hasAnyAncestor(isDialog()) else hasText(label))

  private fun actions(label: String): List<CustomAccessibilityAction> = row(label).fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }

  private fun assertActions(
    label: String,
    vararg expected: String,
  ) {
    assertEquals("Available moves for $label", expected.toList(), actions(label).map { it.label })
  }

  private fun invokeMove(
    label: String,
    actionLabel: String,
  ) {
    val action = actions(label).single { it.label == actionLabel }
    composeRule.runOnIdle { assertTrue(action.action()) }
  }

  private fun assertPersisted(
    order: List<String>,
    visible: List<String>,
  ) {
    composeRule.runOnIdle {
      val reloaded = newPrefs()
      val expectedOrder = order + defaultSidebarPageOrder.filterNot(order::contains)
      assertEquals(expectedOrder, reloaded.sidebarPageOrder.value)
      assertEquals(visible, reloaded.sidebarVisiblePages.value)
      assertEquals(expectedOrder, model.sidebarPageOrder.value)
      assertEquals(visible, model.sidebarVisiblePages.value)
    }
  }

  private fun capture(
    name: String,
    dialog: Boolean = false,
  ) {
    val outputPath = System.getenv("OPENCLAW_SIDEBAR_PROOF_DIR") ?: return
    val directory = File(outputPath).apply { mkdirs() }
    val root = if (dialog) composeRule.onNode(isDialog()) else composeRule.onRoot()
    File(directory, "$name.png").outputStream().use {
      check(root.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
    }
    File(directory, "$name-semantics.txt").writeText(root.printToString())
  }
}
