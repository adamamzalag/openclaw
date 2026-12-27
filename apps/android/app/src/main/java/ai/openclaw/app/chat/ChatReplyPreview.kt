package ai.openclaw.app.chat

import ai.openclaw.app.takeUtf16Safe

/** How much of a message a reply stores. */
internal const val CHAT_REPLY_PREVIEW_LIMIT = 280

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
    Regex("""<((?:https?://|mailto:)[^<>\s]+)>""") to "$1",
    Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""(?<!\w)__(?=\S)(.+?)(?<=\S)__(?!\w)""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""~~(?=\S)(.+?)(?<=\S)~~""", RegexOption.DOT_MATCHES_ALL) to "$1",
    Regex("""(?<![\w*])\*(?=[^\s*])([^*]+?)(?<=\S)\*(?![\w*])""") to "$1",
    Regex("""(?<!\w)_(?=[^\s_])([^_]+?)(?<=\S)_(?!\w)""") to "$1",
  )

/** What a cut leaves open: half a link, a closing mark missing its second character, and marks that never close. */
private val replyCutFormatting =
  listOf(
    Regex("""!?\[([^\[\]]+)]\([^()\s]*…?$""") to "$1",
    Regex("""(?<![^\s(\["'“‘])(\*\*|__|~~)(?=\S)(.+?)[*_~]$""") to "$2",
    Regex("""(?<![^\s(\["'“‘])(?:\*{1,3}|_{1,3}|~~|`)(?=[^\s*_~`])""") to "",
    Regex("""\s(?:\*{1,3}|_{1,3}|~{1,2}|`)$""") to "",
  )

/** A reply shows one line. This bounds the cleanup of a huge message, far past any link in front of its words. */
private const val REPLY_DISPLAY_SOURCE_LIMIT = 16_384

/** The line a reply shows for [source]: cleaned first and cut afterwards, so a long link cannot use up the words. */
internal fun chatReplySourceDisplay(source: String): String? {
  val text = source.trim().ifEmpty { return null }
  return chatReplyDisplayText(text.takeUtf16Safe(REPLY_DISPLAY_SOURCE_LIMIT), cut = text.length > REPLY_DISPLAY_SOURCE_LIMIT)
    .takeUtf16Safe(CHAT_REPLY_PREVIEW_LIMIT)
    .trimEnd()
}

/**
 * Display only: how a quoted message reads without its Markdown. The stored preview is also what gets quoted and
 * saved with the draft, so it keeps every character. [cut] text may end inside a link or emphasis.
 */
internal fun chatReplyDisplayText(
  preview: String,
  cut: Boolean = true,
): String {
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
  for ((pattern, replacement) in if (cut) replyFormatting + replyCutFormatting else replyFormatting) text = text.replace(pattern, replacement)
  text = replyHeld.replace(text) { held.getOrElse(it.value.single().code - 0xE000) { "" } }
  return text.replace(Regex("\\s+"), " ").trim().ifEmpty { preview.trim() }
}
