package ai.openclaw.app.chat

import ai.openclaw.app.takeUtf16Safe
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal const val CHAT_DRAFT_STORE_MAX_DRAFTS = 24
internal const val CHAT_DRAFT_STORE_MAX_TEXT_CHARS = 64 * 1024
private const val CHAT_DRAFT_STORE_MAX_FILE_BYTES = 8L * 1024L * 1024L
private const val CHAT_DRAFT_STORE_WRITE_DELAY_MS = 250L
private const val CHAT_DRAFT_STORE_VERSION = 1

/** Unsent composer text. [pendingCommandId] marks a send the durable outbox has not confirmed yet. */
internal data class StoredChatDraft(
  val owner: ChatComposerOwner,
  val text: String,
  val pendingCommandId: String? = null,
)

/** Drafts from an Activity's saved state and the store revision they were saved at. */
internal data class SavedChatDrafts(
  val drafts: List<StoredChatDraft> = emptyList(),
  val revision: Long = 0L,
)

private val incognitoSessionKey = Regex("agent:[^:]+:[^:]+:incognito-", RegexOption.IGNORE_CASE)

/**
 * Only a verified Gateway chat may reach the disk. An unbound draft could be claimed by whichever
 * Gateway is selected next, incognito chats must leave no copy, and catalog or unknown keys are
 * placeholders. packages/session-url-contract/src/session-key.ts marks incognito in the key itself.
 */
internal fun ChatComposerOwner.keepsDraftOnDisk(): Boolean =
  !gatewayStableId.isNullOrBlank() &&
    routingVerified &&
    !incognitoSessionKey.containsMatchIn(sessionKey) &&
    !isReactionCatalogSession(sessionKey) &&
    !sessionKey.equals("unknown", ignoreCase = true)

/**
 * Process-wide disk copy of unsent composer text, kept across force-stop and swipe-away.
 *
 * Several MainActivity tasks can each own a composer, so every composer publishes through its own
 * [Session]. A new session claims only drafts no live composer holds.
 *
 * Every change gets a revision that is stored in the file and handed to the composer's saved
 * state, so a restart can tell which of the two copies is newer.
 */
internal class ChatDraftStore(
  file: File,
  private val scope: CoroutineScope,
  private val writeDelayMs: Long = CHAT_DRAFT_STORE_WRITE_DELAY_MS,
) {
  private val json = Json { ignoreUnknownKeys = true }
  private val atomicFile = AtomicFile(file)
  private val lock = Any()
  private val writeMutex = Mutex()
  private val sessions = LinkedHashMap<Session, List<StoredChatDraft>>()

  // Null means the disk has no usable record, which is different from "every draft was cleared".
  private var unclaimed: List<StoredChatDraft>? = null
  private var loaded = false
  private var revision = 0L
  private var writtenRevision = 0L

  // Saved state older than this may still hold text of a signed-out Gateway or deleted chat.
  private var retiredRevision = 0L
  private var delayedWrite: Job? = null

  inner class Session internal constructor(
    /** What this composer starts with, oldest draft first. */
    val restored: List<StoredChatDraft>,
    internal val onRetired: (matches: (ChatComposerOwner) -> Boolean) -> Unit,
  ) {
    // Retired owners this composer has not purged yet; its publications must not bring them back.
    internal val unpurged = mutableListOf<(ChatComposerOwner) -> Boolean>()

    /**
     * Replaces everything this composer holds and returns the revision that covers it.
     * [read] runs under the store lock, so a slower caller cannot publish an older list last.
     */
    fun publish(read: () -> List<StoredChatDraft>): Long =
      synchronized(lock) {
        val previous = sessions[this] ?: return@synchronized revision
        val next = durable(read().filterNot { draft -> unpurged.any { matches -> matches(draft.owner) } })
        if (unclaimed == null) unclaimed = emptyList()
        if (next != previous) {
          sessions[this] = next
          // Sent and cleared text must leave the disk now; only edits to a kept draft may coalesce.
          markChangedLocked(immediate = previous.map { it.key } != next.map { it.key })
        }
        revision
      }

    /** Called once the composer has dropped every owner [matches] covers. */
    fun acknowledgeRetirement(matches: (ChatComposerOwner) -> Boolean): Long =
      synchronized(lock) {
        unpurged.remove(matches)
        revision
      }

    /** Leaves the drafts on disk for the next composer. */
    fun close() {
      synchronized(lock) {
        val drafts = sessions.remove(this) ?: return
        if (unclaimed != null || drafts.isNotEmpty()) unclaimed = durable(unclaimed.orEmpty() + drafts)
      }
    }
  }

  /** Reads the file off the main thread; call before the first [openSession] on a UI thread. */
  suspend fun load() = withContext(Dispatchers.IO) { synchronized(lock) { loadLocked() } }

  fun openSession(
    saved: SavedChatDrafts = SavedChatDrafts(),
    onRetired: (matches: (ChatComposerOwner) -> Boolean) -> Unit = {},
  ): Session =
    synchronized(lock) {
      loadLocked()
      val stored = unclaimed
      val restored = if (stored == null) saved.drafts else reconcileLocked(stored, saved)
      if (stored != null) unclaimed = emptyList()
      revision = maxOf(revision, saved.revision)
      Session(restored, onRetired).also { session ->
        val kept = durable(restored)
        sessions[session] = kept
        if (kept != stored.orEmpty()) markChangedLocked(immediate = true)
      }
    }

  /**
   * The disk wins unless saved state outran its last write. Text the disk never holds comes from
   * saved state alone, but not when its Gateway may have been signed out since.
   */
  private fun reconcileLocked(
    stored: List<StoredChatDraft>,
    saved: SavedChatDrafts,
  ): List<StoredChatDraft> {
    val (durable, memoryOnly) = saved.drafts.partition { it.owner.keepsDraftOnDisk() }
    val keptMemoryOnly = memoryOnly.filter { it.owner.gatewayStableId == null || saved.revision >= retiredRevision }
    if (saved.revision <= revision) return stored + keptMemoryOnly
    val newerKeys = durable.mapTo(hashSetOf()) { it.key }
    val sending = durable.filter { it.pendingCommandId != null }.mapTo(hashSetOf()) { it.owner to it.text }
    val older =
      stored.filter { draft ->
        // The pre-send copy of text that is now waiting for its outbox receipt is not a draft.
        draft.key !in newerKeys && (draft.pendingCommandId != null || (draft.owner to draft.text) !in sending)
      }
    return older + durable + keptMemoryOnly
  }

  /**
   * Erases every matching draft, claimed or not, and tells each live composer to purge its copy.
   * Until a composer acknowledges, its publications are filtered.
   */
  fun retire(matches: (ChatComposerOwner) -> Boolean) {
    val live =
      synchronized(lock) {
        loadLocked()
        unclaimed = unclaimed?.filterNot { matches(it.owner) }
        sessions.replaceAll { _, drafts -> drafts.filterNot { matches(it.owner) } }
        markChangedLocked(immediate = true)
        retiredRevision = revision
        sessions.keys.toList().onEach { it.unpurged += matches }
      }
    live.forEach { it.onRetired(matches) }
  }

  /** Returns after the retired Gateway's text is off the disk; throws when that write fails. */
  suspend fun removeGateway(gatewayStableId: String) {
    retire { it.gatewayStableId == gatewayStableId }
    flush()
  }

  /** Waits until everything published so far is on disk. A failed write is logged, not thrown. */
  suspend fun checkpoint() {
    try {
      flush()
    } catch (err: IOException) {
      Log.w("ChatDraftStore", "Could not save chat drafts", err)
    }
  }

  suspend fun flush() {
    writeMutex.withLock {
      val snapshot =
        synchronized(lock) {
          if (revision == writtenRevision) return
          val drafts = durable(unclaimed.orEmpty() + sessions.values.flatten())
          StoredDraftFile(CHAT_DRAFT_STORE_VERSION, drafts.map(::StoredDraftEntry), revision, retiredRevision)
        }
      withContext(Dispatchers.IO) { write(snapshot) }
      synchronized(lock) { writtenRevision = snapshot.revision }
    }
  }

  private fun markChangedLocked(immediate: Boolean) {
    revision += 1
    if (immediate) {
      delayedWrite?.cancel()
      delayedWrite = null
      scope.launch { checkpoint() }
    } else if (delayedWrite == null) {
      delayedWrite =
        scope.launch {
          delay(writeDelayMs)
          // Past this point the write must finish, so a later clear can no longer cancel it.
          synchronized(lock) { delayedWrite = null }
          checkpoint()
        }
    }
  }

  private fun loadLocked() {
    if (loaded) return
    loaded = true
    unclaimed =
      try {
        if (atomicFile.baseFile.length() > CHAT_DRAFT_STORE_MAX_FILE_BYTES) throw SerializationException("draft file too large")
        val stored = json.decodeFromString<StoredDraftFile>(atomicFile.readFully().decodeToString())
        if (stored.version != CHAT_DRAFT_STORE_VERSION) throw SerializationException("unknown draft file version")
        revision = stored.revision
        writtenRevision = stored.revision
        retiredRevision = stored.retiredRevision
        durable(stored.drafts.map(StoredDraftEntry::toDraft))
      } catch (_: FileNotFoundException) {
        null
      } catch (err: IOException) {
        Log.w("ChatDraftStore", "Could not read chat drafts", err)
        null
      } catch (_: SerializationException) {
        // Never log the parser error: its message quotes draft text.
        Log.w("ChatDraftStore", "Discarded unreadable chat drafts")
        atomicFile.delete()
        null
      }
  }

  private fun write(snapshot: StoredDraftFile) {
    val payload = json.encodeToString(snapshot).encodeToByteArray()
    val output = atomicFile.startWrite()
    try {
      output.write(payload)
      atomicFile.finishWrite(output)
    } catch (err: IOException) {
      atomicFile.failWrite(output)
      throw err
    }
  }

  /** Keeps every pending send plus the newest storable drafts; the composer bounds pending sends itself. */
  private fun durable(drafts: List<StoredChatDraft>): List<StoredChatDraft> {
    val newestByKey = LinkedHashMap<Pair<ChatComposerOwner, String?>, StoredChatDraft>()
    for (draft in drafts) {
      if (!draft.owner.keepsDraftOnDisk() || (draft.text.isEmpty() && draft.pendingCommandId == null)) continue
      newestByKey.remove(draft.key)
      newestByKey[draft.key] = draft.copy(text = draft.text.takeUtf16Safe(CHAT_DRAFT_STORE_MAX_TEXT_CHARS))
    }
    val (pending, editable) = newestByKey.values.partition { it.pendingCommandId != null }
    return pending + editable.takeLast(CHAT_DRAFT_STORE_MAX_DRAFTS)
  }

  private val StoredChatDraft.key get() = owner to pendingCommandId
}

@Serializable
private data class StoredDraftFile(
  val version: Int,
  val drafts: List<StoredDraftEntry>,
  val revision: Long = 0L,
  val retiredRevision: Long = 0L,
)

@Serializable
private data class StoredDraftEntry(
  val gateway: String? = null,
  val agent: String,
  val session: String,
  val routingVerified: Boolean,
  val text: String,
  val pendingCommand: String? = null,
) {
  constructor(draft: StoredChatDraft) : this(
    gateway = draft.owner.gatewayStableId,
    agent = draft.owner.agentId,
    session = draft.owner.sessionKey,
    routingVerified = draft.owner.routingVerified,
    text = draft.text,
    pendingCommand = draft.pendingCommandId,
  )

  fun toDraft() = StoredChatDraft(ChatComposerOwner(gateway, agent, session, routingVerified), text, pendingCommand)
}
