package ai.openclaw.app.chat

import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestOutcomeUnknown
import ai.openclaw.app.gateway.GatewayRequestRejected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatControllerAbortTest {
  private val json = chatControllerTestJson

  private class AbortCall(
    val gatewayId: String,
    val params: JsonObject,
  )

  private inner class Fixture(
    test: TestScope,
  ) {
    val gateway = ScriptedGateway(json)
    var gatewayScope = ChatCacheScope("gateway-test", 1L)
    val aborts = mutableListOf<AbortCall>()
    var abortResponse: suspend (JsonObject) -> String = { """{"ok":true,"aborted":true}""" }
    val controller =
      test.backgroundScope.createChatController(
        cacheScope = { gatewayScope },
        requestGateway = gateway::request,
        requestGatewayForGateway = { gatewayId, method, params ->
          if (method == "chat.abort") {
            val parsed = json.parseToJsonElement(requireNotNull(params)).jsonObject
            aborts += AbortCall(gatewayId, parsed)
            abortResponse(parsed)
          } else {
            gateway.request(method, params)
          }
        },
      )

    init {
      gateway.respondWith("chat.history", historyResponse("session-research", emptyList()))
      gateway.respondChatSend("started")
    }

    suspend fun start(
      test: TestScope,
      sessionKey: String = "thread-1",
      runIds: List<String> = listOf("run-first"),
    ) {
      controller.switchSession(sessionKey, "research")
      test.runCurrent()
      for (id in runIds) send(id, sessionKey)
      assertEquals(runIds.size, controller.pendingRunCount.value)
    }

    suspend fun send(
      runId: String,
      sessionKey: String = "thread-1",
    ) = assertTrue(controller.sendMessageAwaitAcceptance(runId, "off", emptyList(), ChatComposerOwner("gateway-test", "research", sessionKey), idempotencyKey = runId))

    /** What a Stop button drawn right now would carry. */
    fun drawn(
      runId: String = requireNotNull(controller.selectedActiveRunPresentation.value.exactRunId),
      sessionKey: String = "thread-1",
    ) = ChatStopTarget(ChatSelection(ChatComposerOwner("gateway-test", "research", sessionKey), controller.selectionGeneration.value), runId)

    fun finish(runId: String) = controller.handleGatewayEvent("agent", """{"sessionKey":"thread-1","runId":"$runId","seq":1,"stream":"lifecycle","data":{"phase":"end"}}""")

    fun stoppedRunIds() = aborts.map { it.params["runId"]?.jsonPrimitive?.content }
  }

  @Test
  fun aStopTapDrawnForAFinishedRunNeverReachesItsReplacement() =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      val stale = fixture.drawn()
      fixture.finish("run-first")
      runCurrent()
      assertEquals("Nothing runs any more", ChatStopResult.Refused, fixture.controller.abort(stale))
      fixture.send("run-second")
      runCurrent()
      val replacement = fixture.drawn()
      assertEquals("run-second", replacement.runId)
      assertEquals("The chat itself never changed", stale.selection, replacement.selection)
      assertEquals(ChatStopResult.Refused, fixture.controller.abort(stale))
      runCurrent()
      assertTrue(fixture.aborts.isEmpty())
      assertEquals(ChatStopResult.Sent, fixture.controller.abort(replacement))
      runCurrent()
      assertEquals(listOf("run-second"), fixture.stoppedRunIds())
    }

  @Test
  fun severalRunsLeaveNoStopTargetAndAreNeverStoppedTogether() =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      val first = fixture.drawn()
      fixture.send("run-second")
      runCurrent()
      assertEquals(2, fixture.controller.selectedActiveRunPresentation.value.count)
      assertNull(fixture.controller.selectedActiveRunPresentation.value.exactRunId)
      assertEquals(ChatStopResult.Refused, fixture.controller.abort(first))
      runCurrent()
      assertTrue(fixture.aborts.isEmpty())
    }

  @Test
  fun stopIsRefusedForAnotherOwnerGatewayOrRole() =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      val drawn = fixture.drawn()
      val owner = drawn.selection.owner
      for (other in listOf(owner.copy(gatewayStableId = "gateway-other"), owner.copy(agentId = "ops"), owner.copy(sessionKey = "thread-2"))) {
        assertEquals(other.toString(), ChatStopResult.Refused, fixture.controller.abort(drawn.copy(selection = drawn.selection.copy(owner = other))))
      }
      assertEquals("No permission", ChatStopResult.Refused, fixture.controller.abort(drawn) { false })
      runCurrent()
      assertTrue(fixture.aborts.isEmpty())
    }

  @Test
  fun stopSuppliesTheSelectedOwnerForBareAndQualifiedSessions() =
    runTest {
      for (key in listOf("thread-1", "agent:research:thread-1")) {
        val fixture = Fixture(this)
        fixture.start(this, key)
        val stopped = mutableSetOf<String>()
        fixture.abortResponse = { params ->
          // Explicit-owner Gateways resolve a bare key before looking up its run.
          if (params["agentId"]?.jsonPrimitive?.content != "research") {
            throw GatewayRequestRejected(ErrorShape("INVALID_REQUEST", "Session has no explicit owner"))
          }
          stopped += params.getValue("runId").jsonPrimitive.content
          """{"ok":true,"aborted":true}"""
        }
        assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn(sessionKey = key)))
        runCurrent()
        assertEquals(key, setOf("run-first"), stopped)
        assertNull(fixture.controller.errorText.value)
      }
    }

  @Test
  fun stopTargetsAdvertisedActivityWithoutAdoptingRemoteRuns() =
    runTest {
      for (runId in listOf("run-remote", null)) {
        val fixture = Fixture(this)
        fixture.controller.switchSession("thread-1", "research")
        runCurrent()
        val advertisedIds = runId?.let { "\"$it\"" }.orEmpty()
        fixture.controller.handleGatewayEvent(
          "sessions.changed",
          """{"reason":"patch","session":{"key":"thread-1","agentId":"research","hasActiveRun":true,"activeRunIds":[$advertisedIds]}}""",
        )
        assertEquals(1, fixture.controller.selectedActiveRunPresentation.value.count)
        assertEquals(0, fixture.controller.pendingRunCount.value)
        assertEquals(runId, fixture.controller.selectedActiveRunPresentation.value.exactRunId)
        if (runId == null) {
          assertEquals("A run without an id is never turned into a session-wide stop", ChatStopResult.Refused, fixture.controller.abort(fixture.drawn("run-remote")))
          runCurrent()
          assertTrue(fixture.aborts.isEmpty())
          continue
        }
        assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn()))
        runCurrent()
        val call = fixture.aborts.single()
        assertEquals("gateway-test", call.gatewayId)
        assertEquals("research", call.params["agentId"]?.jsonPrimitive?.content)
        assertEquals("thread-1", call.params["sessionKey"]?.jsonPrimitive?.content)
        assertEquals(runId, call.params["runId"]?.jsonPrimitive?.content)
        assertEquals(0, fixture.controller.pendingRunCount.value)
      }
    }

  @Test
  fun stopUsesTheAdvertisedRunIdForAQueuedSwarmWorker() =
    runTest {
      val fixture = Fixture(this)
      val key = "agent:research:subagent:collector"
      fixture.gateway.respondWith("sessions.abort", """{"ok":true,"status":"aborted","abortedRunId":"collector"}""")
      fixture.start(this, key, runIds = emptyList())
      for ((state, id) in listOf("active" to "collector", "historical" to "follow-up")) {
        fixture.controller.handleGatewayEvent(
          "sessions.changed",
          """{"session":{"key":"$key","agentId":"research","swarmGroupId":"batch","subagentRunState":"$state","status":"queued","activeRunIds":["$id"]}}""",
        )
        assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn(id, key)))
        runCurrent()
      }
      assertEquals(listOf("follow-up"), fixture.stoppedRunIds())
      val stop = fixture.gateway.calls.single { it.method == "sessions.abort" }
      assertEquals(json.parseToJsonElement("""{"key":"$key","agentId":"research","runId":"collector"}"""), stop.paramsJson?.let(json::parseToJsonElement))
    }

  @Test
  fun navigationBeforeTheStopIsSentDoesNotRetargetIt() =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn()))
      fixture.controller.onGatewayScopeChanging(retireRunState = true)
      fixture.gatewayScope = ChatCacheScope("gateway-other", 2L)
      fixture.controller.switchSession("thread-2", "ops")
      runCurrent()
      val call = fixture.aborts.single()
      assertEquals("gateway-test", call.gatewayId)
      assertEquals(json.parseToJsonElement("""{"sessionKey":"thread-1","agentId":"research","runId":"run-first"}"""), call.params)
    }

  @Test
  fun rejectedStopIsVisibleAndDoesNotDiscardTheRun() = assertStopFailure(GatewayRequestRejected(ErrorShape("INVALID_REQUEST", "unauthorized")))

  @Test
  fun unknownStopOutcomeIsVisibleAndDoesNotDiscardTheRun() = assertStopFailure(GatewayRequestOutcomeUnknown("Gateway disconnected before response"))

  private fun assertStopFailure(failure: Throwable) =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      fixture.abortResponse = { throw failure }
      assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn()))
      runCurrent()
      assertEquals(1, fixture.aborts.size)
      assertEquals(1, fixture.controller.pendingRunCount.value)
      assertTrue(
        fixture.controller.errorText.value
          .orEmpty()
          .contains(requireNotNull(failure.message)),
      )
    }

  @Test
  fun lateStopFailureDoesNotReplaceAnotherSelectionsError() =
    runTest {
      for (change in listOf("session", "agent", "gateway", "away-and-back")) {
        val fixture = Fixture(this)
        fixture.start(this)
        val response = CompletableDeferred<Unit>()
        fixture.abortResponse = {
          response.await()
          throw GatewayRequestOutcomeUnknown("old Stop outcome unknown")
        }
        assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn()))
        runCurrent()
        assertEquals(1, fixture.aborts.size)
        when (change) {
          "session" -> {
            fixture.controller.switchSession("thread-2", "research")
          }

          "agent" -> {
            fixture.controller.switchSession("thread-1", "ops")
          }

          "gateway" -> {
            fixture.controller.onGatewayScopeChanging(retireRunState = true)
            fixture.gatewayScope = ChatCacheScope("gateway-other", 2L)
            fixture.controller.switchSession("thread-1", "research")
          }

          "away-and-back" -> {
            fixture.controller.switchSession("thread-2", "research")
            fixture.controller.switchSession("thread-1", "research")
          }
        }
        runCurrent()
        assertNull(fixture.controller.errorText.value)
        response.complete(Unit)
        runCurrent()
        assertEquals(1, fixture.aborts.size)
        assertNull(change, fixture.controller.errorText.value)
      }
    }

  @Test
  fun cancelledStopReportsNoError() =
    runTest {
      val fixture = Fixture(this)
      fixture.start(this)
      fixture.abortResponse = { throw CancellationException("controller stopped") }
      assertEquals(ChatStopResult.Sent, fixture.controller.abort(fixture.drawn()))
      runCurrent()
      assertEquals(1, fixture.aborts.size)
      assertNull(fixture.controller.errorText.value)
    }
}
