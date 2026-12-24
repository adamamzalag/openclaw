package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.SESSION_UNREAD_ACK_CAPABILITY
import ai.openclaw.app.gateway.GatewayRequestNotEnqueued
import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal data class NotificationSession(
  val owner: ChatComposerOwner,
  val sessionId: String,
  val updatedAt: Long?,
  val markedUnreadAt: Long?,
  val unread: Boolean?,
)

/** Bound to the operator socket and profile that received the event, never a later selection. */
internal class NotificationConnection(
  val viewer: String,
  val lease: GatewaySession.RequestLease,
  private val current: () -> Boolean,
) {
  fun isCurrent(): Boolean = current() && lease.isCurrent()

  val supportsMarkRead: Boolean
    get() = lease.supportsCapability(SESSION_UNREAD_ACK_CAPABILITY) && lease.supportsMethod("sessions.patch")

  // Full filtered rows only. A partial sidebar projection cannot prove involvement or marker absence.
  suspend fun session(owner: ChatComposerOwner): NotificationSession? =
    withTimeoutOrNull(3_000) {
      if (owner.gatewayStableId != lease.endpointStableId || !owner.routingVerified) return@withTimeoutOrNull null
      var offset = 0
      repeat(5) {
        if (!isCurrent()) return@withTimeoutOrNull null
        val params =
          buildJsonObject {
            put("agentId", owner.agentId)
            put("includeGlobal", true)
            put("includeUnknown", false)
            put("archived", "all")
            put("limit", 100)
            put("offset", offset)
            put("involvingMe", true)
          }
        val response = lease.request("sessions.list", params.toString(), 3_000)
        if (!isCurrent()) return@withTimeoutOrNull null
        val page = Json.parseToJsonElement(response) as? JsonObject ?: return@withTimeoutOrNull null
        val rows = page["sessions"] as? JsonArray ?: return@withTimeoutOrNull null
        val matches = rows.filterIsInstance<JsonObject>().filter { it["key"] == JsonPrimitive(owner.sessionKey) }
        if (matches.isNotEmpty()) return@withTimeoutOrNull matches.singleOrNull()?.notificationSession(owner)
        if (page["hasMore"] != JsonPrimitive(true)) return@withTimeoutOrNull null
        offset = page.number("nextOffset")?.intOrNull?.takeIf { it > offset } ?: return@withTimeoutOrNull null
      }
      null
    }

  /** A successful patch can be a stale no-op. Only the authoritative list can confirm the read. */
  suspend fun markRead(
    expected: NotificationSession,
    admit: (() -> Unit) -> Boolean,
  ): Boolean {
    if (!supportsMarkRead || expected.updatedAt == null || expected.unread != true) return false
    val owner = expected.owner
    val before = session(owner) ?: return false
    if (before.sessionId != expected.sessionId) return false
    if (before.unread == false && before.markedUnreadAt == null) return true
    if (before != expected || !isCurrent()) return false
    val params =
      buildJsonObject {
        put("key", owner.sessionKey)
        put("agentId", owner.agentId)
        put("expectedSessionId", expected.sessionId)
        put("unread", false)
        put("expectedMarkedUnreadAt", expected.markedUnreadAt?.let(::JsonPrimitive) ?: JsonNull)
      }
    val result =
      lease.request("sessions.patch", params.toString(), 3_000) { enqueue ->
        if (!isCurrent() || !admit(enqueue)) throw GatewayRequestNotEnqueued("Notification retired")
      }
    val response = Json.parseToJsonElement(result) as? JsonObject ?: return false
    if (response["ok"] != JsonPrimitive(true) || response["key"] != JsonPrimitive(owner.sessionKey)) return false
    val after = session(owner) ?: return false
    return after.sessionId == expected.sessionId && after.unread == false && after.markedUnreadAt == null
  }
}

private fun JsonObject.number(key: String): JsonPrimitive? = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }

private fun JsonObject.notificationSession(owner: ChatComposerOwner): NotificationSession? {
  if (get("hiddenFromInvolvingMe") != JsonPrimitive(false)) return null
  if ("incognito" in this && get("incognito") != JsonPrimitive(false)) return null
  if ("agentId" in this && get("agentId") != JsonPrimitive(owner.agentId)) return null
  val id = (get("sessionId") as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: return null
  val marker =
    when (get("markedUnreadAt")) {
      null, JsonNull -> null
      else -> number("markedUnreadAt")?.longOrNull?.takeIf { it >= 0 } ?: return null
    }
  return NotificationSession(owner, id, number("updatedAt")?.longOrNull, marker, number("unread")?.booleanOrNull)
}
