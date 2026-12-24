package ai.openclaw.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Alert families the operator can switch independently. */
internal enum class ChatNotificationCategory {
  Reply,
  Approval,
  Question,
}

/** Mirrors the Gateway's push notification scopes. */
@Serializable
internal enum class ChatNotificationSessionScope {
  @SerialName("involving-me")
  InvolvingMe,

  @SerialName("all")
  All,
}

/** Owner of one set of preferences. A null profile is a connection the Gateway confirmed has none. */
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
  /** Empty allows every agent. */
  val allowedAgentIds: Set<String> = emptySet(),
  /** Values come from [chatNotificationSessionKey], so agents sharing a bare key stay separate. */
  val mutedSessionKeys: Set<String> = emptySet(),
)

/** Preferences for the verified viewer of the current connection. */
internal data class ChatNotificationSettings(
  val scope: ChatNotificationScope,
  val preferences: ChatNotificationPreferences,
  /** False on a shared gateway that does not know who this phone belongs to. */
  val canVerifyInvolvement: Boolean = true,
)

internal data class ChatNotificationEvent(
  val category: ChatNotificationCategory,
  val agentId: String,
  val sessionKey: String,
)

/** What the current connection proved about the viewer's relationship to an event's chat. */
internal enum class ChatNotificationInvolvement {
  /** Not involved, or the lookup could not prove it. Both must stay silent. */
  Unverified,

  /** The Gateway listed this chat as involving the signed-in profile. */
  Involved,

  /** The Gateway confirmed there are no separate people to tell apart. */
  SingleUser,
}

/** Agent-qualified key: "main" and "global" exist once per agent. */
internal fun chatNotificationSessionKey(
  agentId: String,
  sessionKey: String,
): String = if (sessionKey.startsWith("agent:")) sessionKey else "agent:$agentId:$sessionKey"

/** Shared gate for replies, approvals, and questions. */
internal fun shouldNotifyChatEvent(
  policy: ChatNotificationPreferences,
  event: ChatNotificationEvent,
  involvement: ChatNotificationInvolvement,
): Boolean {
  if (!policy.enabled || event.agentId.isBlank() || event.sessionKey.isBlank()) return false
  val categoryEnabled =
    when (event.category) {
      ChatNotificationCategory.Reply -> policy.repliesEnabled
      ChatNotificationCategory.Approval -> policy.approvalsEnabled
      ChatNotificationCategory.Question -> policy.questionsEnabled
    }
  if (!categoryEnabled) return false
  if (policy.allowedAgentIds.isNotEmpty() && event.agentId !in policy.allowedAgentIds) return false
  if (chatNotificationSessionKey(event.agentId, event.sessionKey) in policy.mutedSessionKeys) return false
  return when (policy.sessionScope) {
    ChatNotificationSessionScope.All -> true
    ChatNotificationSessionScope.InvolvingMe -> involvement != ChatNotificationInvolvement.Unverified
  }
}
