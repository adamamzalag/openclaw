package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.chat.SIDE_CHAT_QUESTION_MAX_CHARS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatPanelsSideChatTest {
  private val target = ChatPanelTarget("gateway-a", "main", "main")
  private val methods = mutableListOf<String>()
  private var answer = CompletableDeferred<String>()
  private val gateway =
    ChatPanelGateway(
      requester = { _, _, method, _, _ ->
        methods += method
        when (method) {
          "sessions.companion.ask" -> answer.await()
          "sessions.companion.state" -> """{"exchanges":[{"question":"Why?","answer":"Because.","ts":5}]}"""
          else -> "{}"
        }
      },
      pullRequestEvents = emptyFlow(),
    )

  @Test
  fun anAnswerComesFromTheGatewaysStoredSideChat() =
    runTest {
      val model = ChatSideChatModel(this)
      model.edit(" Why? ")
      model.ask(gateway, target) { true }
      runCurrent()
      assertEquals("Why?", model.pending?.text)
      assertEquals("", model.draft)
      model.edit("Another")
      assertNull("One question at a time", model.ask(gateway, target) { true })
      answer.complete("{}")
      runCurrent()
      assertNull(model.pending)
      assertEquals("Another", model.draft)
      assertEquals(
        "Because.",
        model.exchanges.value
          ?.single()
          ?.answer,
      )
      assertEquals(listOf("sessions.companion.ask", "sessions.companion.state"), methods)
    }

  @Test
  fun aFailureGivesTheQuestionBack() =
    runTest {
      val model = ChatSideChatModel(this)
      model.edit("Why?")
      model.ask(gateway, target) { true }
      runCurrent()
      answer.completeExceptionally(IllegalStateException("offline"))
      runCurrent()
      assertTrue(model.failed)
      assertNull(model.pending)
      assertEquals("Why?", model.draft)
    }

  @Test
  fun stoppingIsNotReportedAsAFailure() =
    runTest {
      val model = ChatSideChatModel(this)
      model.edit("Why?")
      model.ask(gateway, target) { true }
      runCurrent()
      model.stop(gateway, target) { true }
      assertEquals(true, model.pending?.stopping)
      runCurrent()
      answer.completeExceptionally(IllegalStateException("cancelled"))
      runCurrent()
      assertFalse(model.failed)
      assertNull(model.pending)
      assertTrue("sessions.companion.reset" in methods)
    }

  @Test
  fun aButtonLeftFromAnotherChatDoesNothing() =
    runTest {
      val model = ChatSideChatModel(this)
      model.edit("Why?")
      assertNull(model.ask(gateway, target) { false })
      model.clear(gateway, target) { false }
      runCurrent()
      assertEquals("Why?", model.draft)
      assertNull(model.pending)
      assertTrue(methods.isEmpty())

      model.ask(gateway, target) { true }
      runCurrent()
      model.stop(gateway, target) { false }
      runCurrent()
      assertEquals("A stale Stop leaves the question running", false, model.pending?.stopping)
      assertEquals(listOf("sessions.companion.ask"), methods)
      answer.complete("{}")
    }

  @Test
  fun aChatLeftBetweenTheTapAndTheRequestIsNotWrittenTo() =
    runTest {
      var current = true
      val model = ChatSideChatModel(this)
      model.edit("Why?")
      model.ask(gateway, target) { current }
      current = false
      runCurrent()
      assertNull(model.pending)
      current = true
      model.clear(gateway, target) { current }
      current = false
      runCurrent()
      assertTrue(methods.isEmpty())

      current = true
      model.edit("Again?")
      model.ask(gateway, target) { current }
      runCurrent()
      model.stop(gateway, target) { current }
      current = false
      runCurrent()
      assertEquals(listOf("sessions.companion.ask"), methods)
      answer.complete("{}")
    }

  @Test
  fun blankAndLongQuestionsAreHeldToTheGatewaysLimit() =
    runTest {
      val model = ChatSideChatModel(this)
      model.edit("   ")
      assertNull(model.ask(gateway, target) { true })
      model.edit("x".repeat(SIDE_CHAT_QUESTION_MAX_CHARS + 50))
      assertEquals(SIDE_CHAT_QUESTION_MAX_CHARS, model.draft.length)
      answer.complete("{}")
      assertNotNull(model.ask(gateway, target) { true })
    }

  @Test
  fun aCancelledReadIsNotAnEmptyAnswer() =
    runTest {
      val load = ChatPanelLoad<String?>()
      assertTrue(runCatching { load.read { throw CancellationException("connection changed") } }.exceptionOrNull() is CancellationException)
      assertFalse(load.answered)
      assertFalse(load.failed)
      assertFalse(load.loading)
      load.read { null }
      assertTrue(load.answered)
      load.clear()
      assertFalse(load.answered)
    }

  @Test
  fun aFailedReadKeepsWhatIsOnScreen() =
    runTest {
      val load = ChatPanelLoad<String>()
      load.read { "first" }
      load.read { error("offline") }
      assertEquals("first", load.value)
      assertTrue(load.failed)
      assertFalse(load.loading)
      load.read { "second" }
      assertEquals("second", load.value)
      assertFalse(load.failed)
    }
}
