package ai.openclaw.app.ui

import ai.openclaw.app.AndroidScreenshotFixture
import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.ChatNotificationSessionScope
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeMode
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.chat.ChatController
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.closeNodeRuntimeTestFixture
import ai.openclaw.app.gateway.GatewayEndpoint
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.gateway.GatewayRegistryEntryKind
import ai.openclaw.app.node.DeviceNotificationListenerService
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.assertCompleteText
import ai.openclaw.app.ui.design.assertEllipsizedAtLineCount
import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationSettingsScreenTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val viewModels = ViewModelStore()
  private lateinit var app: NodeApp
  private lateinit var prefs: SecurePrefs
  private lateinit var runtime: NodeRuntime
  private lateinit var activity: Activity
  private var originalRuntime: NodeRuntime? = null

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication() as NodeApp
    originalRuntime = app.peekRuntime()
    clearPlainPreferences()
    prefs =
      SecurePrefs(
        app,
        app.getSharedPreferences("notification-settings-${UUID.randomUUID()}", Context.MODE_PRIVATE),
      )
    runtime = NodeRuntime(app, prefs, NodeRuntimeMode.ScreenshotFixture)
    setApplicationRuntime(runtime)
    shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    setListenerAccess(granted = false)
  }

  @After
  fun tearDown() {
    try {
      viewModels.clear()
    } finally {
      try {
        if (::runtime.isInitialized) closeNodeRuntimeTestFixture(runtime)
      } finally {
        try {
          setApplicationRuntime(originalRuntime)
        } finally {
          clearPlainPreferences()
        }
      }
    }
  }

  @Test
  fun enablingWithoutListenerAccessKeepsForwardingDisabledAndOpensSystemAccess() {
    showNotificationSettings()

    clickForwarding()

    assertListenerSetupRequired()
  }

  @Test
  fun listenerAccessIsRequestedBeforeNotificationPostingPermission() {
    shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    showNotificationSettings()

    clickForwarding()

    assertListenerSetupRequired()
  }

  @Test
  @Config(sdk = [31])
  fun olderAndroidAlsoRequiresListenerAccessBeforeEnablingForwarding() {
    showNotificationSettings()

    clickForwarding()

    assertListenerSetupRequired()
  }

  @Test
  fun listenerRevokedAfterScreenMountCannotEnableForwarding() {
    setListenerAccess(granted = true)
    showNotificationSettings()
    setListenerAccess(granted = false)

    clickForwarding()

    assertListenerSetupRequired()
  }

  @Test
  fun grantedListenerAccessAllowsForwardingWithoutOpeningSystemAccess() {
    setListenerAccess(granted = true)
    showNotificationSettings()

    clickForwarding()

    assertTrue(prefs.notificationForwardingEnabled.value)
    assertNull(shadowOf(activity).nextStartedActivity)
  }

  @Test
  fun disablingForwardingDoesNotRequireListenerAccess() {
    prefs.setNotificationForwardingEnabled(true)
    showNotificationSettings()

    clickForwarding()

    assertFalse(prefs.notificationForwardingEnabled.value)
    assertNull(shadowOf(activity).nextStartedActivity)
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun selectedAppExposesOneNamedSwitchAndUpdatesThePackageFilter() {
    val packageName = "com.example.android.apps.messaging.notifications"
    shadowOf(app.packageManager).installPackage(
      PackageInfo().apply {
        this.packageName = packageName
        applicationInfo =
          ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = "Example Alerts"
          }
      },
    )
    prefs.setNotificationForwardingPackages(listOf(packageName))
    showNotificationSettings()

    composeRule.onNodeWithText("Open App Picker").performScrollTo().performClick()
    val appRow = composeRule.onNodeWithText(packageName)
    appRow
      .performScrollTo()
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
      .assertTextEquals("Example Alerts", packageName)
      .assertIsOn()
    appRow.onChildren().filter(hasClickAction()).assertCountEquals(0)
    composeRule.onNodeWithText(packageName, useUnmergedTree = true).assertEllipsizedAtLineCount(1)
    appRow.performClick()

    composeRule.runOnIdle { assertFalse(packageName in prefs.notificationForwardingPackages.value) }
  }

  @Test
  fun alertDestinationCanBeChosenAndClearedForTheActiveGateway() {
    val gateway = GatewayEndpoint.manual("alerts.example", 18789)
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = gateway.stableId, kind = GatewayRegistryEntryKind.MANUAL, name = gateway.name, host = gateway.host, port = gateway.port),
    )
    prefs.gatewayRegistry.setActive(gateway.stableId)
    showNotificationSettings()

    composeRule.onNodeWithText("Choose Thread").performScrollTo().performClick()
    composeRule.onNodeWithText("Android QA").performClick()
    composeRule.runOnIdle { assertEquals("discord:android", prefs.getNotificationForwardingPolicy(app.packageName).sessionKey) }

    composeRule.onNodeWithText("Use Main Thread").performScrollTo().performClick()
    composeRule.runOnIdle { assertNull(prefs.getNotificationForwardingPolicy(app.packageName).sessionKey) }
  }

  @Test
  fun unnamedAlertDestinationsAreToldApartByKey() {
    val gateway = GatewayEndpoint.manual("alerts.example", 18789)
    prefs.gatewayRegistry.upsert(
      GatewayRegistryEntry(stableId = gateway.stableId, kind = GatewayRegistryEntryKind.MANUAL, name = gateway.name, host = gateway.host, port = gateway.port),
    )
    prefs.gatewayRegistry.setActive(gateway.stableId)
    showNotificationSettings()
    composeRule.waitForIdle()
    val first = "agent:main:subagent:0f69d5ae-43ea-4a1b-9c2d-1b2c3d4e5f60"
    val second = "agent:main:subagent:7a1c9e02-58bd-4f3a-8e11-6d5c4b3a2910"
    val channel = "discord:channel:unnamed"
    composeRule.runOnIdle {
      publishSessions(listOf("agent:main:main", first, second, channel).map { ChatSessionEntry(key = it, updatedAtMs = null) })
    }

    composeRule.onNodeWithText("Choose Thread").performScrollTo().performClick()
    composeRule.onAllNodesWithText("Main thread").assertCountEquals(2)
    composeRule.onNodeWithText("Subagent · 0F69D5AE").assertExists()
    composeRule.onNodeWithText(channel).assertExists()
    composeRule.onNodeWithText("Subagent · 7A1C9E02").performClick()
    composeRule.runOnIdle { assertEquals(second, prefs.getNotificationForwardingPolicy(app.packageName).sessionKey) }
    composeRule.onNodeWithText("Subagent · 7A1C9E02").assertExists()
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun chatAlertSwitchesSaveWithoutListenerAccessOrForwarding() {
    showNotificationSettings()
    capture("enabled")

    listOf("Agent replies", "Approvals", "Questions").forEach { title ->
      composeRule
        .onNodeWithText(title)
        .performScrollTo()
        .assertIsOn()
        .performClick()
      composeRule.onNodeWithText(title).assertIsOff()
    }
    assertEquals(
      ChatNotificationPreferences(repliesEnabled = false, approvalsEnabled = false, questionsEnabled = false),
      savedChatPreferences(),
    )

    composeRule
      .onNodeWithText("Chat alerts")
      .performScrollTo()
      .assertIsOn()
      .performClick()
    capture("disabled")
    val dependent =
      listOf(
        "Agent replies",
        "Approvals",
        "Questions",
        "Alert for outside messaging apps",
        "Alert for helper and background workers",
        "Compact notification previews",
        "Only chats involving me",
        "All visible chats",
        "Choose Agents",
        "Choose Chats to Mute",
      )
    dependent.forEach { composeRule.onNodeWithText(it).assertIsNotEnabled() }
    composeRule.onNodeWithText("Only chats involving me").assertIsSelected()
    composeRule.onNodeWithText("Android notification channels").assertIsEnabled()
    composeRule.onNodeWithText("Forward Notifications").assertIsEnabled()
    assertFalse(savedChatPreferences().enabled)
    composeRule.onNodeWithText("Chat alerts").assertIsOff().performClick()
    dependent.forEach { composeRule.onNodeWithText(it).assertIsEnabled().assertHeightIsAtLeast(48.dp) }
    composeRule.onNodeWithText("Agent replies").assertIsOff()
    composeRule.onNodeWithText("Compact notification previews").assertIsOn()
    assertFalse(prefs.notificationForwardingEnabled.value)
    assertNull(shadowOf(activity).nextStartedActivity)
  }

  @Test
  fun outsideAndWorkerAlertsStartOffAndCompactPreviewsStartOn() {
    showNotificationSettings()

    composeRule.onNodeWithText("Telegram, WhatsApp, and similar replies alert only in those apps.").performScrollTo().assertExists()
    val workers = composeRule.onNodeWithText("Alert for helper and background workers")
    workers.performScrollTo().assertIsOff()
    composeRule.onNodeWithText("Subagents, child workers, and background runs stay silent so only main chats alert you.").assertExists()
    workers.performClick().assertIsOn()
    composeRule.onNodeWithText("Also alert when individual helper, subagent, or background worker sessions finish.").assertExists()
    assertTrue(savedChatPreferences().helperWorkerAlertsEnabled)
    workers.performClick().assertIsOff()
    assertFalse(savedChatPreferences().helperWorkerAlertsEnabled)
    composeRule
      .onNodeWithText("Alert for outside messaging apps")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    composeRule.onNodeWithText("Telegram, WhatsApp, and similar replies also alert in OpenClaw.").assertExists()
    composeRule
      .onNodeWithText("Compact notification previews")
      .performScrollTo()
      .assertIsOn()
      .performClick()
      .assertIsOff()
    assertEquals(ChatNotificationPreferences(outsideAppAlertsEnabled = true, compactPreviewsEnabled = false), savedChatPreferences())
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun chatAlertScopeDefaultsToInvolvingMe() {
    showNotificationSettings()

    val groups = listOf("Alert me about", "Fewer interruptions", "Which chats", "More")
    val positions =
      groups.map {
        composeRule
          .onNodeWithText(it)
          .fetchSemanticsNode()
          .positionInRoot.y
      }
    assertTrue(positions.zipWithNext().all { (first, second) -> first < second })
    val involvingMe = composeRule.onNodeWithText("Only chats involving me")
    val all = composeRule.onNodeWithText("All visible chats")
    val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup) and hasAnyDescendant(hasText("Which chats"))
    all.performScrollTo()
    capture("scope")

    fun SemanticsNodeInteraction.assertCheckmark(selected: Boolean) {
      val row = performScrollTo().assert(radio).assert(hasAnyAncestor(group))
      if (selected) row.assertIsSelected() else row.assertIsNotSelected()
      val pixels = row.captureToImage().toPixelMap()
      val ink =
        (pixels.width - 36 until pixels.width - 16).flatMap { x ->
          (0 until pixels.height).filter { y -> pixels[x, y].luminance() > 0.2f }.map { y -> x to y }
        }
      if (selected) {
        assertTrue("The long stroke rises to the right", ink.isNotEmpty() && ink.last().second < ink.first().second)
        assertTrue("The check bends below both ends", ink.maxOf { it.second } > ink.first().second)
      } else {
        assertTrue("No radio circle or check in an unselected row", ink.isEmpty())
      }
    }
    involvingMe.assertCheckmark(true)
    all.assertCheckmark(false)
    all.performClick()
    all.assertCheckmark(true)
    involvingMe.assertCheckmark(false)
    assertEquals(ChatNotificationSessionScope.All, savedChatPreferences().sessionScope)
  }

  @Test
  fun agentFilterNeverSilentlyReturnsToEveryAgent() {
    ReflectionHelpers.getField<MutableStateFlow<List<GatewayAgentSummary>>>(runtime, "_gatewayAgents").value =
      listOf(GatewayAgentSummary(id = "arlona", name = "Arlona", emoji = null), GatewayAgentSummary(id = "tim", name = "Tim", emoji = null))
    showNotificationSettings()

    composeRule.onNodeWithText("Choose Agents").performScrollTo().performClick()
    composeRule.onNodeWithText("All agents").performScrollTo().assertIsOn()
    composeRule.onNodeWithText("arlona").performScrollTo().performClick()
    assertEquals(setOf("arlona"), savedChatPreferences().allowedAgentIds)
    composeRule.onNodeWithText("arlona").assertIsOn().assertIsNotEnabled()
    composeRule.onNodeWithText("tim").assertIsOff()

    composeRule.onNodeWithText("All agents").performScrollTo().performClick()
    assertEquals(emptySet<String>(), savedChatPreferences().allowedAgentIds)
  }

  @Test
  fun chatsAreMutedFromACollapsedPicker() {
    showNotificationSettings()
    composeRule.waitForIdle()
    val key = "agent:main:dashboard:release"
    composeRule.runOnIdle { publishSessions(listOf(ChatSessionEntry(key = key, updatedAtMs = null, displayName = "Release plan"))) }

    composeRule.onNodeWithText("Release plan").assertDoesNotExist()
    composeRule.onNodeWithText("Choose Chats to Mute").performScrollTo().performClick()
    composeRule
      .onNodeWithText("Release plan")
      .performScrollTo()
      .assertIsOff()
      .performClick()
    composeRule.onNodeWithText("1 chat muted.").assertExists()
    assertEquals(setOf(key), savedChatPreferences().mutedSessionKeys)

    composeRule.onNodeWithText("Release plan").performClick()
    assertEquals(emptySet<String>(), savedChatPreferences().mutedSessionKeys)
  }

  @Test
  fun androidChannelsRowOpensThisAppsNotificationSettings() {
    showNotificationSettings()

    composeRule.onNodeWithText("Android notification channels").performScrollTo().performClick()

    val intent = requireNotNull(shadowOf(activity).nextStartedActivity)
    assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
    assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    val channels = app.getSystemService(NotificationManager::class.java).notificationChannels.map { it.id }
    assertTrue(channels.containsAll(listOf("openclaw.chat.replies", "openclaw.chat.attention")))
  }

  @Test
  fun androidChannelsRowFallsBackToAppDetails() {
    val details = ComponentName("com.android.settings", "AppDetails")
    shadowOf(app.packageManager).addActivityIfNotPresent(details)
    shadowOf(app.packageManager).addIntentFilterForActivity(
      details,
      IntentFilter(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("package")
      },
    )
    shadowOf(app).checkActivities(true)
    showNotificationSettings()

    composeRule.onNodeWithText("Android notification channels").performScrollTo().performClick()

    val intent = requireNotNull(shadowOf(activity).nextStartedActivity)
    assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
    assertEquals("package:${app.packageName}", intent.dataString)
  }

  @Test
  fun androidChannelsRowReportsWhenNoSettingsActivityExists() {
    shadowOf(app).checkActivities(true)
    showNotificationSettings()

    composeRule.onNodeWithText("Android notification channels").performScrollTo().performClick()

    composeRule.runOnIdle {
      assertNull(shadowOf(activity).nextStartedActivity)
      assertEquals("Could not open Android notification settings.", ShadowToast.getTextOfLatestToast())
    }
  }

  private fun savedChatPreferences(): ChatNotificationPreferences {
    composeRule.waitForIdle()
    return prefs.loadChatNotificationPreferences(ChatNotificationScope(AndroidScreenshotFixture.gatewayId, viewerProfileId = null))
  }

  private fun publishSessions(sessions: List<ChatSessionEntry>) {
    ChatController::class.java
      .getDeclaredMethod("publishSessions", List::class.java, Boolean::class.javaPrimitiveType)
      .apply { isAccessible = true }
      .invoke(runtime.chat, sessions, true)
  }

  @Test
  @Config(qualifiers = "w320dp-h800dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun longAlertLabelsAndScopeChoicesRemainReadableAtDoubleTextSize() {
    showNotificationSettings(fontScale = 2f)
    for (label in listOf("Alert for helper and background workers", "Only chats involving me", "Choose Chats to Mute")) {
      composeRule.onNodeWithText(label, useUnmergedTree = true).assertCompleteText(label)
    }
    capture("large-text")
  }

  private fun capture(name: String) {
    val directory = File("build/outputs/notification-settings").apply { mkdirs() }
    val image = composeRule.onRoot().captureToImage().asAndroidBitmap()
    File(directory, "$name.png").outputStream().use { stream ->
      assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
    }
  }

  private fun showNotificationSettings(fontScale: Float = 1f) {
    val viewModel = MainViewModel(app, prefs, SavedStateHandle()).also { viewModels.put("notifications", it) }
    composeRule.setContent {
      activity = requireNotNull(LocalActivity.current)
      CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        ClawDesignTheme {
          SettingsDetailScreen(
            viewModel = viewModel,
            route = SettingsRoute.Notifications,
            onBack = {},
          )
        }
      }
    }
  }

  private fun clickForwarding() {
    composeRule.onNodeWithText("Forward Notifications").performScrollTo().performClick()
    composeRule.waitForIdle()
  }

  private fun assertListenerSetupRequired() {
    assertFalse(prefs.notificationForwardingEnabled.value)
    composeRule.onNodeWithText("Forward Notifications").assertIsOff()
    assertEquals(
      Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
      shadowOf(activity).nextStartedActivity?.action,
    )
  }

  private fun setListenerAccess(granted: Boolean) {
    val manager = app.getSystemService(NotificationManager::class.java)
    Shadow.extract<ShadowNotificationManager>(manager).setNotificationListenerAccessGranted(
      ComponentName(app, DeviceNotificationListenerService::class.java),
      granted,
    )
  }

  private fun setApplicationRuntime(value: NodeRuntime?) {
    NodeApp::class.java
      .getDeclaredField("runtimeInstance")
      .apply { isAccessible = true }
      .set(app, value)
  }

  private fun clearPlainPreferences() {
    app
      .getSharedPreferences("openclaw.node", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }
}
