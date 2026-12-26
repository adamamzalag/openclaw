package ai.openclaw.app.ui

import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.ChatNotificationSessionScope
import ai.openclaw.app.ConversationReplyNotifier
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.push.PushStatus
import ai.openclaw.app.selectableAgents
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawGroupedSelectionRow
import ai.openclaw.app.ui.design.ClawGroupedSwitchRow
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

private typealias ChatNotificationEdit = ((ChatNotificationPreferences) -> ChatNotificationPreferences) -> Unit

@Composable
internal fun ChatNotificationSettingsSection(
  viewModel: MainViewModel,
  sessions: List<ChatSessionEntry>,
) {
  val settings by viewModel.chatNotificationSettings.collectAsState()
  val agents by viewModel.gatewayAgents.collectAsState()
  LaunchedEffect(viewModel) { viewModel.refreshChatNotificationSettings() }

  val current = settings
  val edit: ChatNotificationEdit = { transform ->
    if (current != null) viewModel.updateChatNotificationPreferences(current.scope, transform)
  }
  if (current == null) {
    Text(
      text = nativeString("Connect to your Gateway to choose chat alerts."),
      style = ClawTheme.type.body,
      color = ClawTheme.colors.textMuted,
    )
  } else {
    val preferences = current.preferences
    ChatNotificationCategoryPanel(preferences, edit)
    ChatNotificationDeliveryPanel(preferences, edit)
    ChatNotificationScopePanel(preferences, current.canVerifyInvolvement, edit)
  }
  BackgroundPushPanel(viewModel)
  ClawGroupedCard(header = nativeString("More")) {
    if (current != null) {
      val preferences = current.preferences
      ChatNotificationAgentPanel(preferences, agents.selectableAgents(), current.scope, edit)
      ChatNotificationMutePanel(preferences, sessions, current.scope, edit)
    }
    AndroidNotificationChannelsRow()
  }
}

@Composable
private fun ChatNotificationCategoryPanel(
  preferences: ChatNotificationPreferences,
  edit: ChatNotificationEdit,
) {
  ClawGroupedCard(header = nativeString("Alert me about")) {
    ClawGroupedSwitchRow(
      title = nativeString("Chat alerts"),
      subtitle = nativeString("Alerts from this Gateway on this phone."),
      checked = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(enabled = checked) } },
    )
    ClawGroupedSwitchRow(
      title = nativeString("Agent replies"),
      subtitle = nativeString("When an agent finishes a reply."),
      checked = preferences.repliesEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(repliesEnabled = checked) } },
    )
    ClawGroupedSwitchRow(
      title = nativeString("Approvals"),
      subtitle = nativeString("When an agent needs your permission."),
      checked = preferences.approvalsEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(approvalsEnabled = checked) } },
    )
    ClawGroupedSwitchRow(
      title = nativeString("Questions"),
      subtitle = nativeString("When an agent needs an answer."),
      checked = preferences.questionsEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(questionsEnabled = checked) } },
    )
  }
}

@Composable
private fun ChatNotificationDeliveryPanel(
  preferences: ChatNotificationPreferences,
  edit: ChatNotificationEdit,
) {
  ClawGroupedCard(header = nativeString("Fewer interruptions")) {
    ClawGroupedSwitchRow(
      title = nativeString("Alert for outside messaging apps"),
      subtitle =
        if (preferences.outsideAppAlertsEnabled) {
          nativeString("Telegram, WhatsApp, and similar replies also alert in OpenClaw.")
        } else {
          nativeString("Telegram, WhatsApp, and similar replies alert only in those apps.")
        },
      checked = preferences.outsideAppAlertsEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(outsideAppAlertsEnabled = checked) } },
    )
    ClawGroupedSwitchRow(
      title = nativeString("Alert for helper and background workers"),
      subtitle =
        if (preferences.helperWorkerAlertsEnabled) {
          nativeString("Also alert when individual helper, subagent, or background worker sessions finish.")
        } else {
          nativeString("Subagents, child workers, and background runs stay silent so only main chats alert you.")
        },
      checked = preferences.helperWorkerAlertsEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(helperWorkerAlertsEnabled = checked) } },
    )
    ClawGroupedSwitchRow(
      title = nativeString("Compact notification previews"),
      subtitle = nativeString("Show a short plain-text brief instead of raw reply text."),
      checked = preferences.compactPreviewsEnabled,
      enabled = preferences.enabled,
      onCheckedChange = { checked -> edit { it.copy(compactPreviewsEnabled = checked) } },
    )
  }
}

@Composable
private fun ChatNotificationScopePanel(
  preferences: ChatNotificationPreferences,
  canVerifyInvolvement: Boolean,
  edit: ChatNotificationEdit,
) {
  ClawGroupedCard(header = nativeString("Which chats"), modifier = Modifier.selectableGroup()) {
    ChatNotificationSessionScope.entries.forEach { scope ->
      ClawGroupedSelectionRow(
        selected = scope == preferences.sessionScope,
        title =
          when (scope) {
            ChatNotificationSessionScope.InvolvingMe -> nativeString("Only chats involving me")
            ChatNotificationSessionScope.All -> nativeString("All visible chats")
          },
        subtitle =
          when (scope) {
            ChatNotificationSessionScope.InvolvingMe -> {
              if (canVerifyInvolvement) {
                nativeString("On a shared Gateway, other people's chats stay silent.")
              } else {
                nativeString("This phone isn't signed in as a person on this Gateway, so no chat can alert here.")
              }
            }

            ChatNotificationSessionScope.All -> {
              nativeString("On a shared Gateway, includes other people's chats you can see.")
            }
          },
        enabled = preferences.enabled,
        onClick = { edit { it.copy(sessionScope = scope) } },
      )
    }
  }
}

@Composable
private fun ChatNotificationAgentPanel(
  preferences: ChatNotificationPreferences,
  agents: List<GatewayAgentSummary>,
  resetKey: Any,
  edit: ChatNotificationEdit,
) {
  val allowedAgentIds = preferences.allowedAgentIds
  var expanded by remember(resetKey, preferences.enabled) { mutableStateOf(false) }
  val names = agents.associate { it.id to (it.name ?: it.id) }
  ClawGroupedRow(
    title = nativeString("Alert Agents"),
    subtitle = if (allowedAgentIds.isEmpty()) nativeString("Every agent can alert you.") else allowedAgentIds.joinToString { names[it] ?: it },
    value = if (expanded) nativeString("Close Agent Picker") else nativeString("Choose Agents"),
    enabled = preferences.enabled,
    onClick = { expanded = !expanded },
  )
  if (expanded && preferences.enabled) {
    ClawGroupedSwitchRow(
      title = nativeString("All agents"),
      subtitle = nativeString("Choose an agent below to limit alerts."),
      checked = allowedAgentIds.isEmpty(),
      onCheckedChange = { edit { it.copy(allowedAgentIds = emptySet()) } },
      enabled = allowedAgentIds.isNotEmpty(),
    )
    (names.keys + allowedAgentIds).forEach { agentId ->
      ClawGroupedSwitchRow(
        title = names[agentId] ?: agentId,
        subtitle = agentId,
        checked = agentId in allowedAgentIds,
        onCheckedChange = { checked ->
          edit { it.copy(allowedAgentIds = if (checked) it.allowedAgentIds + agentId else it.allowedAgentIds - agentId) }
        },
        enabled = allowedAgentIds != setOf(agentId),
      )
    }
  }
}

@Composable
private fun ChatNotificationMutePanel(
  preferences: ChatNotificationPreferences,
  sessions: List<ChatSessionEntry>,
  resetKey: Any,
  edit: ChatNotificationEdit,
) {
  val mutedSessionKeys = preferences.mutedSessionKeys
  var expanded by remember(resetKey, preferences.enabled) { mutableStateOf(false) }
  var search by remember(resetKey, preferences.enabled) { mutableStateOf("") }
  ClawGroupedRow(
    title = nativeString("Muted Chats"),
    subtitle =
      when (mutedSessionKeys.size) {
        0 -> nativeString("No chats muted.")
        1 -> nativeString("1 chat muted.")
        else -> nativeString("\${mutedSessionKeys.size} chats muted.", mutedSessionKeys.size)
      },
    value = if (expanded) nativeString("Close Chat Picker") else nativeString("Choose Chats to Mute"),
    enabled = preferences.enabled,
    onClick = { expanded = !expanded },
  )
  if (expanded && preferences.enabled) {
    val titles = chatNotificationMuteTitles(sessions)
    val matches =
      (mutedSessionKeys + titles.keys).filter { key ->
        search.isBlank() || key.contains(search.trim(), ignoreCase = true) || titles[key]?.contains(search.trim(), ignoreCase = true) == true
      }
    val visible = matches.take(NOTIFICATION_PICKER_RESULT_LIMIT)
    ClawTextField(value = search, onValueChange = { search = it }, placeholder = nativeString("Search chats"), modifier = Modifier.padding(12.dp))
    if (visible.isEmpty()) {
      ClawGroupedRow(title = nativeString("No matching chats."))
    }
    visible.forEach { key ->
      ClawGroupedSwitchRow(
        title = titles[key] ?: key,
        subtitle = key,
        checked = key in mutedSessionKeys,
        onCheckedChange = { checked ->
          edit { it.copy(mutedSessionKeys = if (checked) it.mutedSessionKeys + key else it.mutedSessionKeys - key) }
        },
      )
    }
    if (matches.size > visible.size) {
      Text(
        text = nativeString("Showing \${visible.size} of \${matches.size}. Refine search for more.", visible.size, matches.size),
        style = ClawTheme.type.rowCaption,
        color = ClawTheme.colors.textMuted,
        modifier = Modifier.padding(16.dp),
      )
    }
  }
}

private fun chatNotificationMuteTitles(sessions: List<ChatSessionEntry>): Map<String, String> =
  sessions
    .mapNotNull { session ->
      session.notificationMuteKey()?.let { it to notificationThreadTitle(session) }
    }.toMap()

@Composable
private fun AndroidNotificationChannelsRow() {
  val context = LocalContext.current
  var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
  RefreshOnResume(LocalLifecycleOwner.current, context) {
    allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
  }
  ClawGroupedRow(
    title = nativeString("Android notification channels"),
    subtitle =
      if (allowed) {
        nativeString("Set sound, vibration, and Do Not Disturb for each alert type.")
      } else {
        nativeString("Android is blocking OpenClaw notifications. Tap to allow them.")
      },
    onClick = { openAppNotificationSettings(context) },
  )
}

private fun openAppNotificationSettings(context: Context) {
  // Android lists only channels that already exist.
  runCatching { ConversationReplyNotifier(context).ensureChannels() }
  val destinations =
    listOf(
      Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )
  val opened = destinations.any { intent -> runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
  if (!opened) Toast.makeText(context, nativeString("Could not open Android notification settings."), Toast.LENGTH_LONG).show()
}

@Composable
private fun BackgroundPushPanel(viewModel: MainViewModel) {
  val gateway by viewModel.activeGatewayStableId.collectAsState()
  val id = gateway ?: return
  val push = viewModel.backgroundPush
  val states by push.settings.collectAsState()
  val connected by viewModel.isConnected.collectAsState()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var choosing by remember(id) { mutableStateOf(false) }
  var sending by remember(id) { mutableStateOf(false) }
  var feedback by remember(id) { mutableStateOf<String?>(null) }
  LaunchedEffect(id, connected) { push.refresh(id) }
  RefreshOnResume(LocalLifecycleOwner.current, id) { push.refresh(id) }
  val state = states[id] ?: return

  fun label(service: String?): String =
    when (service) {
      context.packageName -> {
        nativeString("Built-in Google Push")
      }

      null -> {
        nativeString("Select a service")
      }

      else -> {
        runCatching {
          val pm = context.packageManager
          pm.getApplicationLabel(pm.getApplicationInfo(service, 0)).toString().take(64)
        }.getOrDefault(service)
      }
    }

  val status =
    when (state.status) {
      PushStatus.Off -> nativeString("Off")
      PushStatus.Unavailable -> nativeString("Choose an installed UnifiedPush service.")
      PushStatus.Idle -> nativeString("Not registered")
      PushStatus.Registering -> nativeString("Registering…")
      PushStatus.Connected -> listOf(nativeString("Connected"), label(state.selected)).joinToString(" · ")
      PushStatus.Failed -> nativeString("Registration failed. Select a service to retry.")
    }
  ClawGroupedCard(header = nativeString("Background push")) {
    ClawGroupedSwitchRow(
      title = nativeString("Background push"),
      subtitle = status,
      checked = state.enabled,
      onCheckedChange = {
        feedback = null
        push.setEnabled(id, it)
      },
    )
    ClawGroupedRow(
      title = nativeString("Push service"),
      subtitle = nativeString("Used for all Gateways on this phone."),
      value = label(state.selected),
      enabled = state.services.isNotEmpty(),
      onClick = { choosing = !choosing },
    )
    if (choosing) {
      state.services.forEach { service ->
        ClawGroupedSelectionRow(
          title = label(service),
          subtitle = service.takeUnless { it == context.packageName },
          selected = service == state.selected,
          onClick = {
            choosing = false
            feedback = null
            push.select(id, service)
          },
        )
      }
    }
    ClawGroupedRow(
      title = nativeString("Send test push"),
      subtitle = feedback ?: nativeString("Sends a test to all subscribed devices on this Gateway."),
      enabled = connected && state.canTest && !sending,
      onClick = {
        sending = true
        feedback = nativeString("Sending…")
        scope.launch {
          feedback = if (push.test(id)) nativeString("Test sent to push service.") else nativeString("Test failed. Check the Gateway connection.")
          sending = false
        }
      },
    )
  }
}
