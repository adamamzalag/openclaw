package ai.openclaw.app

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.markdownSiblings
import ai.openclaw.app.ui.chat.parseChatMarkdown
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import java.text.BreakIterator
import java.util.Locale

private const val BRIEF_MAX_CHARS = 200
private const val BRIEF_SOURCE_MAX_CHARS = 32_000
private const val FILLER_MAX_CHARS = 80

private val whitespace = Regex("\\s+")
private val summaryControls = Regex("[\\p{Cc}\\p{Z}\\p{Cf}&&[^\\u200C\\u200D]]+")
private val htmlTag = Regex("<[^>]*>")
private val rawUrl = Regex("https?://(?:[^\\s/@]+@)?(?:www\\.)?([^\\s/?#)]+?)(?:[/?#][^\\s)]*?)?(?=[.,;:!?]*(?:[\\s)]|$))", RegexOption.IGNORE_CASE)
private val deepPath = Regex("(?<![\\w/.:~-])(?:~|\\.{1,2})?/?(?:[\\w.@+-]+/){3,}([\\w.@+-]+)")
private val questionEnd = Regex("[?？][\"'”’)\\]]*$")
private val readerWord = Regex("\\b(?:you|your|i|we|me|us)\\b", RegexOption.IGNORE_CASE)
private val filler =
  Regex(
    "(?:(?:sure(?: thing)?|okay|ok|certainly|absolutely|of course|got it|great|perfect|alright|understood|no problem|thanks|thank you|" +
      "you['’]re right|happy to help|hope (?:this|that) helps|(?:good|great) (?:question|point|catch|idea)|" +
      "let me know if you (?:have|need) [^.!?]*|(?:is there )?anything else[^.!?]*|any (?:other )?questions|does that (?:help|make sense))[\\s,.!?—–-]*)+",
    RegexOption.IGNORE_CASE,
  )
private val request =
  Regex(
    "\\bplease (?:approve|confirm|choose|pick|decide|review|reply|provide|send)\\b|" +
      "\\b(?:needs?|requires?|awaiting|waiting (?:for|on)) (?:your|you to)\\b|" +
      "\\byour (?:approval|decision|confirmation|go-ahead|sign-off)\\b|" +
      "\\bapproval (?:is )?(?:needed|required)\\b",
    RegexOption.IGNORE_CASE,
  )
private val problem =
  Regex(
    "\\b(?:blocked|blocker|failed|fails|failing|failure|crashed|unable to|error:|i (?:cannot|can['’]t|could not|couldn['’]t))",
    RegexOption.IGNORE_CASE,
  )
private val topicOpening = Regex("^(?:what|why|how|when|where)\\b", RegexOption.IGNORE_CASE)
private val settledProblem = Regex("\\b(?:no|zero|0|without|never|fix(?:ed|es)?|resolved|solved)\\b", RegexOption.IGNORE_CASE)

/** Turns a Markdown reply into one short plain-text line that leads with what the reader must act on. */
internal object NotificationBriefFormatter {
  fun format(
    text: String,
    serverSummary: String? = null,
  ): String {
    val original = text.collapsed()
    if (original.isEmpty()) return ""
    val summary = serverSummary?.collapsed().orEmpty()
    // The Gateway may only cut the reply short, which can hide a closing question.
    if (summary.isNotEmpty() && !original.startsWith(summary)) return summary.toBrief()
    return text.toBrief()
  }

  fun activityBrief(text: String): String? {
    if (text.length > 900) return null
    val plain = text.replace(summaryControls, " ").trim()
    if (plain.none { it.isLetterOrDigit() }) return null
    return plain.toBrief().takeIf { it.isNotBlank() }
  }

  private fun String.toBrief(): String {
    val document = parseChatMarkdown(takeUtf16Safe(BRIEF_SOURCE_MAX_CHARS))
    val outline = ReplyOutline().apply { read(document) }
    return compose(outline.prose)
      ?: compose(outline.asides)
      ?: when {
        outline.hasCode -> "[code]"

        document.hasImage() || contains("<img", ignoreCase = true) -> nativeString("Image")

        // Markup that hides its link can carry a signed URL.
        contains("://") -> nativeString("Attachment")

        else -> collapsed().ellipsized()
      }
  }

  private fun compose(blocks: List<String>): String? {
    val all = blocks.flatMap(::sentences)
    val useful = all.filterNot { it.isFiller }.ifEmpty { all }
    if (useful.isEmpty()) return null
    val whole = useful.map { it.text }.reduce(::join)
    if (whole.length <= BRIEF_MAX_CHARS) return whole
    val lead =
      useful.lastOrNull { it.asksReader }
        ?: useful.firstOrNull { request.containsMatchIn(it.text) }
        ?: useful.firstOrNull { it.text.reportsProblem() }
        ?: useful.first()
    var brief = lead.text.ellipsized()
    for (sentence in useful) {
      if (sentence === lead) continue
      val longer = join(brief, sentence.text)
      if (longer.length > BRIEF_MAX_CHARS) break
      brief = longer
    }
    return brief
  }

  private fun sentences(block: String): List<Sentence> {
    val iterator = BreakIterator.getSentenceInstance(Locale.ROOT).apply { setText(block) }
    val parts =
      generateSequence(iterator.first() to iterator.next()) { (_, end) -> end to iterator.next() }
        .takeWhile { (_, end) -> end != BreakIterator.DONE }
        .map { (start, end) -> block.substring(start, end).trim() }
        .filter(String::isNotEmpty)
        .toList()
    return parts.mapIndexed { index, part -> Sentence(part, endsBlock = index == parts.lastIndex) }
  }

  private fun join(
    before: String,
    after: String,
  ): String = if (before.last() in ".!?…:;,。！？") "$before $after" else "$before. $after"
}

private class Sentence(
  val text: String,
  endsBlock: Boolean,
) {
  val isFiller = text.endsWith(':') || (text.length <= FILLER_MAX_CHARS && filler.matches(text))
  val asksReader = questionEnd.containsMatchIn(text) && (endsBlock || readerWord.containsMatchIn(text))
}

private class ReplyOutline {
  val prose = mutableListOf<String>()
  val asides = mutableListOf<String>()
  var hasCode = false
    private set

  fun read(parent: Node) {
    for (node in markdownSiblings(parent.firstChild)) {
      when (node) {
        is Heading -> asides.addText(node.inlineText())
        is Paragraph -> node.inlineText().let { text -> if (node.isLabel(text)) asides.addText(text) else prose.addText(text) }
        is FencedCodeBlock, is IndentedCodeBlock -> hasCode = true
        is HtmlBlock -> asides.addText(node.literal.replace(htmlTag, " "))
        is TableRow -> asides.addText(markdownSiblings(node.firstChild).filterIsInstance<TableCell>().joinToString { it.inlineText() })
        is BlockQuote -> readQuote(node)
        else -> read(node)
      }
    }
  }

  private fun readQuote(quote: BlockQuote) {
    val quoted = ReplyOutline().apply { read(quote) }
    asides += quoted.prose + quoted.asides
    hasCode = hasCode || quoted.hasCode
  }

  private fun Paragraph.isLabel(text: String): Boolean = firstChild is StrongEmphasis && firstChild === lastChild && !text.trim().needsAttention()

  private fun String.needsAttention(): Boolean =
    questionEnd.containsMatchIn(this) ||
      (!endsWith(':') && !topicOpening.containsMatchIn(this) && (request.containsMatchIn(this) || reportsProblem()))

  private fun MutableList<String>.addText(text: String) {
    text
      .replace(rawUrl, "$1")
      .replace(deepPath, "$1")
      .collapsed()
      .takeIf(String::isNotEmpty)
      ?.let(::add)
  }
}

private fun Node.hasImage(): Boolean = markdownSiblings(firstChild).any { it is Image || it.hasImage() }

private fun String.reportsProblem(): Boolean = problem.containsMatchIn(this) && !settledProblem.containsMatchIn(this)

private fun Node.inlineText(): String =
  markdownSiblings(firstChild).joinToString("") { node ->
    when (node) {
      is Text -> node.literal
      is Code -> node.literal
      is SoftLineBreak, is HardLineBreak -> " "
      else -> node.inlineText()
    }
  }

private fun String.collapsed(): String = replace(whitespace, " ").trim()

private fun String.ellipsized(): String {
  if (length <= BRIEF_MAX_CHARS) return this
  val cut = takeUtf16Safe(BRIEF_MAX_CHARS - 1)
  val lastSpace = cut.lastIndexOf(' ')
  return (if (lastSpace > BRIEF_MAX_CHARS / 2) cut.take(lastSpace) else cut).trimEnd(' ', ',', ';', ':', '.') + "…"
}
