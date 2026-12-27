package ai.openclaw.app.ui.chat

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

private val replyEscape = Regex("""\\([\\`*_{}\[\]()#+\-.!~>|])""")
private val replyFence = Regex("""(`{3,}|~{3,})[\w+#.-]*""")
private val replyCode = Regex("""(`+)(.+?)\1""", RegexOption.DOT_MATCHES_ALL)
private val replyHeld = Regex("[\uE000-\uF8FF]")
private val replyLineMarks = Regex("""(?m)^[ \t]*(?:(?:>[ \t]?)+|#{1,6}[ \t]+|[-*+][ \t]+(?:\[[ xX]][ \t]+)?|(?:[-*_][ \t]*){3,}$)""")

/** Stored previews are already on one line, so a later heading only shows as its hashes. */
private val replyInnerHeading = Regex("""(?<=\s)#{2,6}\s+""")
private val replyFormatting =
  listOf(
    Regex("""!?\[([^\[\]]*)]\([^()\s]*(?:\([^()]*\)[^()\s]*)*(?:\s+"[^"]*")?\)""") to "$1",
    Regex("""!?\[([^\[\]]+)]\[[^\[\]]*]""") to "$1",
    // The preview limit can cut a link before its closing parenthesis.
    Regex("""!?\[([^\[\]]+)]\([^()\s]*…?$""") to "$1",
    Regex("""<((?:https?://|mailto:)[^<>\s]+)>""") to "$1",
    Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""(?<!\w)__(?=\S)(.+?)(?<=\S)__(?!\w)""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""~~(?=\S)(.+?)(?<=\S)~~""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""(?<![\w*])\*(?=[^\s*])([^*]+?)(?<=\S)\*(?![\w*])""") to "$1",
    Regex("""(?<!\w)_(?=[^\s_])([^_]+?)(?<=\S)_(?!\w)""") to "$1",
    // What is left open was cut off by the preview limit.
    Regex("""(?<!\S)(?:\*\*|__|~~|`)(?=\S)""") to "",
  )

/**
 * Display only: how a quoted message reads without its Markdown. The stored preview is also what gets quoted and
 * saved with the draft, so it keeps every character.
 */
internal fun chatReplyDisplayText(preview: String): String {
  // Code and escaped characters are literal, so they sit out the passes below.
  val held = mutableListOf<String>()

  fun hold(literal: String): String {
    if (held.size > 0x18FF) return literal
    held += literal
    return (0xE000 + held.lastIndex).toChar().toString()
  }
  var text = preview.replace(replyHeld, "").replace(replyFence, " ")
  text = replyCode.replace(text) { hold(it.groupValues[2].trim()) }
  text = replyEscape.replace(text) { hold(it.groupValues[1]) }
  text = text.replace(replyLineMarks, "").replace(replyInnerHeading, "")
  for ((pattern, replacement) in replyFormatting) text = text.replace(pattern, replacement)
  text = replyHeld.replace(text) { held.getOrElse(it.value.single().code - 0xE000) { "" } }
  return text.replace(Regex("\\s+"), " ").trim().ifEmpty { preview.trim() }
}

@Composable
private fun replyPreview(target: ChatReplyTarget): String = remember(target.preview) { target.preview?.takeIf(String::isNotBlank)?.let(::chatReplyDisplayText) } ?: nativeString("Attachment")

@Composable
private fun replyLabel(target: ChatReplyTarget): String =
  if (target.unavailable || target.author.isNullOrBlank()) {
    nativeString("Original message unavailable")
  } else {
    nativeString("Replying to \$author · \$preview", target.author, replyPreview(target))
  }

/** [dense] shares its row with the pills, so it shows the quoted words and leaves the author to the description. */
@Composable
internal fun ChatReplyBanner(
  target: ChatReplyTarget,
  onDismiss: () -> Unit,
  dense: Boolean = false,
) {
  val colors = ClawTheme.colors
  val label = replyLabel(target)
  val shown = if (dense && !target.unavailable && !target.author.isNullOrBlank()) replyPreview(target) else label
  Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceRaised) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      ClawIcon(ClawIcons.Reply, contentDescription = null, size = 16.dp, tint = colors.captionColorOn(colors.surfaceRaised))
      Text(
        text = shown,
        modifier = Modifier.weight(1f).semantics { if (shown != label) contentDescription = label },
        style = ClawTheme.type.caption,
        color = colors.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      ClawIconButton(ClawIcons.Close, nativeString("Cancel reply"), onDismiss)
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
      Modifier.clickable(role = Role.Button, onClickLabel = nativeString("Go to original message"), onClick = onOpen)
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
