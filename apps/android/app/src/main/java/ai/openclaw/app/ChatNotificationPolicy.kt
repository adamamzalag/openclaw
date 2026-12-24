package ai.openclaw.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

internal enum class ChatNotificationCategory {
  Reply,
  Approval,
  Question,
}

@Serializable
internal enum class ChatNotificationSessionScope {
  @SerialName("involving-me")
  InvolvingMe,

  @SerialName("all")
  All,
}

internal data class ChatNotificationScope(
  val gatewayStableId: String,
  val viewerProfileId: String?,
) {
  init {
    require(gatewayStableId.isNotBlank())
    require(viewerProfileId == null || viewerProfileId.isNotBlank())
  }
}

@Serializable
internal data class ChatNotificationPreferences(
  val enabled: Boolean = true,
  val repliesEnabled: Boolean = true,
  val approvalsEnabled: Boolean = true,
  val questionsEnabled: Boolean = true,
  val sessionScope: ChatNotificationSessionScope = ChatNotificationSessionScope.InvolvingMe,
  val allowedAgentIds: Set<String> = emptySet(),
  val mutedSessionKeys: Set<String> = emptySet(),
  val outsideAppAlertsEnabled: Boolean = false,
  val helperWorkerAlertsEnabled: Boolean = false,
  val compactPreviewsEnabled: Boolean = true,
)

internal data class ChatNotificationSettings(
  val scope: ChatNotificationScope,
  val preferences: ChatNotificationPreferences,
  val canVerifyInvolvement: Boolean = true,
)

internal data class ChatNotificationEvent(
  val category: ChatNotificationCategory,
  val agentId: String,
  val sessionKey: String,
)

internal enum class ChatNotificationInvolvement {
  Unverified,
  Involved,
  SingleUser,
}

/** Agent-qualified key: "main" and "global" exist once per agent. */
internal fun chatNotificationSessionKey(
  agentId: String,
  sessionKey: String,
): String = if (sessionKey.startsWith("agent:")) sessionKey else "agent:$agentId:$sessionKey"

private val incognitoSessionKeyPattern =
  Regex("^\\s*agent:[^:]+:(?:dashboard|subagent|internal-session-effects):incognito-[^:]*[^\\s:]\\s*$", RegexOption.IGNORE_CASE)

internal fun isIncognitoChatSessionKey(sessionKey: String): Boolean = incognitoSessionKeyPattern.matches(sessionKey)

private val workerSessionKeyPattern =
  Regex(
    "^(?:agent:[^:]+:)?(?:(?:subagent|cron|heartbeat|hook|boot|webhook|harness|acp|internal-session-effects)(?::|$)|dreaming-narrative-)|:heartbeat$",
    RegexOption.IGNORE_CASE,
  )

internal fun isWorkerSession(
  isBackground: Boolean?,
  subagentRunState: String?,
  spawnDepth: Int?,
  createdVia: String?,
  parentSessionKey: String?,
  spawnedBy: String?,
  sidebarRoot: Boolean?,
): Boolean =
  isBackground == true || subagentRunState != null || (spawnDepth ?: 0) > 0 ||
    (sidebarRoot != true && (spawnedBy != null || (parentSessionKey != null && createdVia != "operator")))

private val outsidePeerKinds = setOf("channel", "direct", "dm", "group")
private val internalSessionRoots =
  setOf(
    "a2a",
    "acp",
    "agent",
    "app",
    "boot",
    "channel",
    "cron",
    "dashboard",
    "direct",
    "dm",
    "explicit",
    "group",
    "harness",
    "heartbeat",
    "hook",
    "internal-session-effects",
    "main",
    "node",
    "run",
    "sessions_send",
    "subagent",
    "thread",
    "topic",
    "voice",
    "webchat",
    "webhook",
  )

/** Mirrors the Gateway's channel peer key shapes. A stored delivery channel can outlive the outside turn that set it. */
internal fun isOutsideMessagingSessionKey(sessionKey: String): Boolean {
  val segments =
    sessionKey
      .trim()
      .lowercase(Locale.ROOT)
      .substringBeforeLast(":thread:")
      .split(':')
  val parts = if (segments.first() == "agent") segments.drop(2) else segments
  val channel = parts.firstOrNull()
  if (channel.isNullOrBlank() || channel in internalSessionRoots || channel.startsWith("node-")) return false
  if (parts.size >= 3 && parts[1] in outsidePeerKinds) return parts[2].isNotBlank()
  return parts.size >= 4 && parts[1].isNotBlank() && parts[2] in outsidePeerKinds && parts[3].isNotBlank()
}

private fun ChatNotificationEvent.sessionBelongsToAgent(): Boolean = !sessionKey.trimStart().startsWith("agent:", ignoreCase = true) || resolveAgentIdFromMainSessionKey(sessionKey) == agentId

/** The choices that need no conversation. An event without an agent cannot pass an agent filter. */
internal fun allowsChatNotification(
  policy: ChatNotificationPreferences,
  category: ChatNotificationCategory,
  agentId: String?,
): Boolean {
  if (!policy.enabled) return false
  val categoryEnabled =
    when (category) {
      ChatNotificationCategory.Reply -> policy.repliesEnabled
      ChatNotificationCategory.Approval -> policy.approvalsEnabled
      ChatNotificationCategory.Question -> policy.questionsEnabled
    }
  return categoryEnabled && (policy.allowedAgentIds.isEmpty() || agentId in policy.allowedAgentIds)
}

internal fun shouldNotifyChatEvent(
  policy: ChatNotificationPreferences,
  event: ChatNotificationEvent,
  involvement: ChatNotificationInvolvement,
): Boolean {
  if (event.agentId.isBlank() || event.sessionKey.isBlank() || isIncognitoChatSessionKey(event.sessionKey) || !event.sessionBelongsToAgent()) return false
  if (!allowsChatNotification(policy, event.category, event.agentId)) return false
  if (chatNotificationSessionKey(event.agentId, event.sessionKey) in policy.mutedSessionKeys) return false
  if (event.category == ChatNotificationCategory.Reply) {
    if (!policy.outsideAppAlertsEnabled && isOutsideMessagingSessionKey(event.sessionKey)) return false
    if (!policy.helperWorkerAlertsEnabled && workerSessionKeyPattern.containsMatchIn(event.sessionKey.trim())) return false
  }
  return when (policy.sessionScope) {
    ChatNotificationSessionScope.All -> true
    ChatNotificationSessionScope.InvolvingMe -> involvement != ChatNotificationInvolvement.Unverified
  }
}
