package ai.openclaw.app.push

import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.resolveChatComposerRoutingOwner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal class PushDestination(
  val owner: ChatComposerOwner?,
)

/** A push carries no authorization. Resolve attention IDs only from the newly connected viewer's inbox. */
internal suspend fun NodeRuntime.resolvePushDestination(
  tap: PushTap,
  route: PushRoute,
): PushDestination? =
  withTimeoutOrNull(10_000) {
    val scope = ChatNotificationScope(tap.gateway, tap.viewer)
    if (chatNotificationSettings.first { it?.scope?.gatewayStableId == tap.gateway }?.scope != scope) return@withTimeoutOrNull null

    fun chatTarget(
      key: String,
      agent: String?,
    ): PushDestination? {
      val session = if (key == "main") mainSessionKey.value else key
      val owner = resolveChatComposerRoutingOwner(tap.gateway, gatewayDefaultAgentId.value, session, mainSessionKey.value) ?: return null
      if (agent != null && owner.agentId != agent) return null
      return PushDestination(owner)
    }

    when (route) {
      is PushRoute.Chat -> {
        chatTarget(route.session, route.agent)
      }

      is PushRoute.Question -> {
        val prompts = chat.questions.first { rows -> rows.any { it.record.id == route.id } }
        val record = prompts.singleOrNull { it.record.id == route.id }?.record ?: return@withTimeoutOrNull null
        if (record.status != "pending" || record.expiresAtMs <= System.currentTimeMillis()) return@withTimeoutOrNull null
        chatTarget(record.sessionKey ?: return@withTimeoutOrNull null, record.agentId)
      }

      is PushRoute.Approval -> {
        refreshExecApprovals()
        val inbox = execApprovalInbox.first { state -> state.approvals.any { it.id == route.id } }
        val row = inbox.approvals.singleOrNull { it.id == route.id } ?: return@withTimeoutOrNull null
        if (row.conflictingSession || row.allowedDecisions.isEmpty() || (row.expiresAtMs ?: 0) <= System.currentTimeMillis()) return@withTimeoutOrNull null
        val key = row.sessionKey ?: return@withTimeoutOrNull PushDestination(null)
        chatTarget(key, row.agentId)
      }
    }
  }
