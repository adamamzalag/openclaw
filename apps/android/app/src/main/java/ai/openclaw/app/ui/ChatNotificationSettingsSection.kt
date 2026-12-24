package ai.openclaw.app.ui

import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.ChatNotificationSessionScope
import ai.openclaw.app.ConversationReplyNotifier
import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chatNotificationSessionKey
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.selectableAgents
import ai.openclaw.app.ui.design.ClawListItem
import ai.openclaw.app.ui.design.ClawListPanel
import ai.openclaw.app.ui.design.ClawPanel
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSeparatedColumn
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

private typealias ChatNotificationEdit = ((ChatNotificationPreferences) -> ChatNotificationPreferences) -> Unit

@Composable
internal fun ChatNotificationSettingsSection(
  viewModel: MainViewModel,
  sessions: List<ChatSessionEntry>,
) {
  val settings by viewModel.chatNotificationSettings.collectAsState()
  val agents by viewModel.gatewayAgents.collectAsState()
  LaunchedEffect(viewModel) { viewModel.refreshChatNotificationSettings() }

  Text(text = nativeString("Chat notifications"), style = ClawTheme.type.title, color = ClawTheme.colors.text)
  val current = settings
  if (current == null) {
    Text(
      text = nativeString("Connect to your Gateway to choose chat alerts."),
      style = ClawTheme.type.body,
      color = ClawTheme.colors.textMuted,
    )
  } else {
    val preferences = current.preferences
    val edit: ChatNotificationEdit = { transform -> viewModel.updateChatNotificationPreferences(current.scope, transform) }
    ChatNotificationCategoryPanel(preferences, edit)
    if (preferences.enabled) {
      ChatNotificationDeliveryPanel(preferences, edit)
      ChatNotificationScopePanel(preferences.sessionScope, current.canVerifyInvolvement, edit)
      ChatNotificationAgentPanel(preferences.allowedAgentIds, agents.selectableAgents(), current.scope, edit)
      ChatNotificationMutePanel(preferences.mutedSessionKeys, sessions, current.scope, edit)
    }
  }
  AndroidNotificationChannelsRow()
}

@Composable
private fun ChatNotificationCategoryPanel(
  preferences: ChatNotificationPreferences,
  edit: ChatNotificationEdit,
) {
  SettingsTogglePanel(
    rows =
      listOf(
        SettingsToggleRow(
          title = nativeString("Chat alerts"),
          subtitle = nativeString("Alerts from this Gateway on this phone."),
          icon = Icons.Default.Notifications,
          checked = preferences.enabled,
          onCheckedChange = { checked -> edit { it.copy(enabled = checked) } },
        ),
        SettingsToggleRow(
          title = nativeString("Agent replies"),
          subtitle = nativeString("When an agent finishes a reply."),
          icon = Icons.Default.SmartToy,
          checked = preferences.repliesEnabled,
          onCheckedChange = { checked -> edit { it.copy(repliesEnabled = checked) } },
          enabled = preferences.enabled,
        ),
        SettingsToggleRow(
          title = nativeString("Approvals"),
          subtitle = nativeString("When an agent needs your permission."),
          icon = Icons.Default.Check,
          checked = preferences.approvalsEnabled,
          onCheckedChange = { checked -> edit { it.copy(approvalsEnabled = checked) } },
          enabled = preferences.enabled,
        ),
        SettingsToggleRow(
          title = nativeString("Questions"),
          subtitle = nativeString("When an agent needs an answer."),
          icon = Icons.Default.QuestionAnswer,
          checked = preferences.questionsEnabled,
          onCheckedChange = { checked -> edit { it.copy(questionsEnabled = checked) } },
          enabled = preferences.enabled,
        ),
      ),
  )
}

@Composable
private fun ChatNotificationDeliveryPanel(
  preferences: ChatNotificationPreferences,
  edit: ChatNotificationEdit,
) {
  SettingsTogglePanel(
    rows =
      listOf(
        SettingsToggleRow(
          title = nativeString("Alert for outside messaging apps"),
          subtitle =
            if (preferences.outsideAppAlertsEnabled) {
              nativeString("Telegram, WhatsApp, and similar replies also alert in OpenClaw.")
            } else {
              nativeString("Telegram, WhatsApp, and similar replies alert only in those apps.")
            },
          icon = Icons.Default.ChatBubbleOutline,
          checked = preferences.outsideAppAlertsEnabled,
          onCheckedChange = { checked -> edit { it.copy(outsideAppAlertsEnabled = checked) } },
        ),
        SettingsToggleRow(
          title = nativeString("Alert for helper and background workers"),
          subtitle =
            if (preferences.helperWorkerAlertsEnabled) {
              nativeString("Also alert when individual helper, subagent, or background worker sessions finish.")
            } else {
              nativeString("Subagents, child workers, and background runs stay silent so only main chats alert you.")
            },
          icon = Icons.Default.SmartToy,
          checked = preferences.helperWorkerAlertsEnabled,
          wrapText = true,
          onCheckedChange = { checked -> edit { it.copy(helperWorkerAlertsEnabled = checked) } },
        ),
        SettingsToggleRow(
          title = nativeString("Compact notification previews"),
          subtitle = nativeString("Show a short plain-text brief instead of raw reply text."),
          icon = Icons.Default.Description,
          checked = preferences.compactPreviewsEnabled,
          onCheckedChange = { checked -> edit { it.copy(compactPreviewsEnabled = checked) } },
        ),
      ),
  )
}

@Composable
private fun ChatNotificationScopePanel(
  selected: ChatNotificationSessionScope,
  canVerifyInvolvement: Boolean,
  edit: ChatNotificationEdit,
) {
  ClawListPanel(items = ChatNotificationSessionScope.entries, modifier = Modifier.selectableGroup()) { scope ->
    ClawListItem(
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
      modifier = Modifier.selectable(selected = scope == selected, role = Role.RadioButton) { edit { it.copy(sessionScope = scope) } },
      trailing = if (scope == selected) ({ Box(Modifier.clearAndSetSemantics {}) { SettingsSelectionCheck() } }) else null,
    )
  }
}

@Composable
private fun ChatNotificationAgentPanel(
  allowedAgentIds: Set<String>,
  agents: List<GatewayAgentSummary>,
  resetKey: Any,
  edit: ChatNotificationEdit,
) {
  var expanded by remember(resetKey) { mutableStateOf(false) }
  val names = agents.associate { it.id to (it.name ?: it.id) }
  val agentIds = (names.keys + allowedAgentIds).toList()
  ClawPanel(verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs)) {
    Text(text = nativeString("Alert Agents"), style = ClawTheme.type.section, color = ClawTheme.colors.text)
    Text(
      text = if (allowedAgentIds.isEmpty()) nativeString("Every agent can alert you.") else allowedAgentIds.joinToString { names[it] ?: it },
      style = ClawTheme.type.body,
      color = ClawTheme.colors.textMuted,
    )
    ClawSecondaryButton(
      text = if (expanded) nativeString("Close Agent Picker") else nativeString("Choose Agents"),
      onClick = { expanded = !expanded },
      modifier = Modifier.fillMaxWidth(),
    )
    if (expanded) {
      SettingsToggleListRow(
        SettingsToggleRow(
          title = nativeString("All agents"),
          subtitle = nativeString("Choose an agent below to limit alerts."),
          icon = Icons.Default.SmartToy,
          checked = allowedAgentIds.isEmpty(),
          onCheckedChange = { edit { it.copy(allowedAgentIds = emptySet()) } },
          enabled = allowedAgentIds.isNotEmpty(),
        ),
      )
      ClawSeparatedColumn(items = agentIds) { agentId ->
        SettingsToggleListRow(
          SettingsToggleRow(
            title = names[agentId] ?: agentId,
            subtitle = agentId,
            icon = Icons.Default.Person,
            checked = agentId in allowedAgentIds,
            onCheckedChange = { checked ->
              edit { it.copy(allowedAgentIds = if (checked) it.allowedAgentIds + agentId else it.allowedAgentIds - agentId) }
            },
            // An empty set means every agent, so clearing the last choice must go through All agents.
            enabled = allowedAgentIds != setOf(agentId),
          ),
        )
      }
    }
  }
}

@Composable
private fun ChatNotificationMutePanel(
  mutedSessionKeys: Set<String>,
  sessions: List<ChatSessionEntry>,
  resetKey: Any,
  edit: ChatNotificationEdit,
) {
  var expanded by remember(resetKey) { mutableStateOf(false) }
  var search by remember(resetKey) { mutableStateOf("") }
  ClawPanel(verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs)) {
    Text(text = nativeString("Muted Chats"), style = ClawTheme.type.section, color = ClawTheme.colors.text)
    Text(
      text =
        when (mutedSessionKeys.size) {
          0 -> nativeString("No chats muted.")
          1 -> nativeString("1 chat muted.")
          else -> nativeString("\${mutedSessionKeys.size} chats muted.", mutedSessionKeys.size)
        },
      style = ClawTheme.type.body,
      color = ClawTheme.colors.textMuted,
    )
    ClawSecondaryButton(
      text = if (expanded) nativeString("Close Chat Picker") else nativeString("Choose Chats to Mute"),
      onClick = { expanded = !expanded },
      modifier = Modifier.fillMaxWidth(),
    )
    if (expanded) {
      val titles = chatNotificationMuteTitles(sessions)
      val matches =
        (mutedSessionKeys + titles.keys).filter { key ->
          search.isBlank() || key.contains(search.trim(), ignoreCase = true) || titles[key]?.contains(search.trim(), ignoreCase = true) == true
        }
      val visible = matches.take(NOTIFICATION_PICKER_RESULT_LIMIT)
      ClawTextField(value = search, onValueChange = { search = it }, placeholder = nativeString("Search chats"))
      if (visible.isEmpty()) {
        Text(text = nativeString("No matching chats."), style = ClawTheme.type.body, color = ClawTheme.colors.textMuted)
      }
      ClawSeparatedColumn(items = visible) { key ->
        SettingsToggleListRow(
          SettingsToggleRow(
            title = titles[key] ?: key,
            subtitle = key,
            icon = Icons.Default.NotificationsOff,
            checked = key in mutedSessionKeys,
            onCheckedChange = { checked ->
              edit { it.copy(mutedSessionKeys = if (checked) it.mutedSessionKeys + key else it.mutedSessionKeys - key) }
            },
          ),
        )
      }
      if (matches.size > visible.size) {
        Text(
          text = nativeString("Showing \${visible.size} of \${matches.size}. Refine search for more.", visible.size, matches.size),
          style = ClawTheme.type.caption,
          color = ClawTheme.colors.textMuted,
        )
      }
    }
  }
}

private fun chatNotificationMuteTitles(sessions: List<ChatSessionEntry>): Map<String, String> =
  sessions
    .mapNotNull { session ->
      val agentId = session.ownerAgentId ?: if (session.key.startsWith("agent:")) "" else return@mapNotNull null
      chatNotificationSessionKey(agentId, session.key) to notificationThreadTitle(session)
    }.toMap()

@Composable
private fun AndroidNotificationChannelsRow() {
  val context = LocalContext.current
  var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
  RefreshOnResume(LocalLifecycleOwner.current, context) {
    allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
  }
  ClawPanel {
    ClawListItem(
      title = nativeString("Android notification channels"),
      subtitle =
        if (allowed) {
          nativeString("Set sound, vibration, and Do Not Disturb for each alert type.")
        } else {
          nativeString("Android is blocking OpenClaw notifications. Tap to allow them.")
        },
      trailing = {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = ClawTheme.colors.textMuted)
      },
      onClick = { openAppNotificationSettings(context) },
    )
  }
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
