package ai.openclaw.app.chat

import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestOutcomeUnknown
import ai.openclaw.app.gateway.GatewayRequestRejected
import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val KEY = "agent:main:thread"
private const val SESSION = "session-1"

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatControllerGoalTest {
  private val json = Json { ignoreUnknownKeys = true }
  private val owner = ChatComposerOwner("gateway-test", "main", KEY)
  private val writer = ChatReactionAccess(role = "operator", scopes = setOf("operator.write"))

  private fun goalJson(
    objective: String = "Ship it",
    status: String = "active",
    id: String = "goal-1",
    updatedAt: Long = 10,
  ) = """{"schemaVersion":1,"id":"$id","objective":"$objective","status":"$status","createdAt":1,"updatedAt":$updatedAt,"tokenStart":0,"tokensUsed":5,"continuationTurns":0}"""

  private inner class Fixture(
    val gateway: ScriptedGateway,
  ) {
    var methods = setOf("sessions.goal.update", "sessions.goal.clear")
    var capabilities = setOf(SESSION_GOAL_START_CAPABILITY)
    var catalogRevision = 1L
    var beforeEnqueue = {}
    var goal: String? = goalJson()
    lateinit var controller: ChatController

    val row get() = controller.sessions.value.single { it.key == KEY }
    val mutation get() = controller.goalMutations.value[owner]

    fun sent(method: String): List<JsonObject> = gateway.calls.filter { it.method == method }.map { json.parseToJsonElement(it.paramsJson!!).jsonObject }

    suspend fun mutate(action: ChatGoalAction) = controller.mutateGoal(owner, SESSION, action)
  }

  private suspend fun TestScope.fixture(goal: String? = goalJson()): Fixture {
    val gateway = ScriptedGateway(json)
    val fixture = Fixture(gateway)
    fixture.goal = goal
    gateway.respondWith("chat.history", historyResponse(SESSION, listOf(ReplayHistoryMessage("user", "hello", 1))))
    gateway.respond("sessions.list") {
      val field = fixture.goal?.let { ""","goal":$it""" }.orEmpty()
      """{"sessions":[{"key":"$KEY","agentId":"main","sessionId":"$SESSION","updatedAt":5$field}]}"""
    }
    fixture.controller =
      ChatController(
        scope = this,
        json = json,
        commandOutbox = createChatCommandOutbox(),
        cacheScope = { ChatCacheScope("gateway-test", 1L) },
        currentGatewayCatalogRevision = { fixture.catalogRevision },
        requestGateway = gateway::request,
        captureRequestLease = {
          GatewaySession.RequestLease(
            "gateway-test",
            advertisedMethods = fixture.methods,
            advertisedCapabilities = fixture.capabilities,
          ) { method, params, _, enqueue ->
            if (method.startsWith("sessions.goal.") || method == "chat.send") fixture.beforeEnqueue()
            enqueue {}
            gateway.request(method, params)
          }
        },
      )
    fixture.controller.outboxPresentationRestored.first { it }
    fixture.controller.setReactionAccess(writer)
    fixture.controller.load(KEY)
    runCurrent()
    fixture.controller.refreshSessions()
    runCurrent()
    return fixture
  }

  private fun Fixture.answer(
    method: String,
    status: String,
    goalId: String = "goal-1",
    goal: String? = null,
    replayed: Boolean = false,
  ) = gateway.respond(method) { params ->
    val operation =
      json
        .parseToJsonElement(params!!)
        .jsonObject
        .getValue("operationId")
        .jsonPrimitive.content
    val projected = goal?.let { ""","goal":$it""" }.orEmpty()
    """{"operationId":"$operation","action":"x","sessionId":"$SESSION","goalId":"$goalId","replayed":$replayed,"status":"$status"$projected}"""
  }

  @Test
  fun rowsCarryTheGoalAndAnEventClearsIt() =
    runTest {
      val fixture = fixture()
      assertEquals(ChatSessionGoal("goal-1", "Ship it", ChatGoalStatus.Active, updatedAt = 10, tokensUsed = 5), fixture.row.goal)

      fun event(goalField: String) = fixture.controller.handleGatewayEvent("sessions.changed", """{"reason":"goal","session":{"key":"$KEY","agentId":"main","sessionId":"$SESSION","updatedAt":6$goalField}}""")

      event(""","goal":${goalJson(status = "paused", updatedAt = 11)}""")
      assertEquals(ChatGoalStatus.Paused, fixture.row.goal?.status)
      event("")
      assertEquals("An event without the field says nothing about the Goal", ChatGoalStatus.Paused, fixture.row.goal?.status)
      event(""","goal":null""")
      assertNull(fixture.row.goal)
    }

  @Test
  fun editSendsTheClosedPayloadAndAppliesTheReceipt() =
    runTest {
      val fixture = fixture()
      val release = CompletableDeferred<Unit>()
      fixture.gateway.respond("sessions.goal.update") { params ->
        release.await()
        val operation = json.parseToJsonElement(params!!).jsonObject.getValue("operationId")
        fixture.goal = goalJson("Ship it today", updatedAt = 12)
        """{"operationId":$operation,"action":"edit","sessionId":"$SESSION","goalId":"goal-1","goal":${fixture.goal},"replayed":false,"status":"updated"}"""
      }
      val action = ChatGoalAction.Edit("goal-1", "Ship it today")
      val result = async { fixture.mutate(action) }
      runCurrent()
      assertEquals(ChatGoalMutation(SESSION, action, saving = true), fixture.mutation)
      assertEquals("The row keeps its confirmed Goal while saving", "Ship it", fixture.row.goal?.objective)
      assertFalse("A second change waits for the first", fixture.mutate(ChatGoalAction.Clear("goal-1")))
      release.complete(Unit)
      assertTrue(result.await())
      assertNull(fixture.mutation)
      assertEquals("Ship it today", fixture.row.goal?.objective)

      val params = fixture.sent("sessions.goal.update").single()
      assertEquals(setOf("sessionKey", "agentId", "sessionId", "goalId", "operationId", "issuedAtMs", "action", "objective"), params.keys)
      val expected = mapOf("sessionKey" to KEY, "agentId" to "main", "sessionId" to SESSION, "goalId" to "goal-1", "action" to "edit", "objective" to "Ship it today")
      assertEquals(expected, expected.mapValues { params.getValue(it.key).jsonPrimitive.content })
      assertTrue(fixture.sent("sessions.goal.clear").isEmpty())
    }

  @Test
  fun clearSendsTheClosedPayloadAndRemovesTheGoal() =
    runTest {
      val fixture = fixture()
      fixture.answer("sessions.goal.clear", "cleared")
      val listed = fixture.gateway.callCount("sessions.list")
      fixture.goal = null
      assertTrue(fixture.mutate(ChatGoalAction.Clear("goal-1")))
      assertNull(fixture.row.goal)
      runCurrent()
      assertNull(fixture.row.goal)
      assertTrue("The session list is read again", fixture.gateway.callCount("sessions.list") > listed)
      val params = fixture.sent("sessions.goal.clear").single()
      assertEquals(setOf("sessionKey", "agentId", "sessionId", "goalId", "operationId", "issuedAtMs"), params.keys)
      assertEquals(JsonPrimitive("goal-1"), params["goalId"])
      assertEquals(JsonPrimitive(SESSION), params["sessionId"])
    }

  @Test
  fun startIsAChatSendIntentThatNamesTheAchievedGoalItReplaces() =
    runTest {
      val fixture = fixture(goal = null)
      fixture.gateway.respondChatSend("started")
      val history = fixture.gateway.callCount("chat.history")
      assertTrue(fixture.mutate(ChatGoalAction.Start("Ship it")))
      runCurrent()
      assertTrue("The Goal's first turn is read from history", fixture.gateway.callCount("chat.history") > history)
      val first = fixture.sent("chat.send").single()
      assertEquals(setOf("sessionKey", "agentId", "sessionId", "message", "idempotencyKey", "intent"), first.keys)
      assertEquals(JsonPrimitive("Ship it"), first["message"])
      val intent = first.getValue("intent").jsonObject
      assertEquals(setOf("kind", "version", "issuedAtMs"), intent.keys)
      assertEquals(JsonPrimitive("session-goal-start"), intent["kind"])
      assertEquals(JsonPrimitive(1), intent["version"])

      val next = fixture(goal = goalJson(status = "complete", updatedAt = 40))
      next.gateway.respondChatSend("started")
      assertFalse("An achieved Goal cannot be reworded", next.mutate(ChatGoalAction.Edit("goal-1", "More")))
      assertFalse("Nor replaced without naming it", next.mutate(ChatGoalAction.Start("More")))
      assertTrue(next.mutate(ChatGoalAction.Start("More", completed = next.row.goal)))
      val expected =
        next
          .sent("chat.send")
          .single()
          .getValue("intent")
          .jsonObject["expectedCompletedGoal"]
      assertEquals(json.parseToJsonElement("""{"id":"goal-1","updatedAt":40}"""), expected)
    }

  @Test
  fun nothingIsSentWithoutSupportAccessOrTheGoalTheUserSaw() =
    runTest {
      val fixture = fixture()
      val controller = fixture.controller
      val edit = ChatGoalAction.Edit("goal-1", "Ship it today")
      val clear = ChatGoalAction.Clear("goal-1")

      suspend fun refused(
        reason: String,
        action: ChatGoalAction,
      ) {
        assertFalse(reason, fixture.mutate(action))
        assertNotNull(reason, fixture.mutation?.error)
        assertEquals(reason, false, fixture.mutation?.saving)
        fixture.beforeEnqueue = {}
      }

      fixture.methods = setOf("sessions.goal.clear")
      refused("update is not advertised", edit)
      fixture.methods = setOf("sessions.goal.update")
      refused("clear is not advertised", clear)
      fixture.methods = setOf("sessions.goal.update", "sessions.goal.clear")

      controller.setReactionAccess(ChatReactionAccess(role = "operator", scopes = setOf("operator.read")))
      refused("read-only access", edit)
      controller.setReactionAccess(writer)
      fixture.beforeEnqueue = { controller.setReactionAccess(ChatReactionAccess(role = "operator", scopes = setOf("operator.read"))) }
      refused("access withdrawn before sending", clear)
      controller.setReactionAccess(writer)

      refused("another Goal", ChatGoalAction.Clear("goal-2"))
      refused("an unfinished Goal is never replaced", ChatGoalAction.Start("Other"))
      assertFalse("another session", controller.mutateGoal(owner, "session-0", edit))
      assertFalse("another chat", controller.mutateGoal(owner.copy(sessionKey = "agent:main:other"), SESSION, edit))
      fixture.beforeEnqueue = { fixture.catalogRevision += 1 }
      refused("reconnected before sending", edit)
      fixture.beforeEnqueue = { controller.switchSession("agent:main:other") }
      assertFalse("left the chat before sending", fixture.mutate(edit))

      val empty = fixture(goal = null)
      empty.capabilities = emptySet()
      assertFalse("start is not advertised", empty.mutate(ChatGoalAction.Start("Ship it")))

      for (gateway in listOf(fixture.gateway, empty.gateway)) {
        for (method in listOf("sessions.goal.update", "sessions.goal.clear", "chat.send")) assertEquals(method, 0, gateway.callCount(method))
      }
    }

  @Test
  fun aResetUnderTheSameKeyRefusesDecisionsAboutTheOldSession() =
    runTest {
      fun Fixture.reset(goal: String?) {
        val field = ""","goal":${goal ?: "null"}"""
        controller.handleGatewayEvent("sessions.changed", """{"reason":"reset","session":{"key":"$KEY","agentId":"main","sessionId":"session-2","updatedAt":9$field}}""")
        assertEquals("session-2", row.sessionId)
      }

      val decisions =
        listOf(
          null to ChatGoalAction.Start("Ship it"),
          goalJson() to ChatGoalAction.Edit("goal-1", "Ship it today"),
          goalJson() to ChatGoalAction.Clear("goal-1"),
        )
      for ((goal, action) in decisions) {
        for (whileSending in listOf(false, true)) {
          val fixture = fixture(goal)
          val selection = fixture.controller.selectionGeneration.value
          // The Goal still matches, so only the session tells the two apart.
          if (whileSending) fixture.beforeEnqueue = { fixture.reset(goal) } else fixture.reset(goal)
          val case = "$action whileSending=$whileSending"
          assertFalse(case, fixture.mutate(action))
          assertEquals("A reset keeps the chat selected", selection, fixture.controller.selectionGeneration.value)
          assertEquals("The refusal belongs to the old session", SESSION, fixture.mutation?.sessionId)
          assertNotNull(case, fixture.mutation?.error)
          for (method in listOf("sessions.goal.update", "sessions.goal.clear", "chat.send")) assertEquals(case, 0, fixture.gateway.callCount(method))
        }
      }

      val fixture = fixture(goal = null)
      fixture.reset(goal = null)
      fixture.gateway.respondChatSend("started")
      assertTrue("A decision about the new session goes through", fixture.controller.mutateGoal(owner, "session-2", ChatGoalAction.Start("Ship it")))
      assertEquals(JsonPrimitive("session-2"), fixture.sent("chat.send").single()["sessionId"])
    }

  @Test
  fun aRejectionShowsTheGatewaysReasonUntilDismissed() =
    runTest {
      val fixture = fixture()
      fixture.gateway.respond("sessions.goal.update") { throw GatewayRequestRejected(ErrorShape("INVALID_REQUEST", "goal changed; refresh and retry")) }
      val action = ChatGoalAction.Edit("goal-1", "Ship it today")
      assertFalse(fixture.mutate(action))
      assertEquals(ChatGoalMutation(SESSION, action, saving = false, error = "goal changed; refresh and retry"), fixture.mutation)
      assertEquals("Ship it", fixture.row.goal?.objective)
      fixture.controller.dismissGoalError(owner)
      assertNull(fixture.mutation)

      assertFalse(fixture.mutate(action))
      val operations = fixture.sent("sessions.goal.update").map { it["operationId"] }
      assertNotEquals("A refused change is over; trying again is a new one", operations[0], operations[1])
    }

  @Test
  fun anUnknownOutcomeIsRetriedAsTheSameOperation() =
    runTest {
      val fixture = fixture()
      val action = ChatGoalAction.Edit("goal-1", "Ship it today")
      val failures =
        listOf(
          GatewayRequestOutcomeUnknown("connection lost"),
          GatewayRequestRejected(ErrorShape("UNAVAILABLE", "goal store unavailable")),
        )
      for (failure in failures) {
        fixture.gateway.respond("sessions.goal.update") { throw failure }
        assertFalse(fixture.mutate(action))
        assertNotNull(fixture.mutation?.error)
      }
      // The first attempt had committed, so the Gateway replays its receipt; the list has the live Goal.
      fixture.goal = goalJson("Reworded on the web", updatedAt = 30)
      fixture.answer("sessions.goal.update", "updated", goal = goalJson("Ship it today", updatedAt = 12), replayed = true)
      assertTrue(fixture.mutate(action))
      assertEquals("Ship it", fixture.row.goal?.objective)
      runCurrent()
      assertEquals("Reworded on the web", fixture.row.goal?.objective)

      val sent = fixture.sent("sessions.goal.update")
      assertEquals(3, sent.size)
      assertEquals("Every retry is the same request", 1, sent.toSet().size)

      fixture.answer("sessions.goal.update", "updated", goal = goalJson("Ship it today", updatedAt = 40))
      assertTrue(fixture.mutate(action))
      assertNotEquals("A confirmed request is not reused", sent.first()["operationId"], fixture.sent("sessions.goal.update").last()["operationId"])
    }

  @Test
  fun aReceiptForSomethingElseIsNotSuccess() =
    runTest {
      val fixture = fixture()
      fixture.answer("sessions.goal.clear", "cleared", goalId = "goal-2")
      assertFalse(fixture.mutate(ChatGoalAction.Clear("goal-1")))
      assertNotNull(fixture.mutation?.error)
      assertEquals("goal-1", fixture.row.goal?.id)
    }
}
