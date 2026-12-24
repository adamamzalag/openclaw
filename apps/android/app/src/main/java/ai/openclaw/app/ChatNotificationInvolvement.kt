package ai.openclaw.app

import ai.openclaw.app.gateway.GatewayMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val INVOLVEMENT_PAGE_SIZE = 100
private const val INVOLVEMENT_MAX_PAGES = 5

internal typealias ChatNotificationRequest = suspend (method: String, params: JsonObject) -> JsonObject?

internal sealed interface ChatNotificationViewer {
  data class Profile(
    val id: String,
  ) : ChatNotificationViewer

  data object SingleUser : ChatNotificationViewer

  /** Several people use this Gateway, but this connection is not signed in as any of them. */
  data object SharedWithoutProfile : ChatNotificationViewer
}

/**
 * Classifies a connection that has no usable users.self profile. A failed lookup is not proof of a
 * single-user Gateway, so anything short of the Gateway's explicit answer returns null.
 */
internal suspend fun resolveProfilelessChatNotificationViewer(
  advertisesMethod: (String) -> Boolean?,
  request: ChatNotificationRequest,
): ChatNotificationViewer? {
  val identityMethods = listOf(GatewayMethod.UsersSelf.rawValue, GatewayMethod.UsersPrefsGet.rawValue)
  // Gateways that predate profiles cannot separate people.
  if (identityMethods.all { advertisesMethod(it) == false }) return ChatNotificationViewer.SingleUser
  val identity = request(GatewayMethod.UsersPrefsGet.rawValue, buildJsonObject { putJsonArray("keys") { add(JsonPrimitive("ui.theme")) } })
  if (identity?.get("status").asJsonStringOrNull() != "no_durable_identity") return null
  if (advertisesMethod(GatewayMethod.UsersList.rawValue) == false) return ChatNotificationViewer.SingleUser
  val profiles = request(GatewayMethod.UsersList.rawValue, JsonObject(emptyMap()))?.get("profiles").asArrayOrNull() ?: return null
  val people = profiles.count { it.asObjectOrNull().nonBlankString("mergedInto") == null }
  return if (people > 1) ChatNotificationViewer.SharedWithoutProfile else ChatNotificationViewer.SingleUser
}

/** Tracks which chats involve one viewer on one connection. Replace it when either changes. */
internal class ChatNotificationInvolvementTracker(
  val viewer: ChatNotificationViewer,
  private val request: ChatNotificationRequest,
) {
  private data class VerifiedKeys(
    val revision: Long = 0,
    val keys: Set<String> = emptySet(),
  )

  private val verified = MutableStateFlow(VerifiedKeys())
  private val lookupMutex = Mutex()

  /** Ownership and membership can change with any session update, so proof does not outlive one. */
  fun invalidate() = verified.update { VerifiedKeys(revision = it.revision + 1) }

  suspend fun involvement(
    agentId: String,
    sessionKey: String,
  ): ChatNotificationInvolvement =
    when (viewer) {
      ChatNotificationViewer.SingleUser -> ChatNotificationInvolvement.SingleUser
      ChatNotificationViewer.SharedWithoutProfile -> ChatNotificationInvolvement.Unverified
      is ChatNotificationViewer.Profile -> if (involvesProfile(agentId, sessionKey)) ChatNotificationInvolvement.Involved else ChatNotificationInvolvement.Unverified
    }

  private suspend fun involvesProfile(
    agentId: String,
    sessionKey: String,
  ): Boolean =
    lookupMutex.withLock {
      val target = chatNotificationSessionKey(agentId, sessionKey)
      val started = verified.value
      if (target in started.keys) return@withLock true
      try {
        findInvolvedSession(agentId, target, started.revision)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Throwable) {
        false
      }
    }

  private suspend fun findInvolvedSession(
    agentId: String,
    target: String,
    revision: Long,
  ): Boolean {
    var offset = 0
    repeat(INVOLVEMENT_MAX_PAGES) {
      val page = request(GatewayMethod.SessionsList.rawValue, involvementParams(agentId, offset)) ?: return false
      val keys = (page["sessions"] as? JsonArray).mapObjects { row -> row.involvedSessionKey(agentId) }.toSet()
      verified.update { if (it.revision == revision) it.copy(keys = it.keys + keys) else it }
      if (target in keys) return true
      if (!page.boolean("hasMore")) return false
      offset = (page["nextOffset"] as? JsonPrimitive)?.intOrNull?.takeIf { it > offset } ?: return false
    }
    return false
  }

  private fun involvementParams(
    agentId: String,
    offset: Int,
  ): JsonObject =
    buildJsonObject {
      put("agentId", agentId)
      put("includeGlobal", true)
      put("includeUnknown", false)
      put("involvingMe", true)
      put("limit", INVOLVEMENT_PAGE_SIZE)
      if (offset > 0) put("offset", offset)
    }

  /**
   * The Gateway ignores involvingMe when the connection has no bound profile. It sets
   * hiddenFromInvolvingMe only for a bound one, so an explicit false proves the filter ran.
   */
  private fun JsonObject.involvedSessionKey(agentId: String): String? {
    val hidden = (this["hiddenFromInvolvingMe"] as? JsonPrimitive)?.takeUnless { it.isString }?.contentOrNull
    if (hidden != "false") return null
    if ((nonBlankString("agentId") ?: agentId) != agentId) return null
    return nonBlankString("key")?.let { chatNotificationSessionKey(agentId, it) }
  }
}
