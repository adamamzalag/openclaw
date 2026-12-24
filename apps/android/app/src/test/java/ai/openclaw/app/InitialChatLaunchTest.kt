package ai.openclaw.app

import ai.openclaw.app.chat.AndroidClientDatabases
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.ChatTranscriptCache
import ai.openclaw.app.gateway.GatewayEndpoint
import ai.openclaw.app.gateway.GatewaySession
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val operator = ReflectionHelpers.getField<GatewaySession>(runtime, "operatorSession")
        val onDisconnected = ReflectionHelpers.getField<(String) -> Unit>(operator, "onDisconnected")
        onDisconnected("Connecting…")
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

  private class PausedCache(
    private val cache: ChatTranscriptCache,
  ) : ChatTranscriptCache by cache {
    val readStarted = CompletableDeferred<Unit>()
    val resumeRead = CompletableDeferred<Unit>()

    override suspend fun loadSessions(
      gatewayId: String,
      agentId: String,
    ): List<ChatSessionEntry> {
      readStarted.complete(Unit)
      resumeRead.await()
      return cache.loadSessions(gatewayId, agentId)
    }
  }

  private fun withCachedChat(block: suspend (NodeRuntime, GatewayEndpoint, PausedCache) -> Unit) {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    // Reserve a loopback port without serving a gateway hello.
    ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { socket ->
      val endpoint = GatewayEndpoint.manual("127.0.0.1", socket.localPort)
      val prefs = SecurePrefs(app, app.getSharedPreferences("initial-chat", Context.MODE_PRIVATE))
      prefs.setManualTls(false)
      prefs.setOnboardingCompleted(true)
      prefs.gatewayRegistry.upsert(gatewayRegistryEntry(endpoint, null))
      prefs.gatewayRegistry.setActive(endpoint.stableId)
      AndroidClientDatabases.inMemory(app).use { databases ->
        val cache = PausedCache(databases.transcriptCache())
        val runtime = NodeRuntime(app, prefs, NodeRuntimeMode.Live, initialForeground = false, initialReconnectSuppressed = true, externalTranscriptCache = cache)
        try {
          runBlocking {
            cache.saveLastDefaultAgentId(endpoint.stableId, "main")
            cache.saveSessions(endpoint.stableId, "main", listOf(ChatSessionEntry(key = runtime.mainSessionKey.value, updatedAtMs = 1L)))
            runtime.connect(endpoint)
            block(runtime, endpoint, cache)
          }
        } finally {
          cache.resumeRead.complete(Unit)
          closeNodeRuntimeTestFixture(runtime)
        }
      }
    }
  }
}
