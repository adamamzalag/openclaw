package ai.openclaw.app

import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatPanelsRuntimeTest {
  private var gatewayForCleanup: NodeRuntimeGatewayTestFixture? = null

  @After
  fun tearDown() {
    runBlocking { gatewayForCleanup?.close() }
  }

  @Test
  fun aPanelReadReachesItsOwnGatewayAndChat() {
    runBlocking {
      val gateway = createGateway()
      gateway.respond = { request -> if (request.method == "sessions.files.list") """{"root":"/work","files":[]}""" else null }
      val files = gateway.runtime.chatPanels.files(ChatPanelTarget(gateway.endpoint.stableId, "agent:coder:main", "coder"))
      assertEquals("/work", files.root)
      val request = gateway.requests.single { it.method == "sessions.files.list" }
      assertEquals("agent:coder:main", request.params["sessionKey"]?.jsonPrimitive?.content)
      assertEquals("coder", request.params["agentId"]?.jsonPrimitive?.content)
    }
  }

  @Test
  fun aChatOfAnotherGatewaySendsNothing() {
    runBlocking {
      val gateway = createGateway()
      assertThrows(CancellationException::class.java) {
        runBlocking { gateway.runtime.chatPanels.files(ChatPanelTarget("other", "agent:coder:main", "coder")) }
      }
      gateway.awaitWire()
      assertFalse(gateway.requests.any { it.method == "sessions.files.list" })
    }
  }

  @Test
  fun aMethodTheGatewayDoesNotOfferIsNeverCalled() {
    runBlocking {
      val gateway = createGateway()
      assertTrue("sessions.files.list" in gateway.runtime.chatPanelMethods.value)
      assertThrows(IllegalStateException::class.java) {
        runBlocking { gateway.runtime.chatPanels.processes(ChatPanelTarget(gateway.endpoint.stableId, "agent:coder:main", "coder")) }
      }
      gateway.awaitWire()
      assertFalse(gateway.requests.any { it.method == "sessions.processes.list" })
    }
  }

  /** The panels tie workspace access to this number, so a new socket to the same Gateway must never reuse it. */
  @Test
  fun aNewSocketToTheSameGatewayMovesTheRevisionOn() {
    runBlocking {
      val gateway = createGateway()
      val runtime = gateway.runtime
      val session = ReflectionHelpers.getField<GatewaySession>(runtime, "operatorSession")
      val first = checkNotNull(session.captureRequestLease())
      val revision = runtime.gatewayCatalogRevision.value
      val methods = runtime.chatPanelMethods.value
      session.reconnect()
      gateway.await {
        session.captureRequestLease() != null && !first.isCurrent() &&
          ReflectionHelpers.getField<Boolean>(runtime, "operatorConnected") && runtime.chatPanelMethods.value == methods
      }
      assertEquals(gateway.endpoint.stableId, session.currentEndpointStableId())
      assertTrue(runtime.gatewayCatalogRevision.value > revision)
    }
  }

  private suspend fun createGateway(): NodeRuntimeGatewayTestFixture {
    val app = RuntimeEnvironment.getApplication()
    val prefs = app.getSharedPreferences("openclaw.panels.test.${UUID.randomUUID()}", android.content.Context.MODE_PRIVATE)
    val runtime = NodeRuntime(app, SecurePrefs(app, securePrefsOverride = prefs))
    return NodeRuntimeGatewayTestFixture(runtime).also {
      gatewayForCleanup = it
      it.connect(methods = setOf("agents.list", "sessions.files.list"))
    }
  }
}
