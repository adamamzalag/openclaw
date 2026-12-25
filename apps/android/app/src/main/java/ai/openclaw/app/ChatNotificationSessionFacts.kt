package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.SESSION_UNREAD_ACK_CAPABILITY
import ai.openclaw.app.gateway.GatewayRequestNotEnqueued
import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
  val markedUnreadAt: Long?,
  val unread: Boolean?,
  val runSummary: NotificationRunSummary? = null,
  val lastRunId: String? = null,
  val startedAt: Long? = null,
  val lastReadAt: Long? = null,
  val activityBrief: String? = null,
  val worker: Boolean = false,
) {
  fun briefFor(runId: String): String? = activityBrief?.takeIf { lastRunId == runId && unread == true }

  val isRead: Boolean get() = unread == false && markedUnreadAt == null

  /** A command reply, which has no run of its own, looks the same as a missed newer run, so both count. */
  fun endsWithAnotherRun(runId: String): Boolean = lastRunId != null && lastRunId != runId

  /** A starting run clears [lastRunId], so until it settles only [startedAt] reveals it. */
  fun hasRunNewerThan(
    notified: NotificationSession,
    runId: String,
  ): Boolean = endsWithAnotherRun(runId) || (lastRunId == null && (notified.lastRunId != null || startedAt != notified.startedAt))
}

internal enum class NotificationMarkResult {
  Read,
  Superseded,
  Failed,
}

internal data class NotificationRunSummary(
  val runId: String,
  val text: String,
)

private val settledSummaryHealth = setOf("done", "waiting-on-user")

internal sealed interface NotificationSessionLookup {
  data object ConfirmedHiddenOrExcluded : NotificationSessionLookup

  data object AgentMismatch : NotificationSessionLookup

  data object Incognito : NotificationSessionLookup

  data object SilencedWorker : NotificationSessionLookup

  data object Unavailable : NotificationSessionLookup

  data class Resolved(
    val facts: NotificationSession,
  ) : NotificationSessionLookup
}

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
  suspend fun session(owner: ChatComposerOwner): NotificationSession? = (lookup(owner) as? NotificationSessionLookup.Resolved)?.facts

  suspend fun lookup(
    owner: ChatComposerOwner,
    replyPreferences: ChatNotificationPreferences? = null,
  ): NotificationSessionLookup =
    try {
      withTimeoutOrNull(3_000) {
        val silenceWorkers = replyPreferences?.helperWorkerAlertsEnabled == false
        val includeBrief = replyPreferences?.compactPreviewsEnabled == true && lease.supportsMethod("sessions.activitySummary.ensure")
        val result = lookupPages(owner, silenceWorkers, involvingMe = true, includeBrief = includeBrief)
        if (result == NotificationSessionLookup.ConfirmedHiddenOrExcluded && silenceWorkers && replyPreferences.sessionScope == ChatNotificationSessionScope.All) {
          lookupPages(owner, silenceWorkers = true, involvingMe = false)
        } else {
          result
        }
      } ?: NotificationSessionLookup.Unavailable
    } catch (_: Exception) {
      currentCoroutineContext().ensureActive()
      NotificationSessionLookup.Unavailable
    }

  private suspend fun lookupPages(
    owner: ChatComposerOwner,
    silenceWorkers: Boolean,
    involvingMe: Boolean,
    includeBrief: Boolean = false,
  ): NotificationSessionLookup {
    if (isIncognitoChatSessionKey(owner.sessionKey)) return NotificationSessionLookup.Incognito
    if (owner.gatewayStableId != lease.endpointStableId || !owner.routingVerified) return NotificationSessionLookup.AgentMismatch
    var offset = 0
    repeat(5) {
      if (!isCurrent()) return NotificationSessionLookup.Unavailable
      val params =
        buildJsonObject {
          put("agentId", owner.agentId)
          put("includeGlobal", true)
          put("includeUnknown", false)
          put("archived", "all")
          put("limit", 100)
          put("offset", offset)
          put("involvingMe", involvingMe)
          if (includeBrief) put("includeActivitySummary", true)
        }
      val response = lease.request("sessions.list", params.toString(), 3_000)
      if (!isCurrent()) return NotificationSessionLookup.Unavailable
      val page = Json.parseToJsonElement(response) as? JsonObject ?: return NotificationSessionLookup.Unavailable
      val rows = page["sessions"] as? JsonArray ?: return NotificationSessionLookup.Unavailable
      val matches = rows.filterIsInstance<JsonObject>().filter { it["key"] == JsonPrimitive(owner.sessionKey) }
      if (matches.isNotEmpty()) {
        if (matches.any { it["incognito"] == JsonPrimitive(true) }) return NotificationSessionLookup.Incognito
        if (matches.any { "agentId" in it && it["agentId"] != JsonPrimitive(owner.agentId) }) return NotificationSessionLookup.AgentMismatch
        if (silenceWorkers && matches.any { it.isWorker() }) return NotificationSessionLookup.SilencedWorker
        if (!involvingMe || matches.any { it["hiddenFromInvolvingMe"] == JsonPrimitive(true) }) return NotificationSessionLookup.ConfirmedHiddenOrExcluded
        val row = matches.singleOrNull() ?: return NotificationSessionLookup.Unavailable
        val facts = row.notificationSession(owner) ?: return NotificationSessionLookup.Unavailable
        return NotificationSessionLookup.Resolved(facts)
      }
      if (page["hasMore"] != JsonPrimitive(true)) return NotificationSessionLookup.ConfirmedHiddenOrExcluded
      offset = page.number("nextOffset")?.intOrNull?.takeIf { it > offset } ?: return NotificationSessionLookup.Unavailable
    }
    return NotificationSessionLookup.Unavailable
  }

  /** A successful patch can be a stale no-op. Only the authoritative list can confirm the read. */
  suspend fun markRead(
    expected: NotificationSession,
    runId: String,
    admit: (() -> Unit) -> Boolean,
  ): NotificationMarkResult {
    if (!supportsMarkRead) return NotificationMarkResult.Failed
    val owner = expected.owner
    val before = session(owner) ?: return NotificationMarkResult.Failed
    if (!isCurrent()) return NotificationMarkResult.Failed
    if (before.isRead && before.lastRunId != null) return NotificationMarkResult.Read
    if (before.sessionId != expected.sessionId) return NotificationMarkResult.Superseded
    val settledReply = expected.isRead && expected.lastRunId != runId && before.lastRunId == runId
    if (before.hasRunNewerThan(expected, runId) ||
      (before.markedUnreadAt != null && before.markedUnreadAt != expected.markedUnreadAt && !settledReply)
    ) {
      return NotificationMarkResult.Superseded
    }
    val params =
      buildJsonObject {
        put("key", owner.sessionKey)
        put("agentId", owner.agentId)
        put("expectedSessionId", expected.sessionId)
        put("unread", false)
        put("expectedMarkedUnreadAt", before.markedUnreadAt?.let(::JsonPrimitive) ?: JsonNull)
      }
    val result =
      lease.request("sessions.patch", params.toString(), 3_000) { enqueue ->
        if (!isCurrent() || !admit(enqueue)) throw GatewayRequestNotEnqueued("Notification retired")
      }
    val response = Json.parseToJsonElement(result) as? JsonObject ?: return NotificationMarkResult.Failed
    if (response["ok"] != JsonPrimitive(true) || response["key"] != JsonPrimitive(owner.sessionKey)) return NotificationMarkResult.Failed
    val after = session(owner) ?: return NotificationMarkResult.Failed
    return when {
      after.sessionId != expected.sessionId -> NotificationMarkResult.Superseded
      after.isRead -> NotificationMarkResult.Read
      after.hasRunNewerThan(before, runId) || after.markedUnreadAt != before.markedUnreadAt -> NotificationMarkResult.Superseded
      else -> NotificationMarkResult.Failed
    }
  }
}

private fun JsonObject.number(key: String): JsonPrimitive? = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }

private fun JsonObject.isWorker(): Boolean =
  isWorkerSession(
    isBackground = number("isBackground")?.booleanOrNull,
    subagentRunState = this["subagentRunState"].asJsonStringOrNull(),
    spawnDepth = number("spawnDepth")?.intOrNull,
    createdVia = nonBlankString("createdVia"),
    parentSessionKey = this["parentSessionKey"].asJsonStringOrNull(),
    spawnedBy = this["spawnedBy"].asJsonStringOrNull(),
    sidebarRoot = number("sidebarRoot")?.booleanOrNull,
  )

private fun JsonObject.notificationSession(owner: ChatComposerOwner): NotificationSession? {
  if (get("hiddenFromInvolvingMe") != JsonPrimitive(false)) return null
  if ("incognito" in this && get("incognito") != JsonPrimitive(false)) return null
  return sessionSnapshot(owner)
}

internal fun JsonObject.notificationSessionChange(gatewayId: String): NotificationSession? {
  val row = this["session"].asObjectOrNull() ?: this
  val key = this["sessionKey"].asJsonStringOrNull() ?: row["key"].asJsonStringOrNull() ?: return null
  val agentId = this["agentId"].asJsonStringOrNull() ?: row["agentId"].asJsonStringOrNull() ?: row["ownerAgentId"].asJsonStringOrNull() ?: resolveAgentIdFromMainSessionKey(key) ?: return null
  if (key.startsWith("agent:") && resolveAgentIdFromMainSessionKey(key) != agentId) return null
  if ("key" in row && row["key"] != JsonPrimitive(key)) return null
  if ("agentId" in row && row["agentId"] != JsonPrimitive(agentId)) return null
  if ("ownerAgentId" in row && row["ownerAgentId"] != JsonPrimitive(agentId)) return null
  if ("sessionId" in this && this["sessionId"] != row["sessionId"]) return null
  return row.sessionSnapshot(ChatComposerOwner(gatewayId, agentId, key))
}

private fun JsonObject.sessionSnapshot(owner: ChatComposerOwner): NotificationSession? {
  val id = this["sessionId"].asJsonStringOrNull()?.takeIf { it.isNotBlank() } ?: return null
  val marker =
    when (get("markedUnreadAt")) {
      null, JsonNull -> null
      else -> number("markedUnreadAt")?.longOrNull?.takeIf { it >= 0 } ?: return null
    }
  return NotificationSession(
    owner = owner,
    sessionId = id,
    markedUnreadAt = marker,
    unread = number("unread")?.booleanOrNull,
    runSummary = notificationRunSummary(),
    lastRunId = nonBlankString("lastRunId"),
    startedAt = number("startedAt")?.longOrNull,
    lastReadAt = number("lastReadAt")?.longOrNull,
    activityBrief = notificationActivityBrief(),
    worker = isWorker(),
  )
}

private fun JsonObject.notificationActivityBrief(): String? {
  val recap = get("activitySummary").asObjectOrNull() ?: return null
  if (recap["state"] != JsonPrimitive("current") || get("unread") != JsonPrimitive(true)) return null
  if (get("hiddenFromInvolvingMe") != JsonPrimitive(false) || ("incognito" in this && get("incognito") != JsonPrimitive(false))) return null
  if (get("status") != JsonPrimitive("done") || get("hasActiveRun") == JsonPrimitive(true)) return null
  if (get("lastRunId").asJsonStringOrNull().isNullOrBlank()) return null
  val ended = number("endedAt")?.longOrNull ?: return null
  val updated = recap.number("updatedAt")?.longOrNull ?: return null
  if (ended <= 0 || updated < ended) return null
  return recap["text"].asJsonStringOrNull()?.let(NotificationBriefFormatter::activityBrief)
}

private fun JsonObject.notificationRunSummary(): NotificationRunSummary? {
  val digest = get("observerDigest").asObjectOrNull() ?: return null
  if (digest.nonBlankString("health") !in settledSummaryHealth) return null
  return NotificationRunSummary(
    runId = digest.nonBlankString("runId") ?: return null,
    text = digest.nonBlankString("headline") ?: return null,
  )
}
