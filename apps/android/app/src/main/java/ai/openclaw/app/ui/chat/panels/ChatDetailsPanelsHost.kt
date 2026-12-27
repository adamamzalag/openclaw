package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelFiles
import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelOutput
import ai.openclaw.app.chat.ChatPanelPortal
import ai.openclaw.app.chat.ChatPanelProcess
import ai.openclaw.app.chat.ChatPanelResearch
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.ChatPullRequests
import ai.openclaw.app.chat.ChatSessionDetails
import ai.openclaw.app.chat.ChatSideExchange
import ai.openclaw.app.chat.ChatWorkspaceAccess
import ai.openclaw.app.chat.SIDE_CHAT_QUESTION_MAX_CHARS
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * One thing read from the Gateway. A failed re-read keeps what is already on screen. A cancelled read is neither [answered]
 * nor [failed], which matters where an answer can itself be null.
 */
@Stable
internal class ChatPanelLoad<T> {
  var value by mutableStateOf<T?>(null)
    private set
  var loading by mutableStateOf(false)
    private set
  var failed by mutableStateOf(false)
    private set
  var answered by mutableStateOf(false)
    private set
  private var latest = 0

  suspend fun read(fetch: suspend () -> T) {
    val turn = ++latest
    loading = true
    try {
      val next = fetch()
      if (turn == latest) publish(next)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      if (turn == latest) failed = true
    } finally {
      if (turn == latest) loading = false
    }
  }

  fun publish(next: T) {
    value = next
    answered = true
    failed = false
  }

  /** Drops what was read, and the answer of a read still under way. */
  fun clear() {
    latest += 1
    value = null
    answered = false
    loading = false
    failed = false
  }
}

/** What one connection said about reading this chat's workspace. */
private data class ChatWorkspaceAnswer(
  val connection: Long,
  val access: ChatWorkspaceAccess,
)

internal data class ChatSideQuestion(
  val askId: String,
  val text: String,
  val stopping: Boolean = false,
)

/**
 * The Gateway keeps the side chat; this holds only what is being typed or answered. Each action takes an `isCurrent` that is
 * asked on the tap and again right before sending, so a button left over from another chat does nothing.
 */
@Stable
internal class ChatSideChatModel(
  private val scope: CoroutineScope,
) {
  val exchanges = ChatPanelLoad<List<ChatSideExchange>>()
  var draft by mutableStateOf("")
    private set
  var pending by mutableStateOf<ChatSideQuestion?>(null)
    private set
  var failed by mutableStateOf(false)
    private set

  fun edit(text: String) {
    draft = text.take(SIDE_CHAT_QUESTION_MAX_CHARS)
  }

  /** Runs beside the sheet, so closing the sheet does not lose the answer. */
  fun ask(
    gateway: ChatPanelGateway,
    target: ChatPanelTarget,
    isCurrent: () -> Boolean,
  ): Job? {
    val question = draft.trim()
    if (question.isEmpty() || pending != null || !isCurrent()) return null
    val asked = ChatSideQuestion(UUID.randomUUID().toString(), question)
    pending = asked
    failed = false
    draft = ""
    return scope.launch {
      try {
        gateway.askSideChat(target, asked.askId, question, isCurrent)
        exchanges.read { gateway.sideChat(target) }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        failed = pending?.stopping != true
        // The question comes back for another try unless something newer is being typed.
        if (draft.isEmpty()) draft = question
      } finally {
        pending = null
      }
    }
  }

  fun stop(
    gateway: ChatPanelGateway,
    target: ChatPanelTarget,
    isCurrent: () -> Boolean,
  ) {
    val asked = pending?.takeUnless { it.stopping } ?: return
    if (!isCurrent()) return
    pending = asked.copy(stopping = true)
    scope.launch {
      try {
        gateway.resetSideChat(target, asked.askId, isCurrent)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        if (pending?.askId == asked.askId) pending = asked
      }
    }
  }

  fun clear(
    gateway: ChatPanelGateway,
    target: ChatPanelTarget,
    isCurrent: () -> Boolean,
  ) {
    if (pending != null || !isCurrent()) return
    scope.launch {
      try {
        gateway.resetSideChat(target, isCurrent = isCurrent)
        exchanges.read { gateway.sideChat(target) }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        failed = true
      }
    }
  }
}

/**
 * Everything the sheet remembers for one chat. It belongs to the chat screen, so closing the sheet keeps the open panels,
 * and it is replaced with the chat, so nothing of one chat or Gateway shows up in another.
 */
@Stable
internal class ChatDetailsPanelsHost(
  val controller: ClawSheetController,
  scope: CoroutineScope,
) {
  var state by mutableStateOf(ChatDetailsPanelsState())
    private set
  var filesQuery by mutableStateOf("")
  var filesFilter by mutableStateOf(ChatFilesFilter.All)
  var refreshes by mutableIntStateOf(0)
    private set

  /** Decides on files and changes, so unlike [details] it does not outlive a failed read or its connection. */
  private var workspaceAnswer by mutableStateOf<ChatWorkspaceAnswer?>(null)

  val details = ChatPanelLoad<ChatSessionDetails>()
  val diff = ChatPanelLoad<SessionDiffSnapshot>()
  val outputs = ChatPanelLoad<List<ChatPanelOutput>>()
  val pullRequests = ChatPanelLoad<ChatPullRequests>()
  val files = ChatPanelLoad<ChatPanelFiles>()
  val processes = ChatPanelLoad<List<ChatPanelProcess>>()
  val portals = ChatPanelLoad<List<ChatPanelPortal>>()
  val research = ChatPanelLoad<List<ChatPanelResearch>>()
  val sideChat = ChatSideChatModel(scope)

  fun update(change: (ChatDetailsPanelsState) -> ChatDetailsPanelsState) {
    state = change(state)
  }

  fun back() {
    val previous = state.back()
    if (previous == null) controller.close() else state = previous
  }

  fun refresh() {
    refreshes += 1
  }

  /** Only the answer given on this very [connection] counts, so a new one starts closed without anyone resetting it. */
  fun workspaceAccess(connection: Long): ChatWorkspaceAccess = workspaceAnswer?.takeIf { it.connection == connection }?.access ?: ChatWorkspaceAccess.Unknown

  /** A re-read on the same connection keeps the last confirmed answer until the new one arrives. */
  suspend fun readDetails(
    connection: Long,
    fetch: suspend () -> ChatSessionDetails,
  ) {
    if (workspaceAnswer?.connection != connection) forgetWorkspace()
    var access = ChatWorkspaceAccess.Unknown
    details.read { fetch().also { access = it.workspaceAccess } }
    workspaceAnswer = ChatWorkspaceAnswer(connection, access)
  }

  /** Forgets the permission together with everything that was read under it. */
  fun forgetWorkspace() {
    workspaceAnswer = null
    files.clear()
    diff.clear()
  }
}

/** Call inside a `key` for the selected chat. */
@Composable
internal fun rememberChatDetailsPanelsHost(): ChatDetailsPanelsHost {
  val controller = rememberClawSheetController()
  val scope = rememberCoroutineScope()
  return remember(controller, scope) { ChatDetailsPanelsHost(controller, scope) }
}
