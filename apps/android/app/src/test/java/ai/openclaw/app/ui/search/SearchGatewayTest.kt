package ai.openclaw.app.ui.search

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.NodeRuntime
import ai.openclaw.app.NodeRuntimeGatewayTestFixture
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.bindNodeRuntimeTestFixture
import ai.openclaw.app.gatewayRegistryEntry
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchGatewayTest {
  @Test
  fun realRequestLeaseRequiresAdvertisedMethodMatchingEndpointAndRevision() =
    runBlocking {
      val app = RuntimeEnvironment.getApplication() as NodeApp
      val previous = app.peekRuntime()
      val prefs = SecurePrefs(app, app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE))
      val runtime = NodeRuntime(app, prefs, initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val store = ViewModelStore()
      try {
        val id = gateway.endpoint.stableId
        prefs.gatewayRegistry.upsert(gatewayRegistryEntry(gateway.endpoint, null))
        prefs.gatewayRegistry.setActive(id)
        bindNodeRuntimeTestFixture(app, runtime)
        val model = MainViewModel(app, prefs, SavedStateHandle())
        store.put("search", model)
        gateway.respond = { request ->
          if (request.method == "sessions.search") """{"results":[{"sessionKey":"key","snippet":"hello"}]}""" else null
        }
        gateway.connect(methods = setOf("agents.list"))
        assertTrue(model.searchSessions(id, runtime.gatewayCatalogRevision.value, "hello").hits.isEmpty())
        gateway.connect(methods = setOf("agents.list", "sessions.search"))
        val revision = runtime.gatewayCatalogRevision.value
        assertTrue(model.searchSessions("other", revision, "hello").hits.isEmpty())
        assertTrue(model.searchSessions(id, revision - 1, "hello").hits.isEmpty())
        assertTrue(model.searchSessions(id, revision, " h ").hits.isEmpty())
        assertEquals(
          "hello",
          model
            .searchSessions(id, revision, "hello")
            .hits
            .single()
            .snippet,
        )
        assertEquals(listOf(id), gateway.requests.filter { it.method == "sessions.search" }.map { it.gatewayId })
      } finally {
        store.clear()
        bindNodeRuntimeTestFixture(app, previous)
        gateway.close()
      }
    }
}
