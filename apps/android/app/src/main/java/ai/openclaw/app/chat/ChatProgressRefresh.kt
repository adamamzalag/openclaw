package ai.openclaw.app.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

internal const val PROGRESS_CARD_REFRESH_METHOD = "progressCard.refresh"
internal const val PROGRESS_CARD_REFRESH_TERMINAL = "PROGRESS_CARD_REFRESH_TERMINAL"

/** The Gateway writes the new card in a background run, so the answer can take a while. */
internal const val PROGRESS_CARD_REFRESH_TIMEOUT_MS = 120_000L

internal enum class ChatProgressRefreshPhase { Pending, Updated, Failed, TimedOut }

internal data class ChatProgressRefresh(
  val idempotencyKey: String,
  /** The card on screen when asking; the Gateway's receipt replaces it with the card it really started from. */
  val baselineRevision: Int,
  val phase: ChatProgressRefreshPhase = ChatProgressRefreshPhase.Pending,
  /** The Gateway took the request; only then can a newer card be its result. */
  val accepted: Boolean = false,
  val latestRevision: Int = baselineRevision,
  /** The Gateway closed this request for good, so a retry must be a new one. */
  val terminal: Boolean = false,
)

/** The card revision the Gateway started from. Only a later one can be the refreshed card. */
internal fun parseProgressCardRefreshBaseline(element: JsonElement): Int =
  ((element as? JsonObject)?.get("revision") as? JsonPrimitive)
    ?.takeUnless { it.isString }
    ?.content
    ?.toLongOrNull()
    ?.takeIf { it in 1..Int.MAX_VALUE }
    ?.toInt()
    ?: error("Invalid progressCard.refresh response")

/** Each chat's own refresh. A late answer can only change the chat and the request it belongs to. */
internal class ChatProgressRefreshTracker(
  private val newIdempotencyKey: () -> String = { UUID.randomUUID().toString() },
) {
  private val mutableStates = MutableStateFlow<Map<ChatComposerOwner, ChatProgressRefresh>>(emptyMap())
  val states: StateFlow<Map<ChatComposerOwner, ChatProgressRefresh>> = mutableStates.asStateFlow()

  /** Null while one is already running. A retry of an unconfirmed request repeats it instead of starting a second run. */
  @Synchronized
  fun begin(
    owner: ChatComposerOwner,
    currentRevision: Int,
  ): ChatProgressRefresh? {
    val previous = states.value[owner]
    if (previous?.phase == ChatProgressRefreshPhase.Pending) return null
    val unconfirmed = previous?.takeIf { it.phase != ChatProgressRefreshPhase.Updated && !it.terminal }
    val next =
      ChatProgressRefresh(
        idempotencyKey = unconfirmed?.idempotencyKey ?: newIdempotencyKey(),
        baselineRevision = unconfirmed?.baselineRevision ?: currentRevision,
        latestRevision = currentRevision,
      )
    mutableStates.value += owner to next
    return next
  }

  @Synchronized
  fun accepted(
    owner: ChatComposerOwner,
    idempotencyKey: String,
    baselineRevision: Int,
  ) = update(owner, idempotencyKey) { it.copy(accepted = true, baselineRevision = baselineRevision).settled() }

  @Synchronized
  fun cardLoaded(
    owner: ChatComposerOwner,
    revision: Int,
  ) {
    val key = states.value[owner]?.idempotencyKey ?: return
    update(owner, key) { it.copy(latestRevision = maxOf(it.latestRevision, revision)).settled() }
  }

  @Synchronized
  fun failed(
    owner: ChatComposerOwner,
    idempotencyKey: String,
    terminal: Boolean,
  ) = update(owner, idempotencyKey) {
    if (it.phase == ChatProgressRefreshPhase.Pending) it.copy(phase = ChatProgressRefreshPhase.Failed, terminal = terminal) else it
  }

  @Synchronized
  fun timedOut(
    owner: ChatComposerOwner,
    idempotencyKey: String,
  ) = update(owner, idempotencyKey) {
    if (it.phase == ChatProgressRefreshPhase.Pending) it.copy(phase = ChatProgressRefreshPhase.TimedOut) else it
  }

  @Synchronized
  fun clear() {
    mutableStates.value = emptyMap()
  }

  private fun update(
    owner: ChatComposerOwner,
    idempotencyKey: String,
    change: (ChatProgressRefresh) -> ChatProgressRefresh,
  ) {
    val current = states.value[owner]?.takeIf { it.idempotencyKey == idempotencyKey } ?: return
    mutableStates.value += owner to change(current)
  }

  private fun ChatProgressRefresh.settled(): ChatProgressRefresh =
    if (accepted && latestRevision > baselineRevision && phase != ChatProgressRefreshPhase.Failed) {
      copy(phase = ChatProgressRefreshPhase.Updated)
    } else {
      this
    }
}
