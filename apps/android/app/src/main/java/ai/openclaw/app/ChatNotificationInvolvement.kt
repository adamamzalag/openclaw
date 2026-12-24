package ai.openclaw.app

import ai.openclaw.app.gateway.GatewayMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val INVOLVEMENT_PAGE_SIZE = 100
private const val INVOLVEMENT_MAX_PAGES = 5
private const val INVOLVEMENT_MAX_ATTEMPTS = 3

internal typealias ChatNotificationRequest = suspend (method: String, params: JsonObject) -> JsonObject?

internal sealed interface ChatNotificationViewer {
  data class Profile(
    val id: String,
  ) : ChatNotificationViewer

  data object SingleUser : ChatNotificationViewer

  data object Unidentified : ChatNotificationViewer
}

/** Returns null when the Gateway gave no usable answer, so a later check can retry. */
internal suspend fun resolveProfilelessChatNotificationViewer(
  advertisesMethod: (String) -> Boolean?,
  request: ChatNotificationRequest,
): ChatNotificationViewer? {
  val identityMethods = listOf(GatewayMethod.UsersSelf.rawValue, GatewayMethod.UsersPrefsGet.rawValue)
  if (identityMethods.all { advertisesMethod(it) == false }) return ChatNotificationViewer.Unidentified
  val identity = request(GatewayMethod.UsersPrefsGet.rawValue, buildJsonObject { putJsonArray("keys") { add(JsonPrimitive("ui.theme")) } })
  if (identity?.get("status").asJsonStringOrNull() != "no_durable_identity") return null
  if (advertisesMethod(GatewayMethod.UsersList.rawValue) == false) return ChatNotificationViewer.Unidentified
  return when (rosterProvesSingleUser(request)) {
    true -> ChatNotificationViewer.SingleUser
    false -> ChatNotificationViewer.Unidentified
    null -> null
  }
}

/** Null means the roster was malformed and proves nothing either way. */
private suspend fun rosterProvesSingleUser(request: ChatNotificationRequest): Boolean? {
  val profiles = request(GatewayMethod.UsersList.rawValue, JsonObject(emptyMap()))?.get("profiles") as? JsonArray ?: return null
  var people = 0
  for (entry in profiles) {
    val profile = entry.asObjectOrNull() ?: return null
    if (profile["id"].asJsonStringOrNull().isNullOrBlank()) return null
    if (profile["mergedInto"] == JsonNull) {
      people++
    } else if (profile["mergedInto"].asJsonStringOrNull().isNullOrBlank()) {
      return null
    }
  }
  return people == 1
}

/** Tracks which chats involve one viewer on one connection. Replace it when either changes. */
internal class ChatNotificationInvolvementTracker(
  val viewer: ChatNotificationViewer,
  private val receivesSessionChanges: () -> Boolean,
  private val request: ChatNotificationRequest,
) {
  private data class VerifiedKeys(
    val revision: Long = 0,
    val keys: Set<String> = emptySet(),
  )

  private val verified = MutableStateFlow(VerifiedKeys())
  private val lookupMutex = Mutex()

  fun invalidate() = verified.update { VerifiedKeys(revision = it.revision + 1) }

  suspend fun involvement(
    agentId: String,
    sessionKey: String,
  ): ChatNotificationInvolvement =
    when (viewer) {
      // The Gateway does not announce new people, so an earlier roster cannot vouch for this alert.
      ChatNotificationViewer.SingleUser,
      ChatNotificationViewer.Unidentified,
      -> if (proves { rosterProvesSingleUser(request) == true }) ChatNotificationInvolvement.SingleUser else ChatNotificationInvolvement.Unverified

      is ChatNotificationViewer.Profile -> if (involvesProfile(agentId, sessionKey)) ChatNotificationInvolvement.Involved else ChatNotificationInvolvement.Unverified
    }

  private suspend fun proves(lookup: suspend () -> Boolean): Boolean =
    try {
      lookup()
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Throwable) {
      false
    }

  private suspend fun involvesProfile(
    agentId: String,
    sessionKey: String,
  ): Boolean =
    lookupMutex.withLock {
      val target = chatNotificationSessionKey(agentId, sessionKey)
      proves {
        repeat(INVOLVEMENT_MAX_ATTEMPTS) {
          val started = verified.value
          if (target in started.keys) return@proves true
          findInvolvedSession(agentId, target, started.revision)?.let { return@proves it }
        }
        false
      }
    }

  private suspend fun findInvolvedSession(
    agentId: String,
    target: String,
    revision: Long,
  ): Boolean? {
    // Without live invalidations, a remembered answer could outlast the viewer's access.
    val retain = receivesSessionChanges()
    var offset = 0
    repeat(INVOLVEMENT_MAX_PAGES) {
      val page = request(GatewayMethod.SessionsList.rawValue, involvementParams(agentId, offset)) ?: return false
      val keys = (page["sessions"] as? JsonArray).mapObjects { row -> row.involvedSessionKey(agentId) }.toSet()
      val current = verified.updateAndGet { if (retain && it.revision == revision) it.copy(keys = it.keys + keys) else it }
      if (current.revision != revision) return null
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
