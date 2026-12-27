package ai.openclaw.app

import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.gateway.GatewayRequestNotEnqueued
import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
      val files = gateway.runtime.chatPanels.files(target(gateway), gateway.runtime.gatewayCatalogRevision.value)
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
        runBlocking { gateway.runtime.chatPanels.files(ChatPanelTarget("other", "agent:coder:main", "coder"), gateway.runtime.gatewayCatalogRevision.value) }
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
        runBlocking { gateway.runtime.chatPanels.processes(target(gateway)) }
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
      val revision = runtime.gatewayCatalogRevision.value
      reconnect(gateway)
      assertEquals(gateway.endpoint.stableId, session(gateway).currentEndpointStableId())
      assertTrue(runtime.gatewayCatalogRevision.value > revision)
    }
  }

  @Test
  fun aWorkspaceReadThatWaitedNeverGoesOutOnTheNextConnection() {
    runBlocking {
      val gateway = createGateway()
      gateway.respond = ::workspaceReply
      val panels = gateway.runtime.chatPanels
      val approved = gateway.runtime.gatewayCatalogRevision.value
      val reconnected = CompletableDeferred<Unit>()
      val reads =
        listOf<suspend (Long) -> Any?>(
          { panels.files(target(gateway), it, search = "App") },
          { panels.file(target(gateway), it, "src/App.kt") },
          { gateway.runtime.loadSessionDiff(SESSION_KEY, "coder", gateway.endpoint.stableId, it) },
        )
      val waiting =
        reads.map { read ->
          async {
            // The search field's pause, over only once the next socket is ready.
            delay(250)
            reconnected.await()
            runCatching { read(approved) }.exceptionOrNull()
          }
        }
      reconnect(gateway)
      reconnected.complete(Unit)
      for (failure in waiting.awaitAll()) assertTrue("$failure", failure is CancellationException)
      gateway.awaitWire()
      assertEquals(emptyList<String>(), workspaceRequests(gateway))

      for (read in reads) read(gateway.runtime.gatewayCatalogRevision.value)
      assertEquals(listOf("sessions.files.list", "sessions.files.get", "sessions.diff"), workspaceRequests(gateway))
    }
  }

  /** The last moment before sending: the read already holds the socket and waits only for its turn to write. */
  @Test
  fun theRevisionIsCheckedAsTheReadGoesOut() {
    runBlocking {
      val gateway = createGateway()
      gateway.respond = ::workspaceReply
      val runtime = gateway.runtime
      val approved = runtime.gatewayCatalogRevision.value
      val writing = ReflectionHelpers.getField<Mutex>(session(gateway), "writeLock")
      writing.lock()
      val reads =
        listOf<suspend () -> Any?>(
          { runtime.chatPanels.files(target(gateway), approved, search = "App") },
          { runtime.loadSessionDiff(SESSION_KEY, "coder", gateway.endpoint.stableId, approved) },
        ).map { read -> async(start = CoroutineStart.UNDISPATCHED) { runCatching { read() }.exceptionOrNull() } }
      assertTrue(reads.none { it.isCompleted })
      ReflectionHelpers.getField<MutableStateFlow<Long>>(runtime, "gatewayMethodsEpoch").value += 1
      writing.unlock()
      for (failure in reads.awaitAll()) assertTrue("$failure", failure is CancellationException)
      gateway.awaitWire()
      assertEquals(emptyList<String>(), workspaceRequests(gateway))
    }
  }

  @Test
  fun aReadCutOffByAReconnectIsDroppedRatherThanFailed() {
    runBlocking {
      val gateway = createGateway()
      val never = CompletableDeferred<String>()
      gateway.respond = { request -> if (request.method == "sessions.files.list") never.await() else null }
      val approved = gateway.runtime.gatewayCatalogRevision.value
      val read = async { runCatching { gateway.runtime.chatPanels.files(target(gateway), approved) }.exceptionOrNull() }
      gateway.request("sessions.files.list")
      reconnect(gateway)
      val failure = read.await()
      assertTrue("$failure", failure is CancellationException)
      gateway.awaitWire()
      assertEquals("Not sent again", listOf("sessions.files.list"), workspaceRequests(gateway))
      never.complete("{}")
    }
  }

  /** A socket is retired first and reported lost later; holding back the report keeps that moment open. */
  @Test
  fun aReadBetweenLosingTheSocketAndHearingOfItIsDroppedRatherThanFailed() {
    runBlocking {
      val gateway = createGateway()
      gateway.respond = ::workspaceReply
      val runtime = gateway.runtime
      val session = session(gateway)
      val approved = runtime.gatewayCatalogRevision.value
      val reads =
        listOf<suspend () -> Any?>(
          { runtime.chatPanels.files(target(gateway), approved) },
          { runtime.chatPanels.file(target(gateway), approved, "src/App.kt") },
          { runtime.loadSessionDiff(SESSION_KEY, "coder", gateway.endpoint.stableId, approved) },
        )
      synchronized(ReflectionHelpers.getField<Any>(session, "notificationLock")) {
        session.reconnect()
        for (read in reads) {
          assertNull(session.captureRequestLease())
          assertEquals(approved, runtime.gatewayCatalogRevision.value)
          val failure = runCatching { runBlocking { read() } }.exceptionOrNull()
          assertTrue("$failure", failure is CancellationException)
        }
      }
      gateway.await { session.captureRequestLease() != null }
      gateway.awaitWire()
      assertEquals(emptyList<String>(), workspaceRequests(gateway))
    }
  }

  @Test
  fun aReadWithNoConnectionAtAllStillFails() {
    runBlocking {
      val gateway = createGateway()
      val runtime = gateway.runtime
      session(gateway).disconnectAndJoin()
      val offline = runtime.gatewayCatalogRevision.value
      val failure = runCatching { runtime.loadSessionDiff(SESSION_KEY, "coder", gateway.endpoint.stableId, offline) }.exceptionOrNull()
      assertTrue("$failure", failure is GatewayRequestNotEnqueued)
    }
  }

  private fun target(gateway: NodeRuntimeGatewayTestFixture) = ChatPanelTarget(gateway.endpoint.stableId, SESSION_KEY, "coder")

  private fun session(gateway: NodeRuntimeGatewayTestFixture) = ReflectionHelpers.getField<GatewaySession>(gateway.runtime, "operatorSession")

  private fun workspaceRequests(gateway: NodeRuntimeGatewayTestFixture): List<String> = gateway.requests.map { it.method }.filter { it.startsWith("sessions.files") || it == "sessions.diff" }

  @Suppress("RedundantSuspendModifier")
  private suspend fun workspaceReply(request: GatewayWireRequest): String? =
    when (request.method) {
      "sessions.files.list" -> """{"root":"/work","files":[]}"""
      "sessions.files.get" -> """{"file":{"path":"src/App.kt","name":"App.kt","content":"hi","size":2}}"""
      "sessions.diff" -> """{"sessionKey":"$SESSION_KEY","files":[],"additions":0,"deletions":0}"""
      else -> null
    }

  /** Swaps the socket under the same Gateway, as a short network drop does. */
  private suspend fun reconnect(gateway: NodeRuntimeGatewayTestFixture) {
    val runtime = gateway.runtime
    val session = session(gateway)
    val first = checkNotNull(session.captureRequestLease())
    val methods = runtime.chatPanelMethods.value
    session.reconnect()
    gateway.await {
      session.captureRequestLease() != null && !first.isCurrent() &&
        ReflectionHelpers.getField<Boolean>(runtime, "operatorConnected") && runtime.chatPanelMethods.value == methods
    }
  }

  private suspend fun createGateway(): NodeRuntimeGatewayTestFixture {
    val app = RuntimeEnvironment.getApplication()
    val prefs = app.getSharedPreferences("openclaw.panels.test.${UUID.randomUUID()}", android.content.Context.MODE_PRIVATE)
    val runtime = NodeRuntime(app, SecurePrefs(app, securePrefsOverride = prefs))
    return NodeRuntimeGatewayTestFixture(runtime).also {
      gatewayForCleanup = it
      it.connect(methods = setOf("agents.list", "sessions.files.list", "sessions.files.get", "sessions.diff"))
    }
  }

  private companion object {
    const val SESSION_KEY = "agent:coder:main"
  }
}
