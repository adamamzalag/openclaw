package ai.openclaw.app.ui.chat

import ai.openclaw.app.R
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatReplyTarget
import ai.openclaw.app.chat.chatReplyPreview
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class ChatReplyLink(
  val target: ChatReplyTarget,
  val rowIndex: Int?,
)

internal fun resolveChatReply(
  reply: ChatReplyTarget,
  rows: List<ChatTimelineItem>,
  agentName: String?,
): ChatReplyLink {
  if (reply.unavailable || reply.sourceId == null) return ChatReplyLink(reply, null)
  val index =
    rows.indexOfFirst {
      it is ChatTimelineItem.Message && it.message.entryId == reply.sourceId && !it.message.isSyntheticDisplay
    }
  val source = (rows.getOrNull(index) as? ChatTimelineItem.Message)?.message ?: return ChatReplyLink(reply, null)
  if (source.role !in setOf("user", "assistant") || source.privateCommandRedactedContent != null || source.provenance != null) {
    return ChatReplyLink(ChatReplyTarget(reply.sourceId, unavailable = true), null)
  }
  return ChatReplyLink(source.asReplyTarget(agentName), index)
}

private fun ChatMessage.asReplyTarget(agentName: String?): ChatReplyTarget {
  val author = if (role == "user") senderLabel ?: nativeString("You") else agentName ?: nativeString("OpenClaw")
  return ChatReplyTarget(entryId, chatReplyPreview(author), chatReplyPreview(chatMessagePlainText(content)))
}

@Composable
private fun replyLabel(target: ChatReplyTarget): String =
  if (target.unavailable || target.author.isNullOrBlank()) {
    stringResource(R.string.chat_reply_unavailable)
  } else {
    stringResource(R.string.chat_reply_label, target.author, target.preview?.takeIf(String::isNotBlank) ?: nativeString("Attachment"))
  }

@Composable
internal fun ChatReplyBanner(
  target: ChatReplyTarget,
  onDismiss: () -> Unit,
) {
  val colors = ClawTheme.colors
  Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceRaised) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      ClawIcon(ClawIcons.Reply, contentDescription = null, size = 16.dp, tint = colors.captionColorOn(colors.surfaceRaised))
      Text(replyLabel(target), Modifier.weight(1f), style = ClawTheme.type.caption, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
      ClawIconButton(ClawIcons.Close, stringResource(R.string.chat_reply_cancel), onDismiss)
    }
  }
}

@Composable
internal fun ChatReplyHeader(
  target: ChatReplyTarget,
  onOpen: (() -> Unit)? = null,
) {
  val colors = ClawTheme.colors
  val tint = colors.captionColorOn(LocalChatMarkdownSurface.current ?: colors.canvas)
  val action =
    if (onOpen == null) {
      Modifier
    } else {
      Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.chat_reply_open), onClick = onOpen)
    }
  Row(
    modifier = action.heightIn(min = 32.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ClawIcon(ClawIcons.Reply, contentDescription = null, size = 14.dp, tint = tint)
    Text(replyLabel(target), style = ClawTheme.type.caption, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}
