package ai.openclaw.app.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatControllerWorkersTest {
  private val json = chatControllerTestJson
  private val workerKey = "agent:coder:subagent:one"
  private val runningWorker = """{"key":"$workerKey","spawnedBy":"thread-1","hasActiveRun":true,"activeRunIds":["run-one"],"status":"running"}"""

  private fun TestScope.open(
    gateway: ScriptedGateway,
    scope: () -> ChatCacheScope? = { ChatCacheScope("gateway-test", 1L) },
  ): ChatController {
    gateway.respondWith("chat.history", historyResponse("session-research", emptyList()))
    val controller = backgroundScope.createChatController(cacheScope = scope, requestGateway = gateway::request)
    controller.switchSession("thread-1", "research")
    runCurrent()
    return controller
  }

  private fun selection(
    controller: ChatController,
    sessionKey: String = "thread-1",
  ) = ChatSelection(ChatComposerOwner("gateway-test", "research", sessionKey), controller.selectionGeneration.value)

  private fun TestScope.loadWorkers(
    gateway: ScriptedGateway,
    controller: ChatController,
    rows: String = runningWorker,
  ) {
    gateway.respondWith("sessions.list", """{"sessions":[$rows]}""")
    controller.refreshWorkers()
    runCurrent()
  }

  private fun ScriptedGateway.workerLists() = calls.filter { it.method == "sessions.list" && it.paramsJson?.contains("\"spawnedBy\":\"thread-1\"") == true }

  @Test
  fun composerStopIgnoresATapFromAChatThatIsNoLongerOpen() =
    runTest {
      val gateway = ScriptedGateway(json)
      gateway.respondChatSend("started")
      gateway.respondWith("chat.abort", """{"ok":true,"aborted":true}""")
      val controller = open(gateway)
      val drawn = selection(controller)
      assertFalse("Nothing runs yet", controller.abort(ChatStopTarget(drawn, "run-two")))
      controller.switchSession("thread-2", "research")
      runCurrent()
      assertTrue(controller.sendMessageAwaitAcceptance("work", "off", emptyList(), ChatComposerOwner("gateway-test", "research", "thread-2"), idempotencyKey = "run-two"))
      assertFalse(controller.abort(ChatStopTarget(drawn, "run-two")))
      runCurrent()
      assertTrue(gateway.calls.none { it.method == "chat.abort" })
      assertTrue(controller.abort(ChatStopTarget(selection(controller, "thread-2"), "run-two")))
      runCurrent()
      assertEquals(1, gateway.calls.count { it.method == "chat.abort" })
    }

  @Test
  fun aChatWithOnlyWorkersHasNoRunOfItsOwnToAbort() =
    runTest {
      val gateway = ScriptedGateway(json)
      val controller = open(gateway)
      controller.handleGatewayEvent("sessions.changed", """{"session":{"key":"thread-1","agentId":"research","hasActiveRun":false,"hasActiveSubagentRun":true}}""")
      runCurrent()
      assertFalse(controller.abort(ChatStopTarget(selection(controller), "run-one")))
      runCurrent()
      assertTrue(gateway.calls.none { it.method == "chat.abort" || it.method == "sessions.abort" })
    }

  @Test
  fun rosterKeepsWorkersOfOtherAgentsAndFollowsTheirEvents() =
    runTest {
      val gateway = ScriptedGateway(json)
      var rows = runningWorker
      val controller = open(gateway)
      gateway.respond("sessions.list") { params -> if (params?.contains("spawnedBy") == true) """{"sessions":[$rows]}""" else """{"sessions":[]}""" }
      controller.refreshWorkers()
      runCurrent()
      val roster = controller.workerRoster.value
      assertTrue(roster.loaded && !roster.loading && roster.isFor("thread-1", controller.selectionGeneration.value))
      assertEquals(listOf(workerKey), roster.rows.map { it.key })
      assertTrue(controller.sessions.value.none { it.key == workerKey })

      rows = """{"key":"$workerKey","spawnedBy":"thread-1","status":"done","endedAt":5}"""
      val before = gateway.workerLists().size
      repeat(3) { controller.handleGatewayEvent("sessions.changed", """{"sessionKey":"$workerKey","session":{"key":"$workerKey","agentId":"coder"}}""") }
      controller.handleGatewayEvent("sessions.changed", """{"session":{"key":"agent:coder:unrelated","agentId":"coder"}}""")
      advanceTimeBy(300)
      runCurrent()
      assertEquals("A burst is read once", before + 1, gateway.workerLists().size)
      val finished = controller.workerRoster.value
      assertEquals(ChatWorkerState.Done, chatWorkerState(finished.rows.single()))
    }

  @Test
  fun aFailedReloadKeepsKnownWorkersAndALateOneCannotReachAnotherChat() =
    runTest {
      val gateway = ScriptedGateway(json)
      val controller = open(gateway)
      gateway.respondWith("sessions.list", """{"sessions":[$runningWorker]}""")
      controller.refreshWorkers()
      runCurrent()
      gateway.respond("sessions.list") { error("offline") }
      controller.refreshWorkers()
      runCurrent()
      val afterFailure = controller.workerRoster.value
      assertTrue(afterFailure.failed)
      assertEquals(listOf(workerKey), afterFailure.rows.map { it.key })

      val held = CompletableDeferred<String>()
      gateway.respond("sessions.list") { held.await() }
      controller.refreshWorkers()
      runCurrent()
      controller.switchSession("thread-2", "research")
      runCurrent()
      held.complete("""{"sessions":[$runningWorker]}""")
      runCurrent()
      val otherChat = controller.workerRoster.value
      assertEquals(emptyList<ChatSessionEntry>(), otherChat.rows)
    }

  @Test
  fun stoppingAWorkerNamesItsOwnRunAndReportsFailure() =
    runTest {
      val gateway = ScriptedGateway(json)
      val controller = open(gateway)
      val selection = selection(controller)
      loadWorkers(gateway, controller)
      gateway.respond("sessions.abort") { error("refused") }
      assertTrue(controller.stopWorker(selection, workerKey, "run-one"))
      runCurrent()
      assertEquals(ChatWorkerStop("run-one", failed = true), controller.workerStops.value[workerKey])

      val held = CompletableDeferred<String>()
      gateway.respond("sessions.abort") { held.await() }
      assertTrue(controller.stopWorker(selection, workerKey, "run-one"))
      assertFalse("One request per run", controller.stopWorker(selection, workerKey, "run-one"))
      runCurrent()
      val calls = gateway.calls.filter { it.method == "sessions.abort" }
      assertEquals(2, calls.size)
      assertEquals(
        json.parseToJsonElement("""{"key":"$workerKey","agentId":"coder","runId":"run-one"}"""),
        json.parseToJsonElement(requireNotNull(calls.last().paramsJson)),
      )
      assertTrue(gateway.calls.none { it.method == "chat.abort" })
      held.complete("""{"ok":true,"status":"aborted","abortedRunId":"run-one"}""")
      runCurrent()
      assertTrue(controller.workerStops.value.isEmpty())
      assertTrue(gateway.workerLists().isNotEmpty())
    }

  @Test
  fun aWorkerStopConfirmedAfterTheChatChangedIsNotSent() =
    runTest {
      val gateway = ScriptedGateway(json)
      val controller = open(gateway)
      loadWorkers(gateway, controller)
      val drawn = selection(controller)
      controller.switchSession("thread-2", "research")
      runCurrent()
      assertFalse(controller.stopWorker(drawn, workerKey, "run-one"))
      runCurrent()
      assertTrue(gateway.calls.none { it.method == "sessions.abort" })
    }

  @Test
  fun aWorkerThatMovedChangedRunsOrLeftIsNotStopped() =
    runTest {
      val changes =
        mapOf(
          "moved" to """{"key":"$workerKey","spawnedBy":"thread-1","parentSessionKey":"thread-9","hasActiveRun":true,"activeRunIds":["run-one"],"status":"running"}""",
          "replaced" to """{"key":"$workerKey","spawnedBy":"thread-1","hasActiveRun":true,"activeRunIds":["run-two"],"status":"running"}""",
          "ambiguous" to """{"key":"$workerKey","spawnedBy":"thread-1","hasActiveRun":true,"activeRunIds":["run-one","run-two"],"status":"running"}""",
          "gone" to "",
        )
      for ((change, row) in changes) {
        val gateway = ScriptedGateway(json)
        val controller = open(gateway)
        val drawn = selection(controller)
        assertFalse("Unknown worker", controller.stopWorker(drawn, workerKey, "run-one"))
        loadWorkers(gateway, controller)
        assertFalse("No permission", controller.stopWorker(drawn, workerKey, "run-one") { false })
        loadWorkers(gateway, controller, row)
        assertFalse(change, controller.stopWorker(drawn, workerKey, "run-one"))
        runCurrent()
        assertTrue(change, gateway.calls.none { it.method == "sessions.abort" })
        assertTrue(change, controller.workerStops.value.isEmpty())
      }
    }

  @Test
  fun aLiveMoveBeatsTheRosterThatStillListsTheWorker() =
    runTest {
      val gateway = ScriptedGateway(json)
      val controller = open(gateway)
      val key = "agent:research:subagent:one"

      fun row(parent: String) = """{"key":"$key","agentId":"research","parentSessionKey":"$parent","hasActiveRun":true,"activeRunIds":["run-one"],"status":"running"}"""
      loadWorkers(gateway, controller, row("thread-1"))
      controller.handleGatewayEvent("sessions.changed", """{"session":${row("thread-9")}}""")
      // The debounced roster read has not run yet.
      val roster = controller.workerRoster.value
      assertEquals(listOf(key), roster.rows.map { it.key })
      val live = controller.sessions.value.single { it.key == key }
      assertEquals("thread-9", live.parentSessionKey)
      assertFalse(controller.stopWorker(selection(controller), key, "run-one"))
      runCurrent()
      assertTrue(gateway.calls.none { it.method == "sessions.abort" })
    }
}
