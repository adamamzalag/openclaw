package ai.openclaw.app.ui.chat

import ai.openclaw.app.ChatSpeechBubbles
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatDeliveryMirror
import ai.openclaw.app.chat.ChatDisplayPreferenceStore
import ai.openclaw.app.chat.ChatDisplayPreferences
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatPendingToolCall
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatToolActivity
import ai.openclaw.app.chat.chatDisplayReasoning
import ai.openclaw.app.chat.showsMessage
import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ChatDisplayPreferencesTest {
  private val owner = ChatComposerOwner("gateway", "a", "agent:a:main")
  private val off = ChatDisplayPreferences(false, false, false, false)

  @Test
  fun preferencesPersistByGatewayAgentAndChatAndUseExistingBubbleStorage() {
    val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("display", Context.MODE_PRIVATE)
    val bubbles = ChatSpeechBubbles(prefs)
    val store = ChatDisplayPreferenceStore(prefs, bubbles)
    assertEquals(ChatDisplayPreferences(true, true, true, true), store.read(owner))
    bubbles.setSpeechBubblesEnabled(owner, false)
    assertFalse(store.read(owner).speechBubbles)
    store.update(owner) { it.copy(speechBubbles = true) }
    assertTrue(bubbles.speechBubblesEnabled(owner))
    store.update(owner) { off }
    assertFalse(bubbles.speechBubblesEnabled(owner))
    val restart = ChatDisplayPreferenceStore(prefs, ChatSpeechBubbles(prefs))
    assertEquals(off, restart.read(owner))
    for (other in listOf(owner.copy(gatewayStableId = "other"), owner.copy(agentId = "b"), owner.copy(sessionKey = "other"))) {
      assertEquals(ChatDisplayPreferences(), restart.read(other))
    }
    val privateOwner = owner.copy(sessionKey = "agent:a:dashboard:incognito-123")
    store.update(privateOwner) { off }
    assertEquals(off, store.read(privateOwner))
    assertEquals(ChatDisplayPreferences(), restart.read(privateOwner))
  }

  @Test
  fun onlyExplicitDisplayBlocksQualifyAsReasoning() {
    fun extract(content: String) = chatDisplayReasoning(Json.parseToJsonElement("""{"content":[$content]}""").jsonObject)
    assertEquals("Summary", extract("""{"type":"thinking","thinking":" Summary "}"""))
    assertNull(extract("""{"type":"redacted_thinking","thinking":"private"},{"type":"text","text":"<think>not a block</think>"},{"type":"thinking","signature":"ignored"},{"type":"thinking","thinking":42}"""))
  }

  @Test
  fun historyReasoningRequiresBothLocalConsentAndEffectiveSessionOn() {
    val reasoning = ChatMessage("r", "assistant", emptyList(), 1, displayReasoning = "Summary")
    val answer = reasoning.copy(id = "a", content = listOf(ChatMessageContent(text = "Answer")))
    val session = ChatSessionEntry("main", null)
    val cases =
      listOf(
        null to false,
        session to false,
        session.copy(reasoningLevel = "off") to false,
        session.copy(reasoningLevel = "stream") to false,
        session.copy(reasoningLevel = "on") to true,
        session.copy(reasoningDefault = "on") to true,
        session.copy(reasoningLevel = "off", reasoningDefault = "on") to false,
        session.copy(reasoningLevel = "stream", reasoningDefault = "on") to false,
      )
    for ((row, allowed) in cases) {
      for (display in listOf(ChatDisplayPreferences(), off)) {
        val expected = allowed && display.reasoning
        val showReasoning = display.showsHistoryReasoning(row)
        assertEquals(expected, showReasoning)
        assertEquals(expected, display.showsMessage(reasoning, showReasoning = showReasoning))
        val history = prepareChatHistory(listOf(reasoning, answer), "agent:a:demo", "main", showReasoning)
        assertEquals(if (expected) 2 else 1, history.rows.size)
        val messages = history.buildTimeline(0, emptyList(), null, display = display).items.filterIsInstance<ChatTimelineItem.Message>()
        assertEquals(if (expected) listOf(answer, reasoning) else listOf(answer), messages.map { it.message })
      }
    }
  }

  @Test
  fun togglesFilterOnlyPresentationAndRestoreTheOriginalRows() {
    val user = ChatMessage("u", "user", listOf(ChatMessageContent(text = "Prompt")), 1)
    val reasoning = ChatMessage("r", "assistant", emptyList(), 2, displayReasoning = "Summary")
    val note = ChatMessage("n", "assistant", listOf(ChatMessageContent(text = "Note")), 3, runId = "live", phase = "commentary")
    val final = ChatMessage("f", "assistant", listOf(ChatMessageContent(text = "Answer")), 4, phase = "final_answer", displayReasoning = "Summary")
    val messages = listOf(user, reasoning, note, final)
    val session = ChatSessionEntry("agent:a:demo", null, reasoningLevel = "on")
    val tool = ChatPendingToolCall("call", "read", startedAtMs = 3)

    fun rows(
      display: ChatDisplayPreferences,
      activeRunIds: Set<String> = setOf("live"),
    ) = prepareChatHistory(messages, session.key, "main", display.showsHistoryReasoning(session))
      .buildTimeline(activeRunIds.size, listOf(tool), "Streaming", activeRunIds = activeRunIds, display = display)
    val original = rows(ChatDisplayPreferences())
    assertTrue(original.items.any { it is ChatTimelineItem.ToolActivity })
    val filtered = rows(off)
    assertTrue(filtered.items.none { it is ChatTimelineItem.ToolActivity || it is ChatTimelineItem.WorkedSummary })
    assertTrue(filtered.items.any { it is ChatTimelineItem.StreamingAssistant })
    assertEquals(listOf(final, note, user), filtered.items.filterIsInstance<ChatTimelineItem.Message>().map { it.message })
    assertEquals(listOf(final, user), rows(off, setOf("other")).items.filterIsInstance<ChatTimelineItem.Message>().map { it.message })
    assertEquals(listOf(final, user), rows(off, emptySet()).items.filterIsInstance<ChatTimelineItem.Message>().map { it.message })
    assertTrue(chatSessionTranscript(messages, off, setOf("live")).contains("Assistant: Note"))
    assertEquals(user, (filtered.items[requireNotNull(filtered.readAnchorIndex)] as ChatTimelineItem.Message).message)
    assertTrue(rows(off.copy(reasoning = true)).items.filterIsInstance<ChatTimelineItem.Message>().any { it.message == reasoning })
    assertTrue(rows(off.copy(keepCommentary = true), emptySet()).items.filterIsInstance<ChatTimelineItem.Message>().any { it.message == note })
    assertTrue(final.isAssistantAnswer(false, false))
    assertEquals(original, rows(ChatDisplayPreferences()))
    assertEquals("User: Prompt\n\nAssistant: Answer", chatSessionTranscript(messages, off))
  }

  @Test
  fun hiddenCommentaryDoesNotLeaveAnEmptyWorkedSummary() {
    val user = ChatMessage("user", "user", listOf(ChatMessageContent(text = "Prompt")), 1000)
    val note = ChatMessage("note", "assistant", listOf(ChatMessageContent(text = "Update")), 2000, runId = "a", phase = "commentary")
    val answer = ChatMessage("answer", "assistant", listOf(ChatMessageContent(text = "Done")), 140000, runId = "a")
    val history = prepareChatHistory(listOf(user, note, answer), "main", "main")
    val display = ChatDisplayPreferences(keepCommentary = false)
    assertTrue(history.buildTimeline(0, emptyList(), null).items.any { it is ChatTimelineItem.WorkedSummary })
    val live = history.buildTimeline(2, emptyList(), null, activeRunIds = setOf("b", "a"), display = display)
    assertTrue(live.items.any { it is ChatTimelineItem.Message && it.message == note })
    val settled = history.buildTimeline(0, emptyList(), null, display = display)
    assertEquals(listOf("message:answer", "message:user"), settled.items.map(::chatTimelineItemKey))
  }

  @Test
  fun hiddenToolsStillShowRecordedAndLiveHandoffsWithoutTheirNeighbors() {
    val recorded = listOf("sessions_yield", "github_publish", "image_generate", "video_generate")
    val tools =
      (recorded + "read").map { name ->
        ChatMessageContent(type = "toolCall", toolActivity = ChatToolActivity(name, name, null, "ok", false))
      }
    val history = prepareChatHistory(listOf(ChatMessage("tools", "assistant", tools, 1000)), "main", "main")
    val pending = listOf(ChatPendingToolCall("m", "music_generate", startedAtMs = 2), ChatPendingToolCall("s", "shell", startedAtMs = 3))
    val rows = history.buildTimeline(1, pending, null, display = off).items.filterIsInstance<ChatTimelineItem.ToolActivity>()
    assertEquals(recorded + "music_generate", rows.flatMap { row -> row.tools.map { it.activity.name } })
    assertEquals(listOf("music_generate"), rows.flatMap { row -> row.liveTools.values.map { it.name } })
  }

  @Test
  fun transcriptLabelsModelFallbackAsSystem() {
    val notice = ChatMessage("notice", "assistant", listOf(ChatMessageContent(text = "Model changed")), 1, deliveryMirror = ChatDeliveryMirror("model-fallback"))
    assertEquals("System: Model changed", chatSessionTranscript(listOf(notice), off))
  }

  @Test
  fun disablingToolCallsDoesNotHideCommentaryInsideCompletedWork() {
    val user = ChatMessage("user", "user", listOf(ChatMessageContent(text = "Prompt")), 1000)
    val note = ChatMessage("note", "assistant", listOf(ChatMessageContent(text = "Update")), 2000, phase = "commentary")
    val call = ChatMessage("call", "assistant", listOf(ChatMessageContent(type = "toolCall", toolActivity = ChatToolActivity("c", "read", "summary", "ok", false))), 3000)
    val final = ChatMessage("answer", "assistant", listOf(ChatMessageContent(text = "Done")), 140000)
    val history = prepareChatHistory(listOf(user, note, call, final), "main", "main")

    fun keys(display: ChatDisplayPreferences) = history.buildTimeline(0, emptyList(), null, display = display).items.map(::chatTimelineItemKey)
    assertEquals(listOf("message:answer", "worked:answer", "message:user"), keys(ChatDisplayPreferences()))
    assertEquals(listOf("message:answer", "message:note", "message:user"), keys(off.copy(keepCommentary = true)))
    assertEquals(listOf("message:answer", "message:user"), keys(off))
  }
}
