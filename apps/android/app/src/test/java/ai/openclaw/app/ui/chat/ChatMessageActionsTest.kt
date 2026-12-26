package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatReplyTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessageActionsTest {
  @Test
  fun plainTextJoinsTextPartsAndIgnoresAttachments() {
    val content =
      listOf(
        ChatMessageContent(type = "text", text = "First paragraph"),
        ChatMessageContent(type = "image", fileName = "photo.png", base64 = "AAAA"),
        ChatMessageContent(type = "text", text = "Second paragraph"),
      )

    assertEquals("First paragraph\n\nSecond paragraph", chatMessagePlainText(content))
  }

  @Test
  fun idlessReplyQuotesEveryLineAtSendTime() {
    assertEquals("> first\n>\n> second\n\n", ChatReplyTarget(null, preview = "first\n\nsecond").fallbackQuote())
  }

  @Test
  fun idlessAndSelectedQuotesRespectTheSameUnicodeSafeLimit() {
    val prefix = "a".repeat(499)
    val body = prefix + "😀more"
    assertEquals("> $prefix\n\n", ChatReplyTarget.forMessage(null, "Alex", body).fallbackQuote())
    assertEquals("> $prefix\n\n", ChatReplyTarget.forMessage("id", "Alex", body, selected = true).fallbackQuote())
  }

  @Test
  fun copyAndReplyPreserveWhitespaceSensitiveContent() {
    val text = "    indented code\nnext line  "
    val content = listOf(ChatMessageContent(type = "text", text = text))

    assertEquals(text, chatMessagePlainText(content))
    assertEquals(">     indented code\n> next line  \n\n", ChatReplyTarget(null, preview = text).fallbackQuote())
  }
}
