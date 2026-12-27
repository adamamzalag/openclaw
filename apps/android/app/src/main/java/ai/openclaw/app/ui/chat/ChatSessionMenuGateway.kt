package ai.openclaw.app.ui.chat

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatSessionMutationBinding
import ai.openclaw.app.chat.ChatSessionPatch
import ai.openclaw.app.operatorScopesAllowSessionWrite
import ai.openclaw.app.operatorScopesAllowWrite
import ai.openclaw.app.ui.SessionManagementAction
import ai.openclaw.app.ui.SessionManagementItem
import ai.openclaw.app.ui.sessionManagementItems
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal data class ChatSessionMenuAccess(
  val management: List<SessionManagementItem> = emptyList(),
  val appearance: Boolean = false,
  val fork: Boolean = false,
  val assign: Boolean = false,
  val sharing: Boolean = false,
)

internal fun chatSessionMenuAccess(
  session: ChatSessionEntry?,
  scopes: Collection<String>,
  supports: (String) -> Boolean,
  pinAccess: PersonalSessionPinAccess,
  canMove: Boolean,
  identified: Boolean,
  now: Long = System.currentTimeMillis(),
): ChatSessionMenuAccess {
  if (session == null || session.sessionId.isNullOrBlank() || !operatorScopesAllowSessionWrite(scopes, session.sharingRole)) return ChatSessionMenuAccess()
  val fullWrite = operatorScopesAllowWrite(scopes)
  val manages = session.sharingRole in setOf(null, "owner", "admin")
  val active = session.archived != true
  val patch = supports("sessions.patch") && manages
  val management =
    sessionManagementItems(session, pinAccess, now, canMoveToFolder = canMove)
      .filter { item ->
        item.enabled &&
          when (item.action) {
            SessionManagementAction.Delete -> manages && fullWrite && supports("sessions.delete")
            else -> patch
          }
      }
  return ChatSessionMenuAccess(
    management = management,
    appearance = active && patch,
    fork = active && manages && session.modelSelectionLocked != true && supports("sessions.create"),
    assign = active && fullWrite && identified && supports("sessions.assignOwner"),
    sharing = active && fullWrite && session.sharingRole in setOf("owner", "admin") && supports("session.members.list") && supports("session.visibility.set"),
  )
}

/** The socket and durable row are captured at menu open, not when a nested picker finishes. */
internal class ChatSessionMenuGateway(
  private val viewModel: MainViewModel,
  val session: ChatSessionEntry,
  private val binding: ChatSessionMutationBinding,
) {
  fun current(): Boolean {
    if (!binding.isCurrent()) return false
    val row = viewModel.chatSessions.value.firstOrNull { it.key == session.key } ?: return false
    if (viewModel.writableChatSession(row) != row) return false
    return row.ownerAgentId == session.ownerAgentId && row.sessionId == session.sessionId &&
      row.sharingRole == session.sharingRole && row.archived == session.archived &&
      row.modelSelectionLocked == session.modelSelectionLocked
  }

  suspend fun fork(fromLastCompleted: Boolean) {
    fun canFork() = current() && (fromLastCompleted || viewModel.chatSessions.value.none { it.key == session.key && it.hasActiveRun == true })
    if (!canFork()) return
    val child = viewModel.forkChatSession(session.key, session.ownerAgentId, fromLastCompleted, ownerCurrent = ::current, canFork = ::canFork) ?: return
    if (current()) viewModel.switchChatSession(child, session.ownerAgentId)
  }

  suspend fun patch(patch: ChatSessionPatch) {
    if (current()) viewModel.patchChatSession(patch, binding)
  }

  private suspend fun request(
    method: String,
    body: JsonObject,
  ): JsonObject {
    check(current() && binding.lease.supportsMethod(method) && operatorScopesAllowWrite(viewModel.operatorScopes.value))
    val response =
      binding.lease.request(method, body.toString()) { enqueue ->
        check(current() && operatorScopesAllowWrite(viewModel.operatorScopes.value))
        enqueue()
      }
    check(current())
    return Json.parseToJsonElement(response).jsonObject
  }

  suspend fun assign(
    type: String,
    id: String,
  ) {
    val params =
      buildJsonObject {
        put("key", session.key)
        session.ownerAgentId?.let { put("agentId", it) }
        putJsonObject("owner") {
          put("type", type)
          put("id", id)
        }
      }
    check(request("sessions.assignOwner", params)["ok"] == JsonPrimitive(true))
    viewModel.refreshChatSessions()
  }

  private fun sharingParams(visibility: String? = null) =
    buildJsonObject {
      put("sessionKey", session.key)
      session.ownerAgentId?.let { put("agentId", it) }
      visibility?.let { put("visibility", it) }
    }

  suspend fun visibilityChoices(): List<String> {
    val response = request("session.members.list", sharingParams())
    check(response["role"] in setOf(JsonPrimitive("admin"), JsonPrimitive("owner")))
    val allowed = response["allowedVisibilities"] as? JsonArray ?: return emptyList()
    return listOf("draft", "read-only", "suggest", "shared").filter { JsonPrimitive(it) in allowed }
  }

  suspend fun setVisibility(value: String) {
    check(
      viewModel.chatSessions.value
        .firstOrNull { it.key == session.key }
        ?.visibility == session.visibility,
    )
    val response = request("session.visibility.set", sharingParams(value))
    check(response["ok"] == JsonPrimitive(true) && response["visibility"] == JsonPrimitive(value))
    viewModel.refreshChatSessions()
  }
}
