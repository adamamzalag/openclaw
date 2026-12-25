package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.ChatNotificationSettings
import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.GatewayConnectionHandoff
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.SessionCatalog
import ai.openclaw.app.SessionCatalogEntry
import ai.openclaw.app.SessionCatalogHost
import ai.openclaw.app.SessionCatalogState
import ai.openclaw.app.chat.ChatCacheScope
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.drainWithMainLooper
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.gateway.GatewayRegistryEntryKind
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.content.Context
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/** Manages sessions from the production sidebar and checks the exact Gateway requests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w320dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidebarSessionActionsTest {
  @get:Rule val composeRule = createComposeRule()
  private val restoration by lazy { StateRestorationTester(composeRule) }
  private val models = ViewModelStore()
  private val mounted = mutableStateOf(true)
  private val visible = mutableStateOf(true)
  private val modalDrawer = mutableStateOf(false)
  private val release = ChatSessionEntry(key = "agent:main:dashboard:release", displayName = "Release planning", updatedAtMs = 50, lastActivityAt = 50, sessionId = "release-1", ownerAgentId = "main")
  private val notes = ChatSessionEntry(key = "agent:main:dashboard:notes", displayName = "Product notes", updatedAtMs = 40, lastActivityAt = 40, sessionId = "notes-1", ownerAgentId = "main")
  private val sessions = mutableStateOf(listOf(release, notes))
  private val selected = mutableListOf<String>()
  private val drags = mutableListOf<Boolean>()
  private val haptics = mutableListOf<HapticFeedbackType>()
  private val hapticRecorder =
    object : HapticFeedback {
      override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        haptics += hapticFeedbackType
      }
    }
  private val requests = ConcurrentLinkedQueue<Pair<String, JsonObject>>()
  private lateinit var app: NodeApp
  private lateinit var runtime: NodeRuntime
  private lateinit var prefs: SecurePrefs
  private var previousScale: String? = null

  /** The sheet of a chat's actions, which always offers one of these two. */
  private val actionSheet = isDialog() and hasAnyDescendant(hasText("Archive") or hasText("Unarchive"))
  private val destinations = mutableListOf<SidebarDestination>()
  private var chatOpened = 0
  private var folderMethods = emptySet<String>()

  /** Identifies the fixture's current socket; a lease belongs to the one it was captured on. */
  private var socket = 0

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    previousScale = Settings.Global.getString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    prefs = SecurePrefs(app, app.getSharedPreferences("sidebar-actions-${UUID.randomUUID()}", Context.MODE_PRIVATE))
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    drainWithMainLooper { runtime.chat.sessions.first { it.isNotEmpty() } }
    val original = ReflectionHelpers.getField<suspend (String, String?) -> String>(runtime.chat, "requestGateway")
    val request: suspend (String, String?) -> String = { method, params ->
      if (method == "sessions.patch" || method == "sessions.delete" || method == "sessions.create") {
        requests.add(method to Json.parseToJsonElement(requireNotNull(params)).jsonObject)
        if (method == "sessions.create") """{"key":"agent:main:dashboard:created"}""" else """{"deleted":true}"""
      } else {
        original(method, params)
      }
    }
    val scopedRequest: suspend (String, String, String?) -> String = { _, method, params -> request(method, params) }
    val lease: (ChatCacheScope?) -> GatewaySession.RequestLease = {
      val own = socket
      GatewaySession.RequestLease(
        "fixture",
        isCurrentImpl = { own == socket },
        advertisedMethods = folderMethods,
        operatorScopes = listOf("operator.write"),
        advertisedCapabilities = setOf("personal-session-pins"),
      ) { method, params, _, enqueue ->
        enqueue {}
        request(method, params)
      }
    }
    ReflectionHelpers.setField(runtime.chat, "requestGateway", request)
    ReflectionHelpers.setField(runtime.chat, "requestGatewayForGateway", scopedRequest)
    ReflectionHelpers.setField(runtime.chat, "captureRequestLease", lease)
    runtimeFlow<PersonalSessionPinAccess>("personalSessionPinAccessState").value = PersonalSessionPinAccess.Verified(ownSessionsOnly = false)
    val model = MainViewModel(app, prefs, SavedStateHandle()).also { models.put("sidebar", it) }
    ReflectionHelpers.getField<MutableStateFlow<NodeRuntime?>>(model, "runtimeRef").value = runtime
    restoration.setContent {
      if (mounted.value) {
        CompositionLocalProvider(LocalHapticFeedback provides hapticRecorder) {
          ClawDesignTheme {
            OpenClawSidebar(
              viewModel = model,
              agents = emptyList(),
              selectedAgentId = "main",
              sessions = sessions.value,
              activeSessionKey = notes.key,
              activeDestination = SidebarDestination.Home,
              connection = GatewayConnectionDisplay(true, "Connected", null),
              visible = visible.value,
              showCloseButton = modalDrawer.value,
              onClose = {},
              onDragActiveChange = { drags += it },
              onNewSession = {},
              onSelectAgent = {},
              onSelectSession = { selected += it.key },
              onSelectCatalogSession = {},
              onCreateCatalogSession = {},
              onSelectDestination = { destinations += it },
              onOpenChat = { chatOpened += 1 },
            )
          }
        }
      }
    }
  }

  @After
  fun tearDown() {
    composeRule.runOnIdle { mounted.value = false }
    models.clear()
    try {
      closeNodeRuntimeTestFixture(runtime)
    } finally {
      Settings.Global.putString(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
    }
  }

  @Test
  fun directActionsPatchTheRowWithoutOpeningIt() {
    openMenu()
    composeRule.onNodeWithText("Delete…").assertDoesNotExist()
    choose("Mark as unread")
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","unread":true}""")
    openMenu()
    choose("Pin")
    assertRequest("""{"key":"${release.key}","agentId":"main","pinned":true}""")
    openMenu()
    choose("Archive")
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","archived":true}""")
    composeRule.runOnIdle { assertTrue("Managing a row must not open it", selected.isEmpty()) }
  }

  /** Folder edits are refused unless the Gateway they were opened on is still the active one. */
  private fun enableFolders(method: String) {
    folderMethods = setOf(method)
    val gateway = AndroidScreenshotFixture.gatewayId
    // The live controller reads this revision from the runtime; the screenshot one leaves it at zero.
    val revision: () -> Long = { runtime.gatewayCatalogRevision.value }
    ReflectionHelpers.setField(runtime.chat, "currentGatewayCatalogRevision", revision)
    composeRule.runOnIdle {
      prefs.gatewayRegistry.upsert(GatewayRegistryEntry(gateway, GatewayRegistryEntryKind.MANUAL, gateway))
      prefs.gatewayRegistry.setActive(gateway)
    }
    composeRule.waitForIdle()
  }

  @Test
  fun moveToFolderFilesTheRowFromItsOwnMenu() {
    enableFolders("sessions.patch")
    composeRule.runOnIdle { publishRoster(notes.copy(category = "Work")) }
    openMenu()
    choose("Move to folder")
    composeRule.onNode(isDialog()).assertIsDisplayed()
    composeRule.onNode(hasText("Work") and hasAnyAncestor(isDialog())).performClick()
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","category":"Work"}""")
    composeRule.runOnIdle { assertTrue(selected.isEmpty()) }
  }

  @Test
  fun aReplacementSessionCannotInheritAnOpenFolderPicker() {
    enableFolders("sessions.patch")
    composeRule.runOnIdle { publishRoster(notes.copy(category = "Work")) }
    openMenu()
    choose("Move to folder")
    pressBeforeTheNextFrame(hasText("Work") and hasAnyAncestor(isDialog())) { publishRoster(release.copy(sessionId = "release-2")) }
    assertStaleMoveRefused()
  }

  @Test
  fun movingToANewFolderKeepsThePickedSessionAcrossRestoration() {
    enableFolders("sessions.patch")
    nameANewFolderForRelease("Launch")
    composeRule.onNodeWithText("Create").performClick()
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","category":"Launch"}""")
  }

  @Test
  fun aReplacementSessionCannotInheritARestoredNewFolderDialog() {
    enableFolders("sessions.patch")
    nameANewFolderForRelease("Launch")
    pressBeforeTheNextFrame(hasText("Create")) { publishRoster(release.copy(sessionId = "release-2")) }
    assertStaleMoveRefused()
    assertTrue("A refused move must not leave its folder behind", "Launch" !in prefs.sessionCustomGroups.value)
  }

  /** The dialog is saved and restored between picking the session and naming its folder. */
  private fun nameANewFolderForRelease(name: String) {
    openMenu()
    choose("Move to folder")
    composeRule.onNode(hasText("New folder") and hasAnyAncestor(isDialog())).performClick()
    restoration.emulateSavedInstanceStateRestore()
    composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(name)
  }

  private fun assertStaleMoveRefused() {
    composeRule.waitUntil(10_000) { ShadowToast.getTextOfLatestToast() == "This conversation is no longer available. Reopen it and try again." }
    assertTrue(requests.isEmpty())
  }

  @Test
  fun aSessionListedInRecentAndItsFolderOpensOnlyTheTappedMenu() {
    val child = ChatSessionEntry(key = "agent:main:subagent:changelog", displayName = "Draft changelog", updatedAtMs = 90, sessionId = "changelog-1", ownerAgentId = "main", parentSessionKey = release.key)
    composeRule.runOnIdle {
      mounted.value = false
      modalDrawer.value = true
      sessions.value = listOf(release.copy(category = "Work"), child, notes)
    }
    composeRule.runOnIdle { mounted.value = true }
    composeRule.onNodeWithText("Work").performScrollTo().performClick()
    composeRule.onAllNodesWithTag("sidebar-session-children-toggle")[0].performScrollTo().performClick()
    for ((title, session) in listOf("Release planning" to release, "Draft changelog" to child)) {
      val rows = composeRule.onAllNodesWithText(title)
      assertEquals("$title is listed in Recent and in Work", 2, rows.fetchSemanticsNodes().size)
      for (occurrence in 0..1) {
        rows[occurrence].performScrollTo().performTouchInput { longClick() }
        assertEquals("$title, occurrence $occurrence", 1, composeRule.onAllNodes(actionSheet).fetchSemanticsNodes().size)
        choose("Mark as unread")
        assertRequest("""{"key":"${session.key}","agentId":"main","expectedSessionId":"${session.sessionId}","unread":true}""")
      }
    }
  }

  @Test
  fun newChatInFolderOpensThatChatInsteadOfHome() {
    enableFolders("sessions.create")
    composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(category = "Work")) }
    composeRule.onNodeWithContentDescription("Folder actions: Work").performScrollTo().performClick()
    choose("New chat in folder")
    composeRule.waitUntil(10_000) { chatOpened == 1 }
    val create = requests.single { it.first == "sessions.create" }.second
    assertEquals("Work", create.getValue("category").jsonPrimitive.content)
    composeRule.runOnIdle {
      assertEquals("agent:main:dashboard:created", runtime.chat.sessionKey.value)
      // Home routes to the main chat, which would leave the chat just created.
      assertTrue(destinations.isEmpty())
    }
  }

  @Test
  fun muteAlertsTogglesOnlyThisChatInTheCapturedScope() {
    val scope = ChatNotificationScope("fixture", "adam")
    publishAlertSettings(scope, mutedSessionKeys = setOf(notes.key))
    openMenu()
    composeRule.onNodeWithText("Unmute alerts").assertDoesNotExist()
    choose("Mute alerts")
    composeRule.waitUntil(10_000) { mutedKeys(scope) == setOf(notes.key, release.key) }
    openMenu()
    composeRule.onNodeWithText("Mute alerts").assertDoesNotExist()
    choose("Unmute alerts")
    composeRule.waitUntil(10_000) { mutedKeys(scope) == setOf(notes.key) }
    composeRule.runOnIdle { assertTrue(selected.isEmpty()) }
    assertTrue("Muting stays on this phone", requests.isEmpty())
  }

  @Test
  fun muteAlertsStaysHiddenWithoutThisGatewaysSettings() {
    val alerts = runtimeFlow<ChatNotificationSettings?>("chatNotificationSettingsState")
    val unavailable = listOf(null, ChatNotificationSettings(ChatNotificationScope("gateway-b", "adam"), ChatNotificationPreferences(mutedSessionKeys = setOf(release.key))))
    for (settings in unavailable) {
      composeRule.runOnIdle { alerts.value = settings }
      openMenu()
      composeRule.onNodeWithText("Mute alerts").assertDoesNotExist()
      composeRule.onNodeWithText("Unmute alerts").assertDoesNotExist()
      choose("Mark as unread")
      assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","unread":true}""")
    }
    publishAlertSettings(ChatNotificationScope("fixture", "adam"))
    composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(archived = true)) }
    openMenu("Product notes")
    composeRule.onNodeWithText("Mute alerts").assertDoesNotExist()
    composeRule.onNodeWithText("Unmute alerts").assertDoesNotExist()
  }

  @Test
  fun muteAlertsCannotReachAnotherProfileOrGateway() {
    val scope = ChatNotificationScope("fixture", "adam")
    for (replacement in listOf(ChatNotificationScope("fixture", "or"), ChatNotificationScope("gateway-b", "adam"))) {
      publishAlertSettings(scope)
      openMenu()
      confirmBeforeTheNextFrame("Mute alerts") {
        runtimeFlow<ChatNotificationSettings?>("chatNotificationSettingsState").value = ChatNotificationSettings(replacement, ChatNotificationPreferences())
      }
      composeRule.onNode(actionSheet).assertDoesNotExist()
      assertEquals(emptySet<String>(), mutedKeys(scope))
      assertEquals(emptySet<String>(), mutedKeys(replacement))
    }
  }

  @Test
  fun renameAndSnoozeOpenAfterTheMenuCloses() {
    openMenu()
    choose("Rename…")
    composeRule.onNode(isDialog()).assertIsDisplayed()
    composeRule.onNode(hasSetTextAction()).performTextReplacement("  Launch plan ")
    composeRule.onNodeWithText("Rename").performClick()
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","label":"Launch plan"}""")

    openMenu()
    choose("Snooze")
    val before = System.currentTimeMillis()
    composeRule.onNodeWithText("In 1 hour", substring = true).performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    composeRule.waitUntil(10_000) { requests.isNotEmpty() }
    val snooze = requests.single().second
    assertEquals(setOf("key", "agentId", "expectedSessionId", "snoozedUntil"), snooze.keys)
    assertTrue(snooze.getValue("snoozedUntil").toString().toLong() <= before + 3_600_000)
    composeRule.runOnIdle { assertTrue(selected.isEmpty()) }
  }

  @Test
  fun archivedRowDeletesOnlyAfterConfirmation() {
    // The active session stays listed after it is archived.
    composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(archived = true)) }
    openMenu("Product notes")
    composeRule.onNodeWithText("Archive").assertDoesNotExist()
    choose("Delete…")
    assertTrue(requests.isEmpty())
    composeRule.onNodeWithText("Delete").performClick()
    composeRule.waitUntil(10_000) { requests.isNotEmpty() }
    assertEquals("sessions.delete", requests.single().first)
    assertRequest("""{"key":"${notes.key}","agentId":"main","deleteTranscript":true,"archivedOnly":true,"expectedSessionId":"notes-1"}""")
  }

  @Test
  fun anotherArchivedSessionReusingTheKeyRejectsAnOpenDeleteConfirmation() {
    composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(archived = true)) }
    openMenu("Product notes")
    choose("Delete…")
    confirmBeforeTheNextFrame("Delete") { publishRoster(notes.copy(sessionId = "notes-2", archived = true)) }
    assertTrue(requests.isEmpty())
  }

  @Test
  fun anOpenDialogCannotReachAnotherConnectionOrOwner() {
    prefs.gatewayRegistry.upsert(GatewayRegistryEntry("gateway-b", GatewayRegistryEntryKind.MANUAL, "Other gateway"))
    val changes =
      listOf<Pair<String, () -> Unit>>(
        "reconnected socket" to { socket += 1 },
        "new hello" to { runtimeFlow<Long>("gatewayMethodsEpoch").value += 1 },
        "gateway handoff" to { runtimeFlow<GatewayConnectionHandoff>("gatewayConnectionHandoffState").value = GatewayConnectionHandoff(pending = true) },
        "gateway switch" to { prefs.gatewayRegistry.setActive("gateway-b") },
        "agent switch" to { runtime.chat.switchSession("agent:other:main") },
        "lost write access" to { runtimeFlow<List<String>>("_operatorScopes").value = listOf("operator.read") },
      )
    val originalSession = runtime.chat.sessionKey.value
    val originalScopes = runtime.operatorScopes.value
    val dialogs = listOf("Rename…" to "Rename", "Snooze" to "In 1 hour", "Delete…" to "Delete")
    for ((name, change) in changes) {
      for ((action, confirm) in dialogs) {
        composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(archived = action == "Delete…")) }
        openMenu("Product notes")
        choose(action)
        composeRule.onNode(isDialog()).assertIsDisplayed()
        confirmBeforeTheNextFrame(confirm, change)
        assertTrue("$name must block $confirm", requests.isEmpty())
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.runOnIdle {
          runtimeFlow<GatewayConnectionHandoff>("gatewayConnectionHandoffState").value = GatewayConnectionHandoff()
          runtimeFlow<List<String>>("_operatorScopes").value = originalScopes
          prefs.gatewayRegistry.setActive(null)
          runtime.chat.switchSession(originalSession)
        }
        composeRule.waitForIdle()
      }
    }
  }

  @Test
  fun aRenderedRowTheRosterHasReplacedCannotBeManaged() {
    composeRule.runOnIdle { publishRoster(release.copy(sessionId = "release-2")) }
    hold("Release planning")
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.runOnIdle { publishRoster(release.copy(ownerAgentId = "other")) }
    hold("Release planning")
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.runOnIdle { publishRoster(release) }
    openMenu()
    assertTrue(requests.isEmpty())
  }

  @Test
  fun anUnarchivedSessionRejectsAnOpenDeleteConfirmation() {
    composeRule.runOnIdle { sessions.value = listOf(release, notes.copy(archived = true)) }
    openMenu("Product notes")
    choose("Delete…")
    composeRule.runOnIdle { sessions.value = listOf(release, notes) }
    composeRule.onNodeWithText("Delete").performClick()
    composeRule.waitForIdle()
    assertTrue(requests.isEmpty())
  }

  @Test
  fun staleTargetsCloseTheMenu() {
    val changes =
      listOf<Pair<String, () -> Unit>>(
        "replaced session" to { sessions.value = listOf(release.copy(sessionId = "release-2"), notes) },
        "removed session" to { sessions.value = listOf(notes) },
        "new connection" to { runtimeFlow<Long>("gatewayMethodsEpoch").value += 1 },
        "gateway handoff" to { runtimeFlow<GatewayConnectionHandoff>("gatewayConnectionHandoffState").value = GatewayConnectionHandoff(pending = true) },
        "hidden drawer" to { visible.value = false },
      )
    for ((name, change) in changes) {
      openMenu()
      composeRule.runOnIdle { change() }
      composeRule.waitForIdle()
      assertEquals("$name must close the menu", 0, composeRule.onAllNodes(actionSheet).fetchSemanticsNodes().size)
      composeRule.runOnIdle {
        sessions.value = listOf(release, notes)
        runtimeFlow<GatewayConnectionHandoff>("gatewayConnectionHandoffState").value = GatewayConnectionHandoff()
        visible.value = true
      }
    }
  }

  @Test
  fun aTapBeforeTheNextFrameCannotReachAnotherConnection() {
    val changes =
      listOf<() -> Unit>(
        { runtimeFlow<Long>("gatewayMethodsEpoch").value += 1 },
        { runtimeFlow<GatewayConnectionHandoff>("gatewayConnectionHandoffState").value = GatewayConnectionHandoff(pending = true) },
      )
    for (change in changes) {
      openMenu()
      val archive =
        requireNotNull(
          composeRule
            .onNodeWithText("Archive")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .action,
        )
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnUiThread { change() }
      shadowOf(Looper.getMainLooper()).idle()
      composeRule.runOnUiThread { archive() }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()
      assertTrue(requests.isEmpty())
      composeRule.onNode(actionSheet).assertDoesNotExist()
    }
  }

  @Test
  fun backDismissesOnlyTheMenu() {
    openMenu()
    composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.onNodeWithText("Release planning").assertIsDisplayed()
    assertTrue(requests.isEmpty())
  }

  @Test
  fun theWholeRowOpensItsChatOnATapAndItsActionsOnAHold() {
    composeRule.onNodeWithContentDescription("Actions for Release planning").assertDoesNotExist()
    val row = composeRule.onNodeWithText("Release planning").performScrollTo()
    // Where the actions button used to be.
    row.performTouchInput { click(centerRight - Offset(2.dp.toPx(), 0f)) }
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.runOnIdle { assertEquals(listOf(release.key), selected) }
    row.performTouchInput { longClick(centerRight - Offset(2.dp.toPx(), 0f)) }
    composeRule.onNode(actionSheet).assertIsDisplayed()
    composeRule.runOnIdle { assertEquals(listOf(release.key), selected) }
  }

  @Test
  fun aRowThatCannotBeDraggedOpensItsActionsWhileStillHeld() {
    val child = ChatSessionEntry(key = "agent:main:subagent:changelog", displayName = "Draft changelog", updatedAtMs = 90, sessionId = "changelog-1", ownerAgentId = "main", parentSessionKey = release.key)
    composeRule.runOnIdle { sessions.value = listOf(release, child, notes) }
    composeRule.onNodeWithTag("sidebar-session-children-toggle").performScrollTo().performClick()
    // The open sheet repeats the chat's title.
    val row = composeRule.onNode(hasText("Draft changelog") and !hasAnyAncestor(isDialog())).performScrollTo()
    composeRule.runOnIdle { haptics.clear() }
    row.performTouchInput { down(center) }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.onNode(actionSheet).assertIsDisplayed()
    composeRule.runOnIdle { assertEquals(listOf(HapticFeedbackType.LongPress), haptics) }
    row.performTouchInput {
      moveBy(Offset(0f, -60.dp.toPx()))
      up()
    }
    composeRule.onNode(actionSheet).assertIsDisplayed()
    composeRule.runOnIdle {
      assertTrue("Releasing the hold must not open the chat", selected.isEmpty())
      assertTrue("A child row never lifts", drags.isEmpty())
    }
    choose("Mark as unread")
    assertRequest("""{"key":"${child.key}","agentId":"main","expectedSessionId":"changelog-1","unread":true}""")
  }

  @Test
  fun holdingARowOpensItsActionsWithoutOpeningOrDraggingIt() {
    // A finger is never perfectly still, so movement up to 8dp is still a hold.
    for (wobble in listOf(0f, 8f)) {
      composeRule.onNodeWithText("Release planning").performScrollTo().performTouchInput {
        down(center)
      }
      // Only the clock turns a still finger into a hold; no pointer event marks it.
      composeRule.mainClock.advanceTimeBy(1_000)
      if (wobble > 0f) composeRule.onRoot().performTouchInput { moveBy(Offset(0f, -wobble.dp.toPx())) }
      composeRule.onNode(actionSheet).assertDoesNotExist()
      composeRule.onRoot().performTouchInput { up() }
      composeRule.onNode(actionSheet).assertIsDisplayed()
      choose("Mark as unread")
      assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","unread":true}""")
    }
    composeRule.runOnIdle {
      assertTrue("Holding a row must not open it", selected.isEmpty())
      assertTrue("Holding a row must not lift it", drags.isEmpty())
    }
  }

  @Test
  fun movingAHeldRowPastTheSlopDragsToPinAndNeverOpensTheSheet() {
    composeRule.onNodeWithText("Release planning").performScrollTo().performTouchInput {
      down(center)
      advanceEventTime(viewConfiguration.longPressTimeoutMillis + 1L)
      moveBy(Offset(0f, -8.dp.toPx()))
    }
    composeRule.runOnIdle { assertTrue("The drag waits for more than 8dp", drags.isEmpty()) }
    composeRule.onRoot().performTouchInput { moveBy(Offset(0f, -1.dp.toPx())) }
    composeRule.runOnIdle { assertEquals(listOf(true), drags) }
    composeRule.onRoot().performTouchInput { moveBy(Offset(0f, -51.dp.toPx())) }
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.onRoot().performTouchInput { up() }
    assertRequest("""{"key":"${release.key}","agentId":"main","pinned":true}""")
    composeRule.onNode(actionSheet).assertDoesNotExist()
    composeRule.runOnIdle { assertEquals(listOf(true, false), drags) }

    // A drag that ends short of pinning changes nothing, and is not a hold either.
    composeRule.onNodeWithText("Release planning").performTouchInput {
      down(center)
      advanceEventTime(viewConfiguration.longPressTimeoutMillis + 1L)
      moveBy(Offset(0f, -20.dp.toPx()))
      up()
    }
    composeRule.onNode(actionSheet).assertDoesNotExist()
    assertTrue(requests.isEmpty())
  }

  /** A row offers alerts only for the active Gateway, which the fixture's lease calls "fixture". */
  private fun activateFixtureGateway() {
    composeRule.runOnIdle {
      prefs.gatewayRegistry.upsert(GatewayRegistryEntry("fixture", GatewayRegistryEntryKind.MANUAL, "fixture"))
      prefs.gatewayRegistry.setActive("fixture")
    }
    composeRule.waitForIdle()
  }

  @Test
  fun talkBackOffersTheSheetsActionsOnTheRowItself() {
    activateFixtureGateway()
    val scope = ChatNotificationScope("fixture", "adam")
    publishAlertSettings(scope)
    val offered = listOf("Pin", "Snooze", "Mark as unread", "Mute alerts", "Move to folder", "Rename…", "Archive")
    assertEquals(listOf("Chat actions") + offered, rowActions("Release planning").map { it.label })
    openMenu()
    for (label in offered) composeRule.onNode(hasText(label) and hasAnyAncestor(actionSheet)).assertExists()
    composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }

    composeRule.onNodeWithText("Release planning").performSemanticsAction(SemanticsActions.OnLongClick) { it() }
    composeRule.onNode(actionSheet).assertIsDisplayed()
    choose("Pin")
    assertRequest("""{"key":"${release.key}","agentId":"main","pinned":true}""")

    runRowAction("Chat actions")
    composeRule.onNode(actionSheet).assertIsDisplayed()
    choose("Mark as unread")
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","unread":true}""")

    runRowAction("Archive")
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","archived":true}""")
    runRowAction("Mute alerts")
    composeRule.waitUntil(10_000) { mutedKeys(scope) == setOf(release.key) }
    runRowAction("Rename…")
    composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).assertIsDisplayed()
    composeRule.runOnIdle { assertTrue(selected.isEmpty()) }
  }

  @Test
  fun aTalkBackActionCannotReachAnotherProfileOrAReplacedSession() {
    activateFixtureGateway()
    val scope = ChatNotificationScope("fixture", "adam")
    val other = ChatNotificationScope("fixture", "or")
    publishAlertSettings(scope)
    val mute = rowActions("Release planning").single { it.label == "Mute alerts" }.action
    publishAlertSettings(other)
    composeRule.runOnIdle { mute() }
    composeRule.waitForIdle()
    assertEquals(emptySet<String>(), mutedKeys(scope) + mutedKeys(other))

    val archive = rowActions("Release planning").single { it.label == "Archive" }.action
    composeRule.runOnIdle {
      publishRoster(release.copy(sessionId = "release-2"))
      archive()
    }
    composeRule.waitForIdle()
    assertTrue(requests.isEmpty())
  }

  @Test
  fun rowsWithoutWriteAccessOfferNoActionsByAnyRoute() {
    composeRule.runOnIdle { runtimeFlow<List<String>>("_operatorScopes").value = listOf("operator.read") }
    val row = composeRule.onNodeWithText("Release planning").performScrollTo()
    assertTrue(rowActions("Release planning").isEmpty())
    assertTrue(SemanticsActions.OnLongClick !in row.fetchSemanticsNode().config)
    row.performTouchInput {
      down(center)
      advanceEventTime(viewConfiguration.longPressTimeoutMillis + 1L)
      up()
    }
    composeRule.onNode(actionSheet).assertDoesNotExist()
  }

  @Test
  fun folderSheetAsksBeforeDeletingAndThePickerMarksTheCurrentFolder() {
    enableFolders("sessions.patch")
    composeRule.runOnIdle { publishRoster(notes.copy(category = "Work")) }
    composeRule.runOnIdle { sessions.value = listOf(release.copy(category = "Work"), notes) }
    composeRule.onNodeWithContentDescription("Folder actions: Work").performScrollTo().performClick()
    for (label in listOf("New chat in folder", "Rename", "Delete folder")) {
      composeRule.onNode(hasText(label) and hasAnyAncestor(isDialog())).assertIsDisplayed()
    }
    composeRule.onNodeWithText("Delete folder").performClick()
    composeRule.onNodeWithText("Delete folder?").assertIsDisplayed()
    composeRule.onNodeWithText("Cancel").performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertTrue(requests.isEmpty())

    composeRule.runOnIdle { publishRoster(release.copy(category = "Work")) }
    openMenu()
    choose("Move to folder")
    composeRule.onNode(hasText("Work") and hasAnyAncestor(isDialog())).assertIsSelected().performClick()
    composeRule.onNode(isDialog()).assertDoesNotExist()
    assertTrue("Choosing the current folder changes nothing", requests.isEmpty())
  }

  @Test
  fun childDisclosureStaysSeparateFromItsParentsActions() {
    val child = ChatSessionEntry(key = "agent:main:subagent:changelog", displayName = "Draft changelog", updatedAtMs = 90, sessionId = "changelog-1", ownerAgentId = "main", parentSessionKey = release.key)
    composeRule.runOnIdle { sessions.value = listOf(release, child, notes) }
    composeRule.onNodeWithTag("sidebar-session-children-toggle").performScrollTo().performClick()
    composeRule.onNode(actionSheet).assertDoesNotExist()
    openMenu("Draft changelog")
    choose("Mark as unread")
    assertRequest("""{"key":"${child.key}","agentId":"main","expectedSessionId":"changelog-1","unread":true}""")
    composeRule.runOnIdle { assertTrue(selected.isEmpty()) }
  }

  @Test
  fun onlyDurableRowsOfferActionsAndReadOnlyAccessRemovesThem() {
    composeRule.runOnIdle { sessions.value = listOf(release.copy(sessionId = null), notes) }
    composeRule.onNodeWithText("Release planning").assertIsDisplayed()
    assertTrue(rowActions("Release planning").isEmpty())
    hold("Release planning")
    composeRule.onNode(actionSheet).assertDoesNotExist()
    assertEquals("Chat actions", rowActions("Product notes").first().label)
    composeRule.runOnIdle { runtimeFlow<List<String>>("_operatorScopes").value = listOf("operator.read") }
    assertTrue(rowActions("Product notes").isEmpty())
  }

  @Test
  fun catalogRowsOfferActionsOnlyForTheirLiveSession() {
    fun catalogEntry(
      threadId: String,
      sessionKey: String?,
    ) = SessionCatalogEntry(
      catalogId = "codex",
      hostId = "desktop",
      threadId = threadId,
      name = threadId,
      cwd = "/work/project",
      status = "idle",
      recencyAt = 1.0,
      archived = false,
      sessionKey = sessionKey,
      canContinue = true,
    )
    composeRule.runOnIdle {
      runtimeFlow<Boolean>("_sessionCatalogAvailable").value = true
      runtimeFlow<SessionCatalogState>("_sessionCatalogState").value =
        SessionCatalogState(
          agentId = "main",
          catalogs =
            listOf(
              SessionCatalog(
                id = "codex",
                label = "Codex",
                hosts =
                  listOf(
                    SessionCatalogHost(
                      hostId = "desktop",
                      label = "Desktop",
                      connected = true,
                      sessions = listOf(catalogEntry("adopted", release.key), catalogEntry("Locator only", null)),
                      nextCursor = null,
                      errorText = null,
                    ),
                  ),
              ),
            ),
        )
    }
    composeRule.onNodeWithText("Codex").performScrollTo().performClick()
    composeRule.onNodeWithText("Locator only").performScrollTo().assertIsDisplayed()
    assertTrue(rowActions("Locator only").isEmpty())
    openMenu()
    choose("Archive")
    assertRequest("""{"key":"${release.key}","agentId":"main","expectedSessionId":"release-1","archived":true}""")
  }

  /** Presses a control that is still on screen after [change], before Compose can react to it. */
  private fun confirmBeforeTheNextFrame(
    label: String,
    change: () -> Unit,
  ) = pressBeforeTheNextFrame(hasText(label, substring = label == "In 1 hour"), change)

  private fun pressBeforeTheNextFrame(
    control: SemanticsMatcher,
    change: () -> Unit,
  ) {
    val press =
      requireNotNull(
        composeRule
          .onNode(control)
          .fetchSemanticsNode()
          .config[SemanticsActions.OnClick]
          .action,
      )
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      change()
      press()
    }
    shadowOf(Looper.getMainLooper()).idle()
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
  }

  private fun publishRoster(session: ChatSessionEntry) {
    ReflectionHelpers.callInstanceMethod<Unit>(
      runtime.chat,
      "publishSessions",
      ClassParameter.from(List::class.java, listOf(session)),
      ClassParameter.from(Boolean::class.javaPrimitiveType, false),
    )
  }

  private fun publishAlertSettings(
    scope: ChatNotificationScope,
    mutedSessionKeys: Set<String> = emptySet(),
  ) {
    composeRule.runOnIdle {
      runtimeFlow<ChatNotificationSettings?>("chatNotificationSettingsState").value =
        ChatNotificationSettings(scope, ChatNotificationPreferences(mutedSessionKeys = mutedSessionKeys))
    }
    composeRule.waitForIdle()
  }

  private fun mutedKeys(scope: ChatNotificationScope): Set<String> = prefs.loadChatNotificationPreferences(scope).mutedSessionKeys

  private fun <T> runtimeFlow(name: String): MutableStateFlow<T> = ReflectionHelpers.getField(runtime, name)

  private fun openMenu(title: String = "Release planning") {
    hold(title)
    composeRule.onNode(actionSheet).assertIsDisplayed()
  }

  private fun hold(title: String) {
    composeRule.onNodeWithText(title).performScrollTo().performTouchInput { longClick() }
  }

  private fun rowActions(title: String): List<CustomAccessibilityAction> =
    composeRule
      .onNodeWithText(title)
      .fetchSemanticsNode()
      .config
      .getOrNull(SemanticsActions.CustomActions)
      .orEmpty()

  private fun runRowAction(label: String) {
    val action = rowActions("Release planning").single { it.label == label }.action
    composeRule.runOnIdle { assertTrue(action()) }
  }

  private fun choose(label: String) {
    composeRule.onNodeWithText(label).performClick()
    composeRule.onNode(actionSheet).assertDoesNotExist()
  }

  private fun assertRequest(expected: String) {
    composeRule.waitUntil(10_000) { requests.isNotEmpty() }
    assertEquals(Json.parseToJsonElement(expected).jsonObject, requests.single().second)
    requests.clear()
  }
}
