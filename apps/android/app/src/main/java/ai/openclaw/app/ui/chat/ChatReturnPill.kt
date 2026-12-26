package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.chatParentSessionKey
import ai.openclaw.app.chat.validatedChatParent
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.resolveAgentIdFromMainSessionKey
import ai.openclaw.app.ui.ChatDestination
import ai.openclaw.app.ui.ChatOrigin
import ai.openclaw.app.ui.design.ClawActivityPill
import ai.openclaw.app.ui.design.ClawIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** The verified session this chat was started from, or null when there is none to return to. */
@Composable
internal fun rememberChatParent(
  session: ChatSessionEntry?,
  sessions: List<ChatSessionEntry>,
  gatewayId: String?,
  agentId: String?,
  connected: Boolean,
  describe: suspend (sessionKey: String, agentId: String?) -> ChatSessionEntry?,
): ChatSessionEntry? {
  val parentKey = chatParentSessionKey(session)
  val listed = parentKey?.let { key -> sessions.firstNotNullOfOrNull { validatedChatParent(key, agentId, it) } }
  // A parent owned by another agent, or outside the loaded page, has to be read by key.
  var described by remember(gatewayId, session?.key, parentKey, agentId) { mutableStateOf<ChatSessionEntry?>(null) }
  val missing = parentKey != null && listed == null
  LaunchedEffect(gatewayId, session?.key, parentKey, agentId, missing, connected) {
    if (parentKey != null && missing && connected && described == null) {
      // The parent's own key names its agent; only a bare key belongs to the child's.
      described = validatedChatParent(parentKey, agentId, describe(parentKey, resolveAgentIdFromMainSessionKey(parentKey) ?: agentId))
    }
  }
  return listed ?: described
}

/** Hands the verified [parent] of [child] to a shell that opened the thread without coming from a chat. */
@Composable
internal fun ReportChatParent(
  parent: ChatSessionEntry?,
  child: ChatDestination,
  onResolved: ((ChatOrigin, ChatDestination) -> Unit)?,
) {
  val unnamed = nativeString("previous chat")
  LaunchedEffect(parent, child, onResolved != null) {
    if (parent == null || onResolved == null) return@LaunchedEffect
    onResolved(ChatOrigin(ChatDestination(child.gatewayId, parent.ownerAgentId, parent.key), chatHeaderSessionTitle(parent) { unnamed }), child)
  }
}

/** Names the chat it opens: the one the user came from, or else the parent of a thread reached directly. */
@Composable
internal fun chatReturnPill(
  origin: ChatOrigin?,
  parent: ChatSessionEntry?,
  onReturnToOrigin: () -> Unit,
  onOpenParent: (ChatSessionEntry) -> Unit,
): ClawActivityPill? {
  val unnamed = nativeString("previous chat")
  return when {
    origin != null -> {
      ClawActivityPill("return", nativeString("Back to \$title", origin.title), ClawIcons.ArrowLeft, onClick = onReturnToOrigin)
    }

    parent != null -> {
      ClawActivityPill("return", nativeString("Parent: \$title", chatHeaderSessionTitle(parent) { unnamed }), ClawIcons.ArrowLeft) {
        onOpenParent(parent)
      }
    }

    else -> {
      null
    }
  }
}
