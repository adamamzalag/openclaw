package ai.openclaw.app.ui.chat

import ai.openclaw.app.ChatReplyDrafts
import ai.openclaw.app.ChatSpeechBubbles
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatDraftStore
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatReactionSummary
import ai.openclaw.app.chat.ChatReplyTarget
import ai.openclaw.app.chat.StoredChatDraft
import ai.openclaw.app.chat.StoredChatInput
import ai.openclaw.app.chat.chatReplyDisplayText
import ai.openclaw.app.chat.chatReplyPreview
import ai.openclaw.app.gateway.MessageReactionSummaryIdentitiesItem
import android.content.Context
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ChatReplySurfaceTest {
  @get:Rule
  val folder = TemporaryFolder()
  private val owner = ChatComposerOwner("gateway", "agent", "agent:agent:main")
  private val other = owner.copy(sessionKey = "agent:agent:other")
  private val target = ChatReplyTarget("original", "Alex", "Source preview")

  @Test
  fun replyOnlyAndEditedDraftsSurviveDiskRestartWithoutChangingInputOrCrossingOwners() =
    runTest {
      val file = File(folder.root, "drafts.json")
      val store = ChatDraftStore(file, this)
      val drafts = ChatReplyDrafts(emptyList())
      val input = listOf(StoredChatDraft(other, "  my own words\n"))
      drafts.set(owner, target)
      assertNull(drafts[other])
      drafts.set(other, target.copy(sourceId = "different"))
      store.openSession().publish { drafts.checkpoint(input) }
      store.flush()
      val recovered = ChatReplyDrafts(ChatDraftStore(file, this).openSession().restored)
      assertEquals(target, recovered[owner])
      assertEquals("different", recovered[other]?.sourceId)
      assertEquals(input, recovered.initialDrafts)
      recovered.set(owner, null)
      assertNull(recovered[owner])
      assertEquals(listOf(other), recovered.checkpoint(input).map { it.owner })
      recovered.removeOwners { it == other }
      assertNull(recovered[other])
    }

  @Test
  fun replyPreviewReadsWithoutMarkdownWhileTheStoredTextKeepsIt() {
    val cases =
      mapOf(
        "**Wave 8** is _done_, ~~not~~ `pending`" to "Wave 8 is done, not pending",
        "## Plan - see [the report](https://example.com/a_(b)) now" to "Plan - see the report now",
        "> quoted\n- [x] first\n* second" to "quoted first second",
        "```kotlin val a = b * c * d ```" to "val a = b * c * d",
        "Keep `**literal**` and \\*stars\\*" to "Keep **literal** and *stars*",
        "snake_case_name and 2 * 3 * 4 and C# stay" to "snake_case_name and 2 * 3 * 4 and C# stay",
        "Cut **off in the mid" to "Cut off in the mid",
        "Cut *off in the mid" to "Cut off in the mid",
        "Cut (_off in the mid" to "Cut (off in the mid",
        "Cut **between its closing marks*" to "Cut between its closing marks",
        "Cut right after *" to "Cut right after",
        "A [link cut](https://example.com/very…" to "A link cut",
        "![diagram](a.png) and <https://example.com>" to "diagram and https://example.com",
        "***" to "***",
      )
    for ((source, shown) in cases) assertEquals(source, shown, chatReplyDisplayText(source))

    val reply = ChatReplyTarget.forMessage(null, "Alex", "**Wave 8** is done")
    chatReplyDisplayText(checkNotNull(reply.preview))
    assertEquals("**Wave 8** is done", reply.preview)
    assertEquals("> **Wave 8** is done\n\n", reply.fallbackQuote())
    assertEquals(StoredChatInput("Draft", reply), StoredChatInput.decode(StoredChatInput("Draft", reply).encode()))
  }

  @Test
  fun aLongLinkBeforeTheWordsDoesNotUseUpTheReplyPreview() {
    val source = "[Report](https://example.com/${"a".repeat(400)}) says the **launch** moved, see _notes_ " + "and more ".repeat(60)
    val whole = ChatReplyTarget.forMessage("source", "Alex", source)
    val shown = checkNotNull(whole.displayPreview)
    assertTrue(shown, shown.startsWith("Report says the launch moved, see notes and more"))
    assertTrue("The line is still cut: ${shown.length}", shown.length in 270..280)

    // What is stored, sent and quoted is exactly what it was before the line was cleaned.
    assertEquals(chatReplyPreview(source), whole.preview)
    val stored = ChatReplyTarget("source", "Alex", source.take(280))
    assertEquals(stored, whole)
    assertEquals(stored.contentPart(), whole.contentPart())
    assertEquals(StoredChatInput("Draft", stored).encode(), StoredChatInput("Draft", whole).encode())
    val selected = ChatReplyTarget.forMessage("source", "Alex", source, selected = true)
    assertEquals(source.take(500), selected.preview)
    assertEquals("> ${source.take(500)}\n\n", selected.fallbackQuote())

    val message = ChatMessage("local", "user", listOf(ChatMessageContent(text = source)), null, entryId = "source", senderLabel = "Alex")
    assertEquals(shown, resolveChatReply(stored, listOf(ChatTimelineItem.Message(message)), null).target.displayPreview)
    assertEquals("Nothing was cut here, so a literal mark stays", "Call _private first", ChatReplyTarget.forMessage("source", "Alex", "Call _private first").displayPreview)
  }

  @Test
  fun admissionRecoversTheTargetOnlyOnRefusalAndPreservesNextReply() {
    val drafts = ChatReplyDrafts(emptyList())
    drafts.set(owner, target)
    val pending = drafts.checkpoint(listOf(StoredChatDraft(owner, "Input", "send")))
    val recovered = ChatReplyDrafts(pending)
    assertNull(recovered[owner])
    recovered.resolve("send", false)
    assertEquals(target, recovered[owner])
    val accepted = ChatReplyDrafts(pending)
    accepted.resolve("send", true)
    assertNull(accepted[owner])
    val replacement = target.copy(sourceId = "next")
    drafts.set(owner, replacement)
    drafts.resolve("send", true)
    assertEquals(replacement, drafts[owner])
    val literal = StoredChatInput("user data", target).encode()
    assertEquals(StoredChatInput(literal), StoredChatInput.decode(StoredChatInput(literal).encode()))
  }

  @Test
  fun sourceNavigationUsesVisibleRowIdentityAndNeverRevealsDeniedOrHiddenSources() {
    val source = ChatMessage("local", "user", listOf(ChatMessageContent(text = "First\nsecond")), null, entryId = "original", senderLabel = "Alex")
    val rows = listOf(ChatTimelineItem.Thinking, ChatTimelineItem.Message(source))
    assertEquals(ChatReplyLink(target.copy(preview = "First second"), 1), resolveChatReply(target, rows, null))
    assertNull(resolveChatReply(target, emptyList(), null).rowIndex)
    assertNull(resolveChatReply(target.copy(unavailable = true), rows, null).rowIndex)
    val hidden = listOf(ChatTimelineItem.Message(source.copy(privateCommandRedactedContent = emptyList())))
    assertEquals(ChatReplyLink(ChatReplyTarget("original", unavailable = true), null), resolveChatReply(target, hidden, null))
  }

  @Test
  fun speechBubblesDefaultOnAndPersistPerChatOnlyForFinalAnswers() {
    val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("bubble-test", Context.MODE_PRIVATE)
    val settings = ChatSpeechBubbles(prefs)
    assertTrue(settings.speechBubblesEnabled(owner))
    settings.setSpeechBubblesEnabled(owner, false)
    val restarted = ChatSpeechBubbles(prefs)
    assertFalse(restarted.speechBubblesEnabled(owner))
    assertTrue(restarted.speechBubblesEnabled(other))
    val answer = ChatMessage("a", "assistant", listOf(ChatMessageContent(text = "Body")), null)
    assertTrue(answer.isAssistantAnswer(false, false))
    assertTrue(answer.copy(phase = "final_answer").isAssistantAnswer(false, false))
    assertFalse(answer.isAssistantAnswer(true, false))
    assertFalse(answer.isAssistantAnswer(false, true))
    assertFalse(answer.copy(phase = "commentary").isAssistantAnswer(false, false))
    assertFalse(answer.copy(content = listOf(ChatMessageContent(type = "thinking", text = "Reasoning"))).isAssistantAnswer(false, false))
  }

  @Test
  fun latencyUsesOnlyMatchingCompletedRunTimes() {
    val prompt = ChatMessage("u", "user", emptyList(), 100L, runId = "turn")
    val answer = ChatMessage("a", "assistant", emptyList(), 550L, runId = "turn")
    val history = listOf(prompt, answer, answer.copy(timestampMs = 999L, runId = "other"))
    assertTrue(chatRunDurations(history, "turn").isEmpty())
    assertEquals(mapOf("turn" to 450L), chatRunDurations(history, null))
    assertEquals(listOf("Latency" to "450ms"), chatMessageMetadata(answer, 450L))
  }

  @Test
  fun selectedMarkdownPreservesFormattingAndActionsRespectViewerAndMetadata() {
    val passage =
      buildAnnotatedString {
        append("Two ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("words") }
      }
    assertEquals("Two **words**", passage.selectedMarkdown())
    val reactions = listOf(ChatReactionSummary("👍", 1, listOf(MessageReactionSummaryIdentitiesItem("mine", "Me"))))
    assertEquals(setOf("👍"), activeReactionEmoji(reactions, "mine"))
    assertTrue(activeReactionEmoji(reactions, "other").isEmpty())
    assertFalse(hasChatMessageInfo(null, emptyList()))
    assertTrue(hasChatMessageInfo(100L, emptyList()))
    assertTrue(hasChatMessageInfo(null, listOf("Model" to "example")))
  }
}
