package ai.openclaw.app.ui.search

import ai.openclaw.app.chat.ChatSessionEntry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

internal data class SessionSearchHit(
  val session: ChatSessionEntry,
  val snippet: String?,
)

internal data class SessionSearchResult(
  val hits: List<SessionSearchHit> = emptyList(),
  val unavailable: Boolean = false,
)

internal suspend fun searchGatewaySessions(
  query: String,
  advertised: Boolean,
  current: () -> Boolean,
  request: suspend (String, String) -> String,
): SessionSearchResult {
  val term = query.trim()
  if (term.length !in 2..4096 || !current()) return SessionSearchResult()
  if (!advertised) return SessionSearchResult(unavailable = true)
  val params =
    buildJsonObject {
      put("query", term)
      put("limit", 25)
      put(
        "scope",
        buildJsonObject {
          put("archived", "all")
          put("configuredAgentsOnly", true)
          put("excludeSubagents", true)
          put("excludeCron", true)
          put("excludeSystem", true)
          put("excludeDock", true)
        },
      )
    }
  return try {
    val payload = request("sessions.search", params.toString())
    currentCoroutineContext().ensureActive()
    if (!current()) SessionSearchResult() else SessionSearchResult(parseSessionSearch(payload))
  } catch (_: Exception) {
    currentCoroutineContext().ensureActive()
    SessionSearchResult(unavailable = true)
  }
}

// Projected searches return session metadata separately from transcript hits.
internal fun parseSessionSearch(payload: String): List<SessionSearchHit> {
  val root = Json.parseToJsonElement(payload) as? JsonObject ?: error("Invalid session search response")

  fun JsonObject.field(vararg names: String): String? = names.firstNotNullOfOrNull { (get(it) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }

  fun JsonObject.key() = field("sessionKey", "key")

  fun JsonObject.title() = field("label", "title", "displayName", "derivedTitle", "autoLabel")

  fun JsonObject.owner() = field("ownerAgentId", "agentId")

  fun JsonObject.archived() = (get("archived") as? JsonPrimitive)?.booleanOrNull
  val sessions = (root["sessions"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
  val metadata = sessions.groupBy { it.key() }
  val rows = listOf("results", "matches", "messages", "sessions").firstNotNullOfOrNull { root[it] as? JsonArray } ?: error("Missing session search results")
  return rows
    .asSequence()
    .filterIsInstance<JsonObject>()
    .mapNotNull { row ->
      val key = row.key() ?: return@mapNotNull null
      val candidates = metadata[key].orEmpty().filter { row.owner() == null || it.owner() == row.owner() }
      val info = candidates.singleOrNull { row.field("sessionId") != null && it.field("sessionId") == row.field("sessionId") } ?: candidates.singleOrNull()
      if (candidates.size > 1 && info == null) return@mapNotNull null
      val session =
        ChatSessionEntry(
          key = key,
          updatedAtMs = (info?.field("updatedAt") ?: row.field("updatedAt", "timestamp"))?.toLongOrNull(),
          ownerAgentId = row.owner() ?: info?.owner(),
          displayName = row.title() ?: info?.title(),
          archived = row.archived() ?: info?.archived(),
        )
      SessionSearchHit(session, row.field("snippet", "preview", "text"))
    }.take(25)
    .toList()
}
