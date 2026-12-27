package ai.openclaw.app.chat

import ai.openclaw.app.GatewayWorkspaceFile
import ai.openclaw.app.asObjectOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal const val SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD = "controlUi.sessionPullRequests.subscribe"
internal const val SESSION_PULL_REQUESTS_CHANGED_EVENT = "controlUi.sessionPullRequests.changed"
internal const val PORTAL_LIST_METHOD = "portal.list"
internal const val RESEARCH_LIST_METHOD = "deep-research.view.v1.list"
internal const val SIDE_CHAT_QUESTION_MAX_CHARS = 400
private const val SIDE_CHAT_TIMEOUT_MS = 180_000L
private const val PANEL_READ_TIMEOUT_MS = 30_000L

/**
 * Sends one request to exactly the named Gateway, or fails when that is no longer the connected one. With an
 * [expectedConnectionRevision] it also has to be that very connection, checked as the request goes out: a chat's workspace
 * is opened per connection, so a read that waited must not go out on the next one.
 */
internal fun interface ChatPanelRequester {
  suspend fun request(
    gatewayStableId: String,
    expectedConnectionRevision: Long?,
    method: String,
    paramsJson: String,
    timeoutMs: Long,
  ): String
}

/** The Gateway calls behind the Details and Panels sheet. Every call names its own chat. */
internal class ChatPanelGateway(
  private val requester: ChatPanelRequester,
  private val pullRequestEvents: Flow<String>,
) {
  private val json = Json { ignoreUnknownKeys = true }

  private suspend fun call(
    target: ChatPanelTarget,
    method: String,
    keyName: String = "sessionKey",
    timeoutMs: Long = PANEL_READ_TIMEOUT_MS,
    connectionRevision: Long? = null,
    extra: JsonObjectBuilder.() -> Unit = {},
  ): JsonObject {
    val params =
      buildJsonObject {
        put(keyName, target.sessionKey)
        target.agentId?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
        extra()
      }
    return parse(requester.request(target.gatewayStableId, connectionRevision, method, params.toString(), timeoutMs), method)
  }

  private fun parse(
    payload: String,
    method: String,
  ): JsonObject = json.parseToJsonElement(payload).asObjectOrNull() ?: error("invalid $method response")

  suspend fun details(target: ChatPanelTarget): ChatSessionDetails {
    val session = call(target, "sessions.describe", keyName = "key")["session"].asObjectOrNull()
    return session?.let(::parseChatSessionDetails) ?: ChatSessionDetails()
  }

  /** [connectionRevision] is the connection on which this chat's workspace was opened. */
  suspend fun files(
    target: ChatPanelTarget,
    connectionRevision: Long,
    folder: String? = null,
    search: String? = null,
  ): ChatPanelFiles =
    parseChatPanelFiles(
      call(target, "sessions.files.list", connectionRevision = connectionRevision) {
        folder?.takeIf(String::isNotEmpty)?.let { put("path", it) }
        search?.takeIf(String::isNotEmpty)?.let { put("search", it) }
      },
    )

  suspend fun file(
    target: ChatPanelTarget,
    connectionRevision: Long,
    path: String,
  ): GatewayWorkspaceFile? = parseChatPanelFileContent(call(target, "sessions.files.get", connectionRevision = connectionRevision) { put("path", path) })

  suspend fun outputs(target: ChatPanelTarget): List<ChatPanelOutput> = parseChatPanelOutputs(call(target, "artifacts.list"))

  suspend fun processes(target: ChatPanelTarget): List<ChatPanelProcess> = parseChatPanelProcesses(call(target, "sessions.processes.list", keyName = "key"))

  /** Portals belong to the Gateway rather than to one chat, so this call names no chat. */
  suspend fun portals(target: ChatPanelTarget): List<ChatPanelPortal> = parseChatPanelPortals(parse(requester.request(target.gatewayStableId, null, PORTAL_LIST_METHOD, "{}", PANEL_READ_TIMEOUT_MS), PORTAL_LIST_METHOD))

  suspend fun research(target: ChatPanelTarget): List<ChatPanelResearch> = parseChatPanelResearch(call(target, RESEARCH_LIST_METHOD))

  suspend fun sideChat(target: ChatPanelTarget): List<ChatSideExchange> = parseChatSideExchanges(call(target, "sessions.companion.state"))

  /** [isCurrent] is asked right before sending: a chat that is no longer the selected one must not be written to. */
  suspend fun askSideChat(
    target: ChatPanelTarget,
    askId: String,
    question: String,
    isCurrent: () -> Boolean,
  ) {
    requireCurrent(isCurrent)
    call(target, "sessions.companion.ask", timeoutMs = SIDE_CHAT_TIMEOUT_MS) {
      put("askId", askId)
      put("question", question)
    }
  }

  /** Ends one running question, or with no [cancelAskId] clears the whole side chat. */
  suspend fun resetSideChat(
    target: ChatPanelTarget,
    cancelAskId: String? = null,
    isCurrent: () -> Boolean,
  ) {
    requireCurrent(isCurrent)
    call(target, "sessions.companion.reset") { cancelAskId?.let { put("cancelAskId", it) } }
  }

  private fun requireCurrent(isCurrent: () -> Boolean) {
    if (!isCurrent()) throw CancellationException("The selected conversation changed.")
  }

  /** Follows this chat's pull requests until cancelled. The subscription belongs to the connection, so it is always handed back. */
  suspend fun watchPullRequests(
    target: ChatPanelTarget,
    onUpdate: (ChatPullRequests) -> Unit,
  ) {
    try {
      coroutineScope {
        // Listening starts first: the answer arrives as an event and may beat the reply.
        launch(start = CoroutineStart.UNDISPATCHED) {
          pullRequestEvents.collect { payload ->
            val event = runCatching { json.parseToJsonElement(payload).asObjectOrNull() }.getOrNull()
            event?.let { parseChatPullRequests(it, target.sessionKey) }?.let(onUpdate)
          }
        }
        subscribePullRequests(target, listOf(target.sessionKey))
      }
    } finally {
      withContext(NonCancellable) { runCatching { subscribePullRequests(target, emptyList()) } }
    }
  }

  private suspend fun subscribePullRequests(
    target: ChatPanelTarget,
    keys: List<String>,
  ) {
    val params =
      buildJsonObject {
        putJsonArray("sessionKeys") { keys.forEach { add(JsonPrimitive(it)) } }
        if (keys.isNotEmpty()) putJsonArray("refreshSessionKeys") { keys.forEach { add(JsonPrimitive(it)) } }
      }
    requester.request(target.gatewayStableId, null, SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD, params.toString(), PANEL_READ_TIMEOUT_MS)
  }
}
