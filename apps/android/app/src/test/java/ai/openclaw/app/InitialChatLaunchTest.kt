package ai.openclaw.app

import ai.openclaw.app.chat.AndroidClientDatabases
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatTranscriptCache
import ai.openclaw.app.gateway.GatewayEndpoint
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.gateway.GatewayTlsProbeResult
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InitialChatLaunchTest {
  @Test
  fun startupDisconnectDoesNotDiscardCachedLaunchChat() =
    withCachedChat { runtime, endpoint, cache ->
      withTimeout(10_000) {
        cache.readStarted.await()
        val launch = async(start = CoroutineStart.UNDISPATCHED) { runtime.awaitLaunchChat(endpoint.stableId) }
        startupDisconnect(runtime)
        cache.resumeRead.complete(Unit)

        val snapshot = checkNotNull(launch.await())
        assertEquals(endpoint.stableId, snapshot.gatewayScope?.gatewayId)
        assertEquals("main", snapshot.ownerAgentId)
        assertEquals(runtime.mainSessionKey.value, snapshot.sessionKey)
      }
    }

  @Test
  fun preparedChatIsSingleUseAndDoesNotOverrideANewerSelection() =
    withCachedChat { runtime, endpoint, cache ->
      cache.resumeRead.complete(Unit)
      withTimeout(10_000) { checkNotNull(runtime.awaitLaunchChat(endpoint.stableId)) }
      val app = RuntimeEnvironment.getApplication() as NodeApp
      bindNodeRuntimeTestFixture(app, runtime)
      val viewModel = MainViewModel(app, runtime.prefs, SavedStateHandle())
      try {
        viewModel.setForeground(true)
        viewModel.setInitialChatEligible(true)
        viewModel.prepareInitialChat()
        assertTrue(viewModel.takeInitialChat())
        assertFalse(viewModel.takeInitialChat())

        viewModel.prepareInitialChat()
        runtime.switchChatSession("agent:main:other", "main")
        runtime.switchChatSession(runtime.mainSessionKey.value, "main")
        assertFalse(viewModel.takeInitialChat())
      } finally {
        viewModel.viewModelScope.cancel()
        bindNodeRuntimeTestFixture(app, null)
      }
    }

  @Test
  fun coldLaunchWaitsForCanonicalDeviceTranscriptAndRoster() {
    val endpoint = GatewayEndpoint.manual("127.0.0.1", 18789, tlsEnabled = true)
    withLaunchRuntime(endpoint, CompletableDeferred()) { runtime, cache ->
      val key = runtime.mainSessionKey.value
      assertTrue(key.startsWith("agent:main:node-"))
      cache.saveLastDefaultAgentId(endpoint.stableId, "main")
      val message = ChatMessage(id = "cached", role = "assistant", content = listOf(ChatMessageContent(type = "text", text = "Welcome back")), timestampMs = 1L)
      cache.saveTranscript(endpoint.stableId, "main", key, listOf(message))
      cache.saveSessions(endpoint.stableId, "main", listOf(ChatSessionEntry(key = key, updatedAtMs = 1L)))
      cache.beforeDefaultRead = { runtime.chat.prepareMainSessionKey(key.removePrefix("agent:main:")) }
      cache.pauseTranscript = key
      runtime.connect(endpoint)
      withTimeout(5_000) {
        val launch = async(start = CoroutineStart.UNDISPATCHED) { runtime.awaitLaunchChat(endpoint.stableId) }
        cache.transcriptStarted.await()
        assertFalse(launch.isCompleted)
        startupDisconnect(runtime)
        cache.resumeTranscript.complete(Unit)
        cache.readStarted.await()
        assertFalse(launch.isCompleted)
        cache.resumeRead.complete(Unit)
        assertEquals(key, launch.await()?.sessionKey)
        assertEquals(
          "Welcome back",
          runtime.chat.messages.value
            .single()
            .content
            .single()
            .text,
        )
        assertEquals(
          key,
          runtime.chat.sessions.value
            .single()
            .key,
        )
      }
    }
  }

  @Test
  fun uncachedDeviceChatWaitsForOperatorAndAgentDiscovery() {
    val roster = CompletableDeferred<GatewayWireRequest>()
    val server =
      GatewayWireTestServer { request ->
        suspend {
          when (request.method) {
            "connect" -> request.reply("""{"type":"hello-ok","server":{"host":"launch"},"features":{"methods":["agents.list"]},"auth":{"role":${request.params["role"]},"scopes":["operator.read"]},"snapshot":{}}""")
            "agents.list" -> roster.complete(request)
            else -> request.reply("{}")
          }
        }
      }
    try {
      withLaunchRuntime(server.endpoint) { runtime, cache ->
        cache.resumeRead.complete(Unit)
        runtime.connect(server.endpoint)
        withTimeout(10_000) {
          val request = roster.await()
          runtime.gatewayConnectionHandoff.first { !it.pending }
          assertNull(runtime.launchChatSnapshot(server.endpoint.stableId))
          val launch = async(Dispatchers.Unconfined) { runtime.awaitLaunchChat(server.endpoint.stableId) }
          assertFalse(launch.isCompleted)
          request.reply("""{"defaultId":"main","agents":[{"id":"main"}]}""")
          val snapshot = withTimeout(1_000) { checkNotNull(launch.await()) }
          assertEquals("main", snapshot.ownerAgentId)
          assertEquals(runtime.mainSessionKey.value, snapshot.sessionKey)
        }
      }
    } finally {
      runBlocking { server.close() }
    }
  }

  @Test
  fun trustPromptAbortsLaunchEvenDuringCacheHydration() {
    val endpoint = GatewayEndpoint.manual("127.0.0.1", 18789, tlsEnabled = true)
    val probe = CompletableDeferred<GatewayTlsProbeResult>()
    withLaunchRuntime(endpoint, probe) { runtime, cache ->
      cache.saveLastDefaultAgentId(endpoint.stableId, "main")
      runtime.connect(endpoint)
      withTimeout(5_000) {
        cache.readStarted.await()
        val launch = async(start = CoroutineStart.UNDISPATCHED) { runtime.awaitLaunchChat(endpoint.stableId) }
        probe.complete(GatewayTlsProbeResult(fingerprintSha256 = "ab".repeat(32)))
        runtime.pendingGatewayTrust.first { it != null }
        assertNull(withTimeout(1_000) { launch.await() })
        assertFalse(cache.resumeRead.isCompleted)
      }
    }
  }

  private fun startupDisconnect(runtime: NodeRuntime) {
    val operator = ReflectionHelpers.getField<GatewaySession>(runtime, "operatorSession")
    val onDisconnected = ReflectionHelpers.getField<(String) -> Unit>(operator, "onDisconnected")
    onDisconnected("Connecting…")
  }

  private class PausedCache(
    private val cache: ChatTranscriptCache,
  ) : ChatTranscriptCache by cache {
    var pauseSessions = false
    val readStarted = CompletableDeferred<Unit>()
    val resumeRead = CompletableDeferred<Unit>()

    var beforeDefaultRead: () -> Unit = {}
    var pauseTranscript: String? = null
    val transcriptStarted = CompletableDeferred<Unit>()
    val resumeTranscript = CompletableDeferred<Unit>()

    override suspend fun loadLastDefaultAgentId(gatewayId: String): String? {
      beforeDefaultRead()
      return cache.loadLastDefaultAgentId(gatewayId)
    }

    override suspend fun loadTranscript(
      gatewayId: String,
      agentId: String,
      sessionKey: String,
    ): List<ChatMessage> {
      if (sessionKey == pauseTranscript) {
        transcriptStarted.complete(Unit)
        resumeTranscript.await()
      }
      return cache.loadTranscript(gatewayId, agentId, sessionKey)
    }

    override suspend fun loadSessions(
      gatewayId: String,
      agentId: String,
    ): List<ChatSessionEntry> {
      if (pauseSessions) {
        readStarted.complete(Unit)
        resumeRead.await()
      }
      return cache.loadSessions(gatewayId, agentId)
    }
  }

  private fun withCachedChat(block: suspend (NodeRuntime, GatewayEndpoint, PausedCache) -> Unit) {
    ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { socket ->
      val endpoint = GatewayEndpoint.manual("127.0.0.1", socket.localPort)
      withLaunchRuntime(endpoint) { runtime, cache ->
        cache.saveLastDefaultAgentId(endpoint.stableId, "main")
        cache.saveSessions(endpoint.stableId, "main", listOf(ChatSessionEntry(key = runtime.mainSessionKey.value, updatedAtMs = 1L)))
        runtime.connect(endpoint)
        block(runtime, endpoint, cache)
      }
    }
  }

  private fun withLaunchRuntime(
    endpoint: GatewayEndpoint,
    probe: CompletableDeferred<GatewayTlsProbeResult>? = null,
    block: suspend (NodeRuntime, PausedCache) -> Unit,
  ) {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val prefs = SecurePrefs(app, app.getSharedPreferences("initial-chat", Context.MODE_PRIVATE))
    prefs.setManualTls(probe != null)
    prefs.setOnboardingCompleted(true)
    prefs.gatewayRegistry.upsert(gatewayRegistryEntry(endpoint, null))
    prefs.gatewayRegistry.setActive(endpoint.stableId)
    AndroidClientDatabases.inMemory(app).use { databases ->
      val cache = PausedCache(databases.transcriptCache())
      val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.Live, tlsFingerprintProbe = { _, _ -> checkNotNull(probe).await() }, initialForeground = false, initialReconnectSuppressed = true, externalTranscriptCache = cache)
      try {
        runBlocking {
          withTimeout(5_000) { runtime.chat.historyLoading.first { !it } }
          cache.pauseSessions = true
          block(runtime, cache)
        }
      } finally {
        cache.resumeRead.complete(Unit)
        cache.resumeTranscript.complete(Unit)
        closeNodeRuntimeTestFixture(runtime)
      }
    }
  }
}
