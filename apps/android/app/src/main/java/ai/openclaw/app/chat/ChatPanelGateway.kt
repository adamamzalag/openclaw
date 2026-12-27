package ai.openclaw.app.chat

import ai.openclaw.app.GatewayWorkspaceFile
import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.parseWorkspaceFile
import ai.openclaw.app.parseWorkspaceListing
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
internal const val SIDE_CHAT_QUESTION_MAX_CHARS = 400
private const val SIDE_CHAT_TIMEOUT_MS = 180_000L
private const val PANEL_READ_TIMEOUT_MS = 30_000L

/** Sends one request to exactly the named Gateway, or fails when that is no longer the connected one. */
internal fun interface ChatPanelRequester {
  suspend fun request(
    gatewayStableId: String,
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
    extra: JsonObjectBuilder.() -> Unit = {},
  ): JsonObject {
    val params =
      buildJsonObject {
        put(keyName, target.sessionKey)
        target.agentId?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
        extra()
      }
    return parse(requester.request(target.gatewayStableId, method, params.toString(), timeoutMs), method)
  }

  private fun parse(
    payload: String,
    method: String,
  ): JsonObject = json.parseToJsonElement(payload).asObjectOrNull() ?: error("invalid $method response")

  suspend fun details(target: ChatPanelTarget): ChatSessionDetails {
    val session = call(target, "sessions.describe", keyName = "key")["session"].asObjectOrNull()
    return session?.let(::parseChatSessionDetails) ?: ChatSessionDetails()
  }

  suspend fun files(
    target: ChatPanelTarget,
    folder: String? = null,
    search: String? = null,
  ): ChatPanelFiles =
    parseChatPanelFiles(
      call(target, "sessions.files.list") {
        folder?.takeIf(String::isNotEmpty)?.let { put("path", it) }
        search?.takeIf(String::isNotEmpty)?.let { put("search", it) }
      },
    )

  suspend fun file(
    target: ChatPanelTarget,
    path: String,
  ): GatewayWorkspaceFile? = parseChatPanelFileContent(call(target, "sessions.files.get") { put("path", path) })

  /** The agent's workspace, for a Gateway that does not list files per chat. It knows nothing about reads or writes. */
  suspend fun workspaceFiles(
    target: ChatPanelTarget,
    folder: String?,
  ): ChatPanelFiles {
    val listing =
      parseWorkspaceListing(workspaceCall(target, "agents.workspace.list", folder)) ?: error("agents.workspace.list returned no listing")
    return ChatPanelFiles(
      entries = listing.entries.map { ChatPanelFile(path = it.path, name = it.name, directory = it.isDirectory, size = it.size) },
      truncated = listing.entries.size < listing.totalEntries,
    )
  }

  suspend fun workspaceFile(
    target: ChatPanelTarget,
    path: String,
  ): GatewayWorkspaceFile? = parseWorkspaceFile(workspaceCall(target, "agents.workspace.get", path))

  private suspend fun workspaceCall(
    target: ChatPanelTarget,
    method: String,
    path: String?,
  ): JsonObject {
    val params =
      buildJsonObject {
        put("agentId", target.agentId?.takeIf { it.isNotBlank() } ?: "main")
        path?.takeIf(String::isNotEmpty)?.let { put("path", it) }
      }
    return parse(requester.request(target.gatewayStableId, method, params.toString(), PANEL_READ_TIMEOUT_MS), method)
  }

  suspend fun outputs(target: ChatPanelTarget): List<ChatPanelOutput> = parseChatPanelOutputs(call(target, "artifacts.list"))

  suspend fun processes(target: ChatPanelTarget): List<ChatPanelProcess> = parseChatPanelProcesses(call(target, "sessions.processes.list", keyName = "key"))

  suspend fun sideChat(target: ChatPanelTarget): List<ChatSideExchange> = parseChatSideExchanges(call(target, "sessions.companion.state"))

  suspend fun askSideChat(
    target: ChatPanelTarget,
    askId: String,
    question: String,
  ) {
    call(target, "sessions.companion.ask", timeoutMs = SIDE_CHAT_TIMEOUT_MS) {
      put("askId", askId)
      put("question", question)
    }
  }

  /** Ends one running question, or with no [cancelAskId] clears the whole side chat. */
  suspend fun resetSideChat(
    target: ChatPanelTarget,
    cancelAskId: String? = null,
  ) {
    call(target, "sessions.companion.reset") { cancelAskId?.let { put("cancelAskId", it) } }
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
    requester.request(target.gatewayStableId, SESSION_PULL_REQUESTS_SUBSCRIBE_METHOD, params.toString(), PANEL_READ_TIMEOUT_MS)
  }
}
