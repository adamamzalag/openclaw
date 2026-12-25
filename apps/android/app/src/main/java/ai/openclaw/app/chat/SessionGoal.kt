package ai.openclaw.app.chat

import ai.openclaw.app.asLongOrNull
import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.asStringOrNull
import ai.openclaw.app.gateway.GatewayMethod
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.nonBlankString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Advertised by Gateways whose chat.send accepts a session-goal-start intent. */
internal const val SESSION_GOAL_START_CAPABILITY = "session-goal-start-v1"

/** The Gateway's objective limit, in UTF-16 units. */
internal const val SESSION_GOAL_MAX_CHARS = 16_000

enum class ChatGoalStatus(
  val wireValue: String,
) {
  Active("active"),
  Paused("paused"),
  Blocked("blocked"),
  UsageLimited("usage_limited"),
  BudgetLimited("budget_limited"),
  Complete("complete"),
}

/** A session's Goal as its row projects it (packages/gateway-protocol/src/schema/sessions-goal.ts). */
data class ChatSessionGoal(
  val id: String,
  val objective: String,
  val status: ChatGoalStatus,
  val updatedAt: Long,
  val tokensUsed: Long = 0L,
  val tokenBudget: Long? = null,
  val note: String? = null,
)

/** Null for a Goal this build cannot show; it never drops the session row that carried it. */
internal fun parseSessionGoal(element: JsonElement?): ChatSessionGoal? {
  val obj = element.asObjectOrNull() ?: return null
  val status = obj["status"].asStringOrNull()
  return ChatSessionGoal(
    id = obj.nonBlankString("id") ?: return null,
    objective = obj["objective"].asStringOrNull() ?: return null,
    status = ChatGoalStatus.entries.firstOrNull { it.wireValue == status } ?: return null,
    updatedAt = obj["updatedAt"].asLongOrNull() ?: return null,
    tokensUsed = obj["tokensUsed"].asLongOrNull()?.coerceAtLeast(0L) ?: 0L,
    tokenBudget = obj["tokenBudget"].asLongOrNull()?.takeIf { it > 0L },
    note = obj.nonBlankString("lastStatusNote"),
  )
}

/** What the connected Gateway can do with Goals. Starting one is a chat.send intent, not a sessions.goal method. */
internal data class ChatGoalSupport(
  val update: Boolean = false,
  val clear: Boolean = false,
  val start: Boolean = false,
) {
  val any: Boolean get() = update || clear || start
}

internal sealed interface ChatGoalAction {
  /** [completed] is the achieved Goal this one replaces. The Gateway refuses to replace an unfinished one. */
  data class Start(
    val objective: String,
    val completed: ChatSessionGoal? = null,
  ) : ChatGoalAction

  data class Edit(
    val goalId: String,
    val objective: String,
  ) : ChatGoalAction

  data class Clear(
    val goalId: String,
  ) : ChatGoalAction

  fun targets(goalId: String?): Boolean =
    when (this) {
      is Start -> false
      is Edit -> goalId == this.goalId
      is Clear -> goalId == this.goalId
    }

  fun appliesTo(goal: ChatSessionGoal?): Boolean =
    when (this) {
      is Start -> goal?.id == completed?.id && goal?.updatedAt == completed?.updatedAt && (goal == null || goal.status == ChatGoalStatus.Complete)
      is Edit -> goal?.id == goalId && goal.status != ChatGoalStatus.Complete
      is Clear -> goal?.id == goalId
    }
}

/** A chat's Goal change in progress, or the reason its last one failed. */
internal data class ChatGoalMutation(
  val sessionId: String,
  val action: ChatGoalAction,
  val saving: Boolean,
  val error: String? = null,
)

/** One decision. Sending it again with the same [operationId] cannot apply it twice. */
internal data class ChatGoalRequest(
  val sessionId: String,
  val action: ChatGoalAction,
  val operationId: String,
  val issuedAtMs: Long,
) {
  val method: String
    get() =
      when (action) {
        is ChatGoalAction.Start -> GatewayMethod.ChatSend.rawValue
        is ChatGoalAction.Edit -> GatewayMethod.SessionsGoalUpdate.rawValue
        is ChatGoalAction.Clear -> GatewayMethod.SessionsGoalClear.rawValue
      }

  fun supportedBy(lease: GatewaySession.RequestLease): Boolean = if (action is ChatGoalAction.Start) lease.supportsCapability(SESSION_GOAL_START_CAPABILITY) else lease.supportsMethod(method)

  /** Goal params reject unknown fields, and name their session fence sessionId rather than expectedSessionId. */
  fun params(
    sessionKey: String,
    agentId: String,
  ): JsonObject =
    buildJsonObject {
      put("sessionKey", JsonPrimitive(sessionKey))
      put("agentId", JsonPrimitive(agentId))
      put("sessionId", JsonPrimitive(sessionId))
      when (action) {
        is ChatGoalAction.Start -> {
          put("message", JsonPrimitive(action.objective))
          put("idempotencyKey", JsonPrimitive(operationId))
          put(
            "intent",
            buildJsonObject {
              put("kind", JsonPrimitive("session-goal-start"))
              put("version", JsonPrimitive(1))
              put("issuedAtMs", JsonPrimitive(issuedAtMs))
              action.completed?.let { completed ->
                put(
                  "expectedCompletedGoal",
                  buildJsonObject {
                    put("id", JsonPrimitive(completed.id))
                    put("updatedAt", JsonPrimitive(completed.updatedAt))
                  },
                )
              }
            },
          )
        }

        is ChatGoalAction.Edit -> {
          putGoalIdentity(action.goalId)
          put("action", JsonPrimitive("edit"))
          put("objective", JsonPrimitive(action.objective))
        }

        is ChatGoalAction.Clear -> {
          putGoalIdentity(action.goalId)
        }
      }
    }

  private fun JsonObjectBuilder.putGoalIdentity(goalId: String) {
    put("goalId", JsonPrimitive(goalId))
    put("operationId", JsonPrimitive(operationId))
    put("issuedAtMs", JsonPrimitive(issuedAtMs))
  }
}

/** The web's token count: 950, 1.2k, 184k, 1.5m (src/shared/session-goal-display.ts). */
internal fun formatGoalTokens(value: Long): String {
  fun scaled(
    unit: Long,
    suffix: String,
  ): String {
    if (value >= unit * 10) return "${(value + unit / 2) / unit}$suffix"
    val tenths = (value + unit / 20) / (unit / 10)
    val fraction = tenths % 10
    return (tenths / 10).toString() + (if (fraction == 0L) "" else ".$fraction") + suffix
  }
  return when {
    value <= 0L -> "0"
    value < 1_000L -> value.toString()
    value < 999_500L -> scaled(1_000L, "k")
    else -> scaled(1_000_000L, "m")
  }
}

/** "184k/500k" against a budget, "184k" without one, nothing before any use. */
internal fun formatGoalUsage(goal: ChatSessionGoal): String? =
  when {
    goal.tokenBudget != null -> "${formatGoalTokens(goal.tokensUsed)}/${formatGoalTokens(goal.tokenBudget)}"
    goal.tokensUsed > 0L -> formatGoalTokens(goal.tokensUsed)
    else -> null
  }
