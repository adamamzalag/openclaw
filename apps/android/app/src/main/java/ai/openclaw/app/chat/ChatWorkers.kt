package ai.openclaw.app.chat

import ai.openclaw.app.asArrayOrNull
import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.asStringOrNull
import ai.openclaw.app.isWorkerSession
import ai.openclaw.app.resolveAgentIdFromMainSessionKey
import kotlinx.serialization.json.JsonElement

/** Finished workers older than this stay in the thread list, not above the composer. */
internal const val RECENT_WORKER_WINDOW_MS = 24L * 60L * 60L * 1000L

internal enum class ChatWorkerState {
  Running,
  Queued,

  /** Its own turn ended, but workers it started are still going. */
  WaitingOnWorkers,
  Paused,
  Done,
  Failed,
  Stopped,
  TimedOut,
  Interrupted,
  Idle,
  ;

  val working: Boolean get() = this == Running || this == Queued || this == WaitingOnWorkers

  /** Paused work is unfinished, but nothing is running that Stop could end. */
  val unfinished: Boolean get() = working || this == Paused
}

internal data class ChatWorker(
  val session: ChatSessionEntry,
  val state: ChatWorkerState,
  /** The one run Stop may end. Null when nothing runs, or when several runs make the target ambiguous. */
  val stopRunId: String?,
) {
  val key: String get() = session.key
  val agentId: String? get() = resolveAgentIdFromMainSessionKey(session.key) ?: session.ownerAgentId
  val finishedAtMs: Long? get() = session.endedAt ?: session.lastActivityAt ?: session.updatedAtMs
}

/** The Gateway's answer for one parent. Rows of other agents never reach the session drawer, so they live here. */
internal data class ChatWorkerRoster(
  val parentKey: String? = null,
  val selectionGeneration: Long = -1L,
  val rows: List<ChatSessionEntry> = emptyList(),
  val loading: Boolean = false,
  val loaded: Boolean = false,
  val failed: Boolean = false,
) {
  fun isFor(
    parentKey: String,
    selectionGeneration: Long,
  ): Boolean = this.parentKey == parentKey && this.selectionGeneration == selectionGeneration
}

/**
 * Applies one event about a worker to what the roster last knew of it. A row that names another parent stays, but no longer
 * projects into this chat. A run the event does not restate can no longer be stopped until the roster is read again.
 */
internal fun reconcileWorkerRow(
  known: ChatSessionEntry?,
  event: ChatSessionEntry,
  parentKeys: Set<String>,
  declaresParent: Boolean,
  fullSnapshot: Boolean,
): ChatSessionEntry {
  if (known == null) return event
  if (event.isOlderThan(known)) return known.copy(activeRunIds = null)
  val merged = mergeChatSessionEntry(existing = known, next = event, replaceRunActivity = fullSnapshot)
  val row = if (event.hasActiveRunIdsMetadata) merged else merged.copy(activeRunIds = null)
  val parentKey = event.parentSessionKey ?: event.spawnedBy
  return when {
    fullSnapshot -> row.copy(parentSessionKey = event.parentSessionKey, spawnedBy = event.spawnedBy)
    declaresParent && parentKey !in parentKeys -> row.copy(parentSessionKey = parentKey, spawnedBy = parentKey)
    else -> row
  }
}

internal data class ChatWorkers(
  val all: List<ChatWorker> = emptyList(),
  /** Counted by the summary pill; swarm members keep their own pill. */
  val working: Int = 0,
  val paused: Int = 0,
  val recentlyFinished: Int = 0,
  /** The parent reports background work that no known row explains yet. */
  val unlistedActivity: Boolean = false,
) {
  val unfinished: List<ChatWorker> get() = all.filter { it.state.unfinished }
  val finished: List<ChatWorker> get() = all.filterNot { it.state.unfinished }

  /** Includes swarm members: Stop reflects every kind of background work. */
  val active: Boolean get() = unlistedActivity || all.any { it.state.working }
  val pillVisible: Boolean get() = working > 0 || paused > 0 || recentlyFinished > 0 || unlistedActivity
}

internal fun chatWorkerState(session: ChatSessionEntry): ChatWorkerState {
  val status = session.status?.trim()?.lowercase()
  val runState = session.subagentRunState?.trim()?.lowercase()
  val running = isSessionRunActive(session.hasActiveRun, session.status)
  return when {
    runState == "paused" -> ChatWorkerState.Paused
    running || runState == "active" -> if (status == "queued" || (!running && status.isNullOrEmpty())) ChatWorkerState.Queued else ChatWorkerState.Running
    session.hasActiveSubagentRun == true -> ChatWorkerState.WaitingOnWorkers
    status == "failed" || status == "error" -> ChatWorkerState.Failed
    status == "killed" || status == "aborted" || status == "cancelled" -> ChatWorkerState.Stopped
    status == "timeout" -> ChatWorkerState.TimedOut
    status == "interrupted" || runState == "interrupted" -> ChatWorkerState.Interrupted
    status == "done" || session.endedAt != null -> ChatWorkerState.Done
    else -> ChatWorkerState.Idle
  }
}

internal fun chatWorkerStopRunId(
  session: ChatSessionEntry,
  state: ChatWorkerState = chatWorkerState(session),
): String? {
  if (state != ChatWorkerState.Running && state != ChatWorkerState.Queued) return null
  return session.activeRunIds
    .orEmpty()
    .map(String::trim)
    .filter(String::isNotEmpty)
    .distinct()
    .singleOrNull()
}

private fun ChatSessionEntry.isWorker(): Boolean =
  isWorkerSession(
    isBackground = isBackground,
    subagentRunState = subagentRunState,
    spawnDepth = spawnDepth,
    createdVia = createdVia,
    parentSessionKey = parentSessionKey,
    spawnedBy = spawnedBy,
    sidebarRoot = sidebarRoot,
  )

/** The same chat can be named with or without its agent prefix. */
internal fun chatSessionKeyAliases(
  sessionKey: String,
  agentId: String?,
): Set<String> =
  buildSet {
    val key = sessionKey.trim()
    if (key.isEmpty()) return@buildSet
    add(key)
    val keyAgent = resolveAgentIdFromMainSessionKey(key)
    if (keyAgent == null && agentId != null) add("agent:$agentId:$key")
  }

internal fun chatWorkerParentKeys(
  sessionKey: String,
  owner: ChatComposerOwner,
): Set<String> = chatSessionKeyAliases(sessionKey, owner.agentId) + chatSessionKeyAliases(owner.sessionKey, owner.agentId)

/** Events update live rows first, so a live row only loses to a roster row the Gateway changed later. */
private fun ChatSessionEntry.isOlderThan(other: ChatSessionEntry): Boolean = updatedAtMs != null && other.updatedAtMs != null && updatedAtMs < other.updatedAtMs

/** Projects one chat's direct workers from the newest row of each: a worker that moved to another chat leaves this one. */
internal fun projectChatWorkers(
  parent: ChatSessionEntry?,
  parentKeys: Set<String>,
  live: List<ChatSessionEntry>,
  roster: List<ChatSessionEntry> = emptyList(),
  swarmGroupIds: Set<String> = emptySet(),
  nowMs: Long,
): ChatWorkers {
  val parents = if (parent == null) parentKeys else parentKeys + parent.key
  val rows = LinkedHashMap<String, ChatSessionEntry>()
  (roster + live).forEach { row ->
    val parentKey = row.parentSessionKey ?: row.spawnedBy ?: return@forEach
    if (rows[row.key]?.let(row::isOlderThan) == true) return@forEach
    if (parentKey !in parents || row.key in parents || row.archived == true || !row.isWorker()) {
      rows.remove(row.key)
      return@forEach
    }
    rows[row.key] = row
  }
  val workers =
    rows.values
      .map { row ->
        val state = chatWorkerState(row)
        ChatWorker(row, state, chatWorkerStopRunId(row, state))
      }.sortedWith(
        compareBy<ChatWorker> {
          when {
            it.state.working -> 0
            it.state == ChatWorkerState.Paused -> 1
            else -> 2
          }
        }.thenByDescending { if (it.state.unfinished) it.session.startedAt ?: it.session.updatedAtMs ?: 0L else it.finishedAtMs ?: 0L }
          .thenBy { it.key },
      )
  val counted = workers.filter { it.session.swarmGroupId == null || it.session.swarmGroupId !in swarmGroupIds }
  val anyActive = workers.any { it.state.working }
  // A worker's own row can carry this flag for its own run, which is not work it handed out.
  val reported = parent?.hasActiveSubagentRun == true && parent.subagentRunState != "active"
  return ChatWorkers(
    all = workers,
    working = counted.count { it.state.working },
    paused = counted.count { it.state == ChatWorkerState.Paused },
    recentlyFinished =
      counted.count { worker ->
        !worker.state.unfinished && worker.state != ChatWorkerState.Idle &&
          (worker.finishedAtMs?.let { nowMs - it < RECENT_WORKER_WINDOW_MS } == true)
      },
    unlistedActivity = reported && !anyActive && swarmGroupIds.isEmpty(),
  )
}

internal enum class ChatStopAction {
  /** Nothing runs in this chat or behind it. */
  None,

  /** End this chat's one run. */
  AbortRun,

  /** End this chat's one run after saying that the Gateway may end its workers with it. */
  ConfirmRun,

  /** Only workers can be stopped, one at a time, by name, never all at once. */
  InspectWorkers,

  /** Work is running that cannot be stopped from here. */
  ReadOnly,
}

/** [canStopParent] needs both the permission and one exact run; [canStopWorkers] is the permission alone. */
internal fun resolveChatStopAction(
  parentActive: Boolean,
  workersActive: Boolean,
  canStopParent: Boolean,
  canStopWorkers: Boolean,
): ChatStopAction =
  when {
    parentActive && canStopParent -> if (workersActive) ChatStopAction.ConfirmRun else ChatStopAction.AbortRun
    workersActive && canStopWorkers -> ChatStopAction.InspectWorkers
    parentActive || workersActive -> ChatStopAction.ReadOnly
    else -> ChatStopAction.None
  }

/** The run a Stop button was drawn for. It never applies to a later run or another chat. */
internal data class ChatStopTarget(
  val selection: ChatSelection,
  val runId: String,
)

internal enum class ChatStopResult {
  Sent,

  /** The chat, its run or the permission changed. Nothing was sent. */
  Refused,

  /** Workers run now that the user was not told about. Nothing was sent. */
  NeedsConfirmation,
}

internal data class ChatWorkerStop(
  val runId: String,
  val failed: Boolean = false,
)

internal data class ChatWorkerMessage(
  val role: String,
  val text: String,
)

internal sealed interface ChatWorkerOutput {
  data object Loading : ChatWorkerOutput

  data object Unavailable : ChatWorkerOutput

  data class Loaded(
    val messages: List<ChatWorkerMessage>,
  ) : ChatWorkerOutput
}

internal fun parseChatWorkerOutput(
  root: JsonElement,
  sessionKey: String,
): ChatWorkerOutput {
  val preview =
    root
      .asObjectOrNull()
      ?.get("previews")
      .asArrayOrNull()
      ?.mapNotNull { it.asObjectOrNull() }
      ?.firstOrNull { it["key"].asStringOrNull() == sessionKey } ?: return ChatWorkerOutput.Unavailable
  val messages =
    preview["items"].asArrayOrNull().orEmpty().mapNotNull { item ->
      val message = item.asObjectOrNull() ?: return@mapNotNull null
      val text = message["text"].asStringOrNull()?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
      ChatWorkerMessage(role = message["role"].asStringOrNull().orEmpty(), text = text)
    }
  return when (preview["status"].asStringOrNull()) {
    "ok", "empty" -> ChatWorkerOutput.Loaded(messages)
    else -> ChatWorkerOutput.Unavailable
  }
}

/** Resolves the session a chat was started from. A row the Gateway keeps top-level has no parent to return to. */
internal fun chatParentSessionKey(session: ChatSessionEntry?): String? {
  if (session == null || session.sidebarRoot == true) return null
  return listOf(session.parentSessionKey, session.spawnedBy)
    .firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
    ?.takeUnless { it == session.key }
}

/** Accepts [candidate] as the parent only when its key and its owner both agree. */
internal fun validatedChatParent(
  parentKey: String,
  childAgentId: String?,
  candidate: ChatSessionEntry?,
): ChatSessionEntry? {
  if (candidate == null || candidate.archived == true) return null
  val expectedAgent = resolveAgentIdFromMainSessionKey(parentKey) ?: childAgentId
  val candidateAgent = resolveAgentIdFromMainSessionKey(candidate.key) ?: candidate.ownerAgentId ?: return null
  if (expectedAgent != null && !candidateAgent.equals(expectedAgent, ignoreCase = true)) return null
  val aliases = chatSessionKeyAliases(parentKey, expectedAgent) + parentKey
  if (candidate.key !in aliases && parentKey !in chatSessionKeyAliases(candidate.key, candidateAgent)) return null
  return candidate.copy(ownerAgentId = candidateAgent)
}
