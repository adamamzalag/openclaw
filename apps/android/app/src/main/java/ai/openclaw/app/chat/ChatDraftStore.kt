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

/**
 * Process-wide disk copy of unsent composer text, kept across force-stop and swipe-away.
 *
 * Several MainActivity tasks can each own a composer, so every composer publishes through its own
 * [Session]. A new session claims only drafts no live composer holds.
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
  private var delayedWrite: Job? = null

  inner class Session internal constructor(
    /** Null when nothing usable was stored and the caller may use another recovery source. */
    val restored: List<StoredChatDraft>?,
  ) {
    /** Replaces everything this composer holds, oldest draft first. */
    fun publish(drafts: List<StoredChatDraft>) {
      synchronized(lock) {
        val previous = sessions[this] ?: return
        val next = bounded(drafts)
        if (unclaimed == null) unclaimed = emptyList()
        if (next == previous) return
        sessions[this] = next
        // Sent and cleared text must leave the disk now; only edits to a kept draft may coalesce.
        markChangedLocked(immediate = previous.map { it.key } != next.map { it.key })
      }
    }

    /** Leaves the drafts on disk for the next composer. */
    fun close() {
      synchronized(lock) {
        val drafts = sessions.remove(this) ?: return
        if (unclaimed != null || drafts.isNotEmpty()) unclaimed = bounded(unclaimed.orEmpty() + drafts)
      }
    }
  }

  fun openSession(): Session =
    synchronized(lock) {
      loadLocked()
      val restored = unclaimed
      if (restored != null) unclaimed = emptyList()
      Session(restored).also { sessions[it] = restored.orEmpty() }
    }

  /** Returns after the retired Gateway's text is off the disk; throws when that write fails. */
  suspend fun removeGateway(gatewayStableId: String) {
    synchronized(lock) {
      loadLocked()
      val retained = { draft: StoredChatDraft -> draft.owner.gatewayStableId != gatewayStableId }
      if ((unclaimed.orEmpty() + sessions.values.flatten()).all(retained)) return@synchronized
      unclaimed = unclaimed?.filter(retained)
      sessions.replaceAll { _, drafts -> drafts.filter(retained) }
      revision += 1
    }
    flush()
  }

  suspend fun flush() {
    writeMutex.withLock {
      val (target, drafts) =
        synchronized(lock) {
          if (revision == writtenRevision) return
          revision to bounded(unclaimed.orEmpty() + sessions.values.flatten())
        }
      withContext(Dispatchers.IO) { write(drafts) }
      synchronized(lock) { writtenRevision = target }
    }
  }

  private fun markChangedLocked(immediate: Boolean) {
    revision += 1
    if (immediate) {
      delayedWrite?.cancel()
      delayedWrite = null
      scope.launch { flushOrLog() }
    } else if (delayedWrite == null) {
      delayedWrite =
        scope.launch {
          delay(writeDelayMs)
          // Past this point the write must finish, so a later clear can no longer cancel it.
          synchronized(lock) { delayedWrite = null }
          flushOrLog()
        }
    }
  }

  private suspend fun flushOrLog() {
    try {
      flush()
    } catch (err: IOException) {
      Log.w("ChatDraftStore", "Could not save chat drafts", err)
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
        bounded(stored.drafts.map(StoredDraftEntry::toDraft))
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

  private fun write(drafts: List<StoredChatDraft>) {
    val payload = json.encodeToString(StoredDraftFile(CHAT_DRAFT_STORE_VERSION, drafts.map(::StoredDraftEntry))).encodeToByteArray()
    val output = atomicFile.startWrite()
    try {
      output.write(payload)
      atomicFile.finishWrite(output)
    } catch (err: IOException) {
      atomicFile.failWrite(output)
      throw err
    }
  }

  /** Keeps every pending send plus the newest drafts; the composer bounds pending sends itself. */
  private fun bounded(drafts: List<StoredChatDraft>): List<StoredChatDraft> {
    val newestByKey = LinkedHashMap<Pair<ChatComposerOwner, String?>, StoredChatDraft>()
    for (draft in drafts) {
      if (draft.text.isEmpty() && draft.pendingCommandId == null) continue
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
