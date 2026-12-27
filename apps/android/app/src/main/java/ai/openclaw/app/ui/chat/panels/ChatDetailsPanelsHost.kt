package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelFiles
import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelOutput
import ai.openclaw.app.chat.ChatPanelProcess
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.ChatPullRequests
import ai.openclaw.app.chat.ChatSessionDetails
import ai.openclaw.app.chat.ChatSideExchange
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

/** One thing read from the Gateway. A failed re-read keeps what is already on screen. */
@Stable
internal class ChatPanelLoad<T> {
  var value by mutableStateOf<T?>(null)
    private set
  var loading by mutableStateOf(false)
    private set
  var failed by mutableStateOf(false)
    private set
  private var latest = 0

  suspend fun read(fetch: suspend () -> T) {
    val turn = ++latest
    loading = true
    try {
      val next = fetch()
      if (turn == latest) {
        value = next
        failed = false
      }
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
    failed = false
  }
}

internal data class ChatSideQuestion(
  val askId: String,
  val text: String,
  val stopping: Boolean = false,
)

/** The Gateway keeps the side chat; this holds only what is being typed or answered. */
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
  ): Job? {
    val question = draft.trim()
    if (question.isEmpty() || pending != null) return null
    val asked = ChatSideQuestion(UUID.randomUUID().toString(), question)
    pending = asked
    failed = false
    draft = ""
    return scope.launch {
      try {
        gateway.askSideChat(target, asked.askId, question)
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
  ) {
    val asked = pending?.takeUnless { it.stopping } ?: return
    pending = asked.copy(stopping = true)
    scope.launch {
      try {
        gateway.resetSideChat(target, asked.askId)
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
  ) {
    if (pending != null) return
    scope.launch {
      try {
        gateway.resetSideChat(target)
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

  val details = ChatPanelLoad<ChatSessionDetails>()
  val diff = ChatPanelLoad<SessionDiffSnapshot>()
  val outputs = ChatPanelLoad<List<ChatPanelOutput>>()
  val pullRequests = ChatPanelLoad<ChatPullRequests>()
  val files = ChatPanelLoad<ChatPanelFiles>()
  val processes = ChatPanelLoad<List<ChatPanelProcess>>()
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
}

/** Call inside a `key` for the selected chat. */
@Composable
internal fun rememberChatDetailsPanelsHost(): ChatDetailsPanelsHost {
  val controller = rememberClawSheetController()
  val scope = rememberCoroutineScope()
  return remember(controller, scope) { ChatDetailsPanelsHost(controller, scope) }
}
