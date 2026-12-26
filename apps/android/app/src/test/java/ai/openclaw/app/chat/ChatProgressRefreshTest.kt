package ai.openclaw.app.chat

import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayErrorDetails
import ai.openclaw.app.gateway.GatewayRequestRejected
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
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

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatProgressRefreshTest {
  private val key = "agent:research:thread"
  private val owner = ChatComposerOwner("gateway-test", "research", key)

  private inner class Fixture(
    test: TestScope,
    var revision: Int = 1,
  ) {
    val gateway = ScriptedGateway(chatControllerTestJson)
    var receiptRevision = 1
    val controller = test.backgroundScope.createChatController(requestGateway = gateway::request)

    init {
      gateway.respondWith("chat.history", historyResponse("session-research", emptyList()))
      gateway.respond("progressCard.get") { """{"card":{"sessionKey":"$key","revision":$revision,"updatedAt":10,"markdown":"Working","steps":[]}}""" }
      gateway.respond("progressCard.refresh") { """{"runId":"refresh-run","status":"accepted","revision":$receiptRevision}""" }
      controller.switchSession(key, "research")
      test.runCurrent()
    }

    fun request() = controller.requestProgressRefresh(owner, controller.selectionGeneration.value)

    fun shownRevision() = controller.progressCard.value?.revision

    fun phase() = controller.progressRefreshes.value[owner]?.phase

    fun params(): List<JsonObject> = gateway.calls.filter { it.method == "progressCard.refresh" }.map { chatControllerTestJson.parseToJsonElement(requireNotNull(it.paramsJson)).jsonObject }

    fun publish(next: Int) {
      revision = next
      controller.handleGatewayEvent("progressCard.changed", """{"sessionKey":"$key","revision":$next}""")
    }
  }

  @Test
  fun refreshSendsTheContractAndFinishesOnlyWithANewerCard() =
    runTest {
      val fixture = Fixture(this)
      assertTrue(fixture.request())
      assertFalse("One request at a time", fixture.request())
      runCurrent()
      val params = fixture.params().single()
      assertEquals(setOf("sessionKey", "idempotencyKey"), params.keys)
      assertEquals(key, params.getValue("sessionKey").jsonPrimitive.content)
      assertTrue(
        params
          .getValue("idempotencyKey")
          .jsonPrimitive.content
          .isNotBlank(),
      )
      assertEquals("Accepted is not updated", ChatProgressRefreshPhase.Pending, fixture.phase())
      fixture.publish(1)
      runCurrent()
      assertEquals("The same revision is not an answer", ChatProgressRefreshPhase.Pending, fixture.phase())
      fixture.publish(2)
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.Updated, fixture.phase())
      assertTrue(fixture.request())
      runCurrent()
      assertNotEquals("A finished request is not repeated", params["idempotencyKey"], fixture.params().last()["idempotencyKey"])
    }

  @Test
  fun onlyACardNewerThanTheGatewaysOwnBaselineFinishesARefresh() =
    runTest {
      val fixture = Fixture(this, revision = 3)
      assertEquals(3, fixture.shownRevision())
      fixture.receiptRevision = 4
      assertTrue(fixture.request())
      runCurrent()
      fixture.publish(4)
      runCurrent()
      assertEquals(4, fixture.shownRevision())
      assertEquals("Revision 4 is what the Gateway started from", ChatProgressRefreshPhase.Pending, fixture.phase())

      advanceTimeBy(PROGRESS_CARD_REFRESH_TIMEOUT_MS + 1)
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.TimedOut, fixture.phase())
      assertTrue(fixture.request())
      runCurrent()
      assertEquals("A retry keeps the receipt's baseline", ChatProgressRefreshPhase.Pending, fixture.phase())
      fixture.publish(5)
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.Updated, fixture.phase())
    }

  @Test
  fun aReceiptWithoutABaselineIsNotAccepted() =
    runTest {
      for (receipt in listOf("""{"runId":"r","status":"accepted"}""", """{"runId":"r","status":"accepted","revision":"4"}""", """{"runId":"r","status":"accepted","revision":0}""")) {
        val fixture = Fixture(this)
        fixture.gateway.respondWith("progressCard.refresh", receipt)
        assertTrue(fixture.request())
        runCurrent()
        assertEquals(receipt, ChatProgressRefreshPhase.Failed, fixture.phase())
      }
    }

  @Test
  fun retryRepeatsAnUnconfirmedRequestButReplacesATerminalOne() =
    runTest {
      val fixture = Fixture(this)
      var code: String? = null
      fixture.gateway.respond("progressCard.refresh") {
        throw GatewayRequestRejected(
          ErrorShape("UNAVAILABLE", "try later", details = GatewayErrorDetails(code = code, canRetryWithDeviceToken = false, recommendedNextStep = null)),
        )
      }
      assertTrue(fixture.request())
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.Failed, fixture.phase())
      code = PROGRESS_CARD_REFRESH_TERMINAL
      assertTrue(fixture.request())
      runCurrent()
      assertTrue(fixture.request())
      runCurrent()
      val keys = fixture.params().map { it.getValue("idempotencyKey").jsonPrimitive.content }
      assertEquals(keys[0], keys[1])
      assertNotEquals(keys[1], keys[2])
    }

  @Test
  fun silenceTimesOutAndALateCardStillCounts() =
    runTest {
      val fixture = Fixture(this)
      assertTrue(fixture.request())
      runCurrent()
      advanceTimeBy(PROGRESS_CARD_REFRESH_TIMEOUT_MS + 1)
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.TimedOut, fixture.phase())
      fixture.publish(2)
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.Updated, fixture.phase())
    }

  @Test
  fun aLateAnswerBelongsToTheChatThatAsked() =
    runTest {
      val fixture = Fixture(this)
      val held = CompletableDeferred<String>()
      fixture.gateway.respond("progressCard.refresh") { held.await() }
      val drawn = fixture.controller.selectionGeneration.value
      assertTrue(fixture.request())
      runCurrent()
      fixture.controller.switchSession("agent:research:other", "research")
      runCurrent()
      val other = owner.copy(sessionKey = "agent:research:other")
      assertFalse("A stale sheet cannot ask for another chat", fixture.controller.requestProgressRefresh(other, drawn))
      held.completeExceptionally(IllegalStateException("gone"))
      runCurrent()
      assertEquals(ChatProgressRefreshPhase.Failed, fixture.phase())
      assertNull(fixture.controller.progressRefreshes.value[other])
      fixture.controller.onGatewayScopeChanging()
      assertTrue(
        fixture.controller.progressRefreshes.value
          .isEmpty(),
      )
    }

  @Test
  fun trackerIgnoresAnswersToAnEarlierRequest() {
    var next = 0
    val tracker = ChatProgressRefreshTracker { "key-${next++}" }
    val first = requireNotNull(tracker.begin(owner, currentRevision = 3))
    assertNull(tracker.begin(owner, currentRevision = 3))
    tracker.failed(owner, first.idempotencyKey, terminal = true)
    val second = requireNotNull(tracker.begin(owner, currentRevision = 3))
    tracker.failed(owner, first.idempotencyKey, terminal = false)
    tracker.accepted(owner, first.idempotencyKey, baselineRevision = 3)
    assertEquals(ChatProgressRefreshPhase.Pending, tracker.states.value[owner]?.phase)
    // The card can arrive before the acknowledgement.
    tracker.cardLoaded(owner, 4)
    assertEquals(ChatProgressRefreshPhase.Pending, tracker.states.value[owner]?.phase)
    tracker.accepted(owner, second.idempotencyKey, baselineRevision = 3)
    assertEquals(ChatProgressRefreshPhase.Updated, tracker.states.value[owner]?.phase)
    tracker.clear()
    tracker.timedOut(owner, second.idempotencyKey)
    assertTrue(tracker.states.value.isEmpty())
    assertNotNull(tracker.begin(owner, currentRevision = 4))
  }
}
