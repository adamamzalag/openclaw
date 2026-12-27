package ai.openclaw.app.chat

import ai.openclaw.app.GatewayWorkspaceFile
import ai.openclaw.app.asArrayOrNull
import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.asStringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI

/** The one chat every panel read and write is about. A different Gateway or chat is a different target. */
internal data class ChatPanelTarget(
  val gatewayStableId: String,
  val sessionKey: String,
  val agentId: String?,
)

/** Whether this person may read the chat's workspace. [Unknown] covers not asked, still asking, no answer and a failed one. */
internal enum class ChatWorkspaceAccess { Unknown, Allowed, Denied }

/** What the Gateway knows about a chat beyond its list row. Null or empty means it said nothing. */
internal data class ChatSessionDetails(
  val owner: String? = null,
  val participants: List<String> = emptyList(),
  val participantCount: Int = 0,
  val visibility: String? = null,
  val sharingRole: String? = null,
  val branch: String? = null,
  val repository: String? = null,
  val worktree: Boolean = false,
  val folder: String? = null,
  val workspaceAccess: ChatWorkspaceAccess = ChatWorkspaceAccess.Unknown,
)

internal enum class ChatFileActivity { Read, Written, ReadAndWritten }

internal enum class ChatFileChange { Added, Modified, Deleted, Renamed }

internal data class ChatPanelFile(
  /** The identifier the Gateway expects back; never shortened or trimmed. */
  val path: String,
  val name: String,
  val displayPath: String = path,
  val directory: Boolean = false,
  val activity: ChatFileActivity? = null,
  val change: ChatFileChange? = null,
  val size: Long? = null,
  val missing: Boolean = false,
) {
  val read: Boolean get() = activity == ChatFileActivity.Read || activity == ChatFileActivity.ReadAndWritten
  val written: Boolean get() = activity == ChatFileActivity.Written || activity == ChatFileActivity.ReadAndWritten
  val openable: Boolean get() = directory || (!missing && change != ChatFileChange.Deleted)
}

internal data class ChatPanelFiles(
  val root: String? = null,
  /** Files this chat read or wrote, wherever they are. */
  val touched: List<ChatPanelFile> = emptyList(),
  /** One folder of the workspace, or the matches for a search. */
  val entries: List<ChatPanelFile> = emptyList(),
  val truncated: Boolean = false,
)

internal data class ChatPanelOutput(
  val id: String,
  val title: String,
  val mimeType: String?,
  val sizeBytes: Long?,
)

internal enum class ChatProcessState { Running, Completed, Failed, Stopped }

internal data class ChatPanelProcess(
  val instanceId: String,
  val name: String,
  val state: ChatProcessState,
  val startedAtMs: Long,
  val endedAtMs: Long?,
  val tail: String,
  val exitCode: Long?,
)

/** One page this Gateway publishes. [address] carries no access token. */
internal data class ChatPanelPortal(
  val id: String,
  val title: String,
  val address: String?,
  val description: String?,
)

internal data class ChatPanelResearch(
  val jobId: String,
  val title: String,
  val state: String,
  val summary: String?,
)

internal data class ChatSideExchange(
  val question: String,
  val answer: String,
  val atMs: Long,
)

internal data class ChatPullRequestChecks(
  val state: String,
  val passed: Int,
  val failed: Int,
  val running: Int,
)

internal data class ChatPullRequest(
  val number: Int,
  val title: String,
  val repository: String,
  val url: String?,
  val state: String,
  val checks: ChatPullRequestChecks?,
)

internal data class ChatPullRequests(
  val pullRequests: List<ChatPullRequest> = emptyList(),
  val branch: String? = null,
  val createUrl: String? = null,
  val status: String = "ready",
)

private fun JsonObject.text(key: String): String? = this[key].asStringOrNull()?.takeIf { it.isNotBlank() }

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

private fun JsonElement?.objects(): List<JsonObject> = asArrayOrNull().orEmpty().mapNotNull { it.asObjectOrNull() }

private const val TRUSTED_REPOSITORY_HOST = "github.com"

/**
 * A pull request link that may leave the app. The Gateway also accepts its own configured GitHub host, but never tells this
 * app which one that is, so a link to any other host is dropped rather than trusted.
 */
internal fun trustedRepositoryUrl(url: String?): String? {
  val text = url?.trim() ?: return null
  val uri = runCatching { URI(text) }.getOrNull() ?: return null
  val trusted =
    uri.scheme.equals("https", ignoreCase = true) &&
      uri.host.equals(TRUSTED_REPOSITORY_HOST, ignoreCase = true) &&
      uri.rawUserInfo == null &&
      (uri.port == -1 || uri.port == 443)
  return text.takeIf { trusted }
}

/** The Gateway says null for "not blocked". A missing or unreadable answer is not a yes. */
private fun workspaceAccess(session: JsonObject): ChatWorkspaceAccess =
  when {
    session["workspaceReadDisabledReason"] is JsonNull -> ChatWorkspaceAccess.Allowed
    session.text("workspaceReadDisabledReason") != null -> ChatWorkspaceAccess.Denied
    else -> ChatWorkspaceAccess.Unknown
  }

internal fun parseChatSessionDetails(session: JsonObject): ChatSessionDetails {
  val people = session["expandedParticipants"].objects().ifEmpty { session["participants"].objects() }
  val names = people.mapNotNull { it.text("label") }.distinct()
  val worktree = session["worktree"].asObjectOrNull()
  val repository = session["repository"].asObjectOrNull()
  val folder = listOf("sessionRoot", "execCwd", "spawnedCwd", "workspaceDir").firstNotNullOfOrNull(session::text)
  return ChatSessionDetails(
    owner =
      session["owner"]
        .asObjectOrNull()
        ?.get("actor")
        .asObjectOrNull()
        ?.text("label"),
    participants = names,
    participantCount = maxOf(session.long("participantCount")?.toInt() ?: 0, people.size),
    visibility = session.text("visibility"),
    sharingRole = session.text("sharingRole"),
    branch = worktree?.text("branch") ?: repository?.text("branch"),
    repository = worktree?.text("repoRoot")?.trimEnd('/')?.substringAfterLast('/'),
    worktree = worktree != null,
    folder = folder,
    workspaceAccess = workspaceAccess(session),
  )
}

private fun fileActivity(kind: String?): ChatFileActivity? =
  when (kind) {
    "read" -> ChatFileActivity.Read
    "modified" -> ChatFileActivity.Written
    "mixed" -> ChatFileActivity.ReadAndWritten
    else -> null
  }

internal fun mergeFileActivity(
  first: ChatFileActivity?,
  second: ChatFileActivity?,
): ChatFileActivity? =
  when {
    first == null -> second
    second == null || first == second -> first
    else -> ChatFileActivity.ReadAndWritten
  }

internal fun parseChatPanelFiles(root: JsonObject): ChatPanelFiles {
  val touched = LinkedHashMap<String, ChatPanelFile>()
  root["files"].objects().forEach { file ->
    val path = file["path"].asStringOrNull()?.takeIf(String::isNotEmpty) ?: return@forEach
    val display = file["workspacePath"].asStringOrNull()?.takeIf(String::isNotEmpty) ?: path
    // The Gateway lists a file once for reading and once for writing.
    val known = touched[display]
    touched[display] =
      ChatPanelFile(
        path = path,
        name = file.text("name") ?: display.substringAfterLast('/'),
        displayPath = display,
        activity = mergeFileActivity(known?.activity, fileActivity(file.text("kind"))),
        size = file.long("size") ?: known?.size,
        missing = file.flag("missing"),
      )
  }
  val browser = root["browser"].asObjectOrNull()
  val entries =
    browser?.get("entries").objects().mapNotNull { entry ->
      val path = entry["path"].asStringOrNull()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
      ChatPanelFile(
        path = path,
        name = entry.text("name") ?: path.substringAfterLast('/'),
        directory = entry.text("kind") == "directory",
        activity = fileActivity(entry.text("sessionKind")),
        size = entry.long("size"),
      )
    }
  return ChatPanelFiles(root = root.text("root"), touched = touched.values.toList(), entries = entries, truncated = browser?.flag("truncated") == true)
}

/** Null when the Gateway has the file but cannot show it here. */
internal fun parseChatPanelFileContent(root: JsonObject): GatewayWorkspaceFile? {
  val file = root["file"].asObjectOrNull() ?: return null
  val path = file["path"].asStringOrNull()?.takeIf(String::isNotEmpty) ?: return null
  if (file.flag("missing") || file.text("previewKind") == "unsupported") return null
  val content = file["content"].asStringOrNull() ?: return null
  val base64 = file.text("contentEncoding") == "base64"
  val mimeType = file.text("mimeType") ?: "text/plain"
  if (base64 && !mimeType.startsWith("image/")) return null
  return GatewayWorkspaceFile(
    path = path,
    name = file.text("name") ?: path.substringAfterLast('/'),
    size = file.long("size") ?: 0L,
    mimeType = mimeType,
    isBase64 = base64,
    content = content,
  )
}

internal fun parseChatPanelOutputs(root: JsonObject): List<ChatPanelOutput> =
  root["artifacts"].objects().mapNotNull { artifact ->
    ChatPanelOutput(
      id = artifact.text("id") ?: return@mapNotNull null,
      title = artifact.text("title") ?: return@mapNotNull null,
      mimeType = artifact.text("mimeType"),
      sizeBytes = artifact.long("sizeBytes"),
    )
  }

internal fun parseChatPanelProcesses(root: JsonObject): List<ChatPanelProcess> =
  root["processes"]
    .objects()
    .mapNotNull { process ->
      ChatPanelProcess(
        instanceId = process.text("instanceId") ?: return@mapNotNull null,
        name = process.text("name").orEmpty(),
        state =
          when (process.text("status")) {
            "running" -> ChatProcessState.Running
            "completed" -> ChatProcessState.Completed
            "failed" -> ChatProcessState.Failed
            "killed" -> ChatProcessState.Stopped
            else -> return@mapNotNull null
          },
        startedAtMs = process.long("startedAt") ?: 0L,
        endedAtMs = process.long("endedAt"),
        tail = process["tail"].asStringOrNull().orEmpty(),
        exitCode = process.long("exitCode"),
      )
    }.sortedWith(compareByDescending<ChatPanelProcess> { it.state == ChatProcessState.Running }.thenByDescending { it.startedAtMs })

internal fun parseChatPanelPortals(root: JsonObject): List<ChatPanelPortal> =
  root["portals"].objects().mapNotNull { portal ->
    ChatPanelPortal(
      id = portal.text("id") ?: return@mapNotNull null,
      title = portal.text("title") ?: return@mapNotNull null,
      address = portal.text("publicUrl")?.substringBefore('?')?.substringBefore('#'),
      description = portal.text("description"),
    )
  }

internal fun parseChatPanelResearch(root: JsonObject): List<ChatPanelResearch> =
  root["jobs"].objects().mapNotNull { job ->
    ChatPanelResearch(
      jobId = job.text("jobId") ?: return@mapNotNull null,
      title = job.text("title") ?: return@mapNotNull null,
      state = job.text("state") ?: return@mapNotNull null,
      summary = job.text("summary"),
    )
  }

internal fun parseChatSideExchanges(root: JsonObject): List<ChatSideExchange> =
  root["exchanges"].objects().mapNotNull { exchange ->
    ChatSideExchange(
      question = exchange.text("question") ?: return@mapNotNull null,
      answer = exchange.text("answer") ?: return@mapNotNull null,
      atMs = exchange.long("ts") ?: 0L,
    )
  }

/** One chat's entry in a pull request event. Null when the event is about other chats. */
internal fun parseChatPullRequests(
  payload: JsonObject,
  sessionKey: String,
): ChatPullRequests? {
  val snapshot = payload["sessions"].asObjectOrNull()?.get(sessionKey).asObjectOrNull() ?: return null
  val branch = snapshot["branch"].asObjectOrNull()
  return ChatPullRequests(
    pullRequests =
      snapshot["pullRequests"].objects().mapNotNull { pull ->
        val checks = pull["checks"].asObjectOrNull()
        ChatPullRequest(
          number = pull.long("number")?.toInt() ?: return@mapNotNull null,
          title = pull.text("title").orEmpty(),
          repository = listOfNotNull(pull.text("owner"), pull.text("repo")).joinToString("/"),
          url = trustedRepositoryUrl(pull.text("url")),
          state = pull.text("state") ?: return@mapNotNull null,
          checks =
            checks?.text("state")?.let { state ->
              ChatPullRequestChecks(state, checks.long("passed")?.toInt() ?: 0, checks.long("failed")?.toInt() ?: 0, checks.long("running")?.toInt() ?: 0)
            },
        )
      },
    branch = branch?.text("branch"),
    createUrl = trustedRepositoryUrl(branch?.text("createUrl")),
    status = snapshot.text("status") ?: "ready",
  )
}
