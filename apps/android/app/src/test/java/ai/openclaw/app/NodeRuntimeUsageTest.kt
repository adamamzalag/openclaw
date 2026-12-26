package ai.openclaw.app

import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import ai.openclaw.app.ui.usage.UsagePeriod
import ai.openclaw.app.ui.usage.reportFixture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NodeRuntimeUsageTest {
  private val params = UsagePeriod.Month.params()

  @Test
  fun unadvertisedUsageWorksWithAndWithoutMethodListAndRetiresOldRevision() =
    withGateway { gateway ->
      val runtime = gateway.runtime
      gateway.respond = { if (it.method == "sessions.usage") reportFixture().toString() else null }
      gateway.connect(methods = setOf("usage.status"), scopes = listOf("operator.read"))
      val revision = runtime.gatewayCatalogRevision.value
      assertEquals(reportFixture(), runtime.sessionUsage(revision, params))
      assertEquals(params, gateway.request("sessions.usage").params)

      gateway.connect(methods = null)
      assertThrows(IllegalStateException::class.java) { runBlocking { runtime.sessionUsage(revision, params) } }
      assertEquals(reportFixture(), runtime.sessionUsage(runtime.gatewayCatalogRevision.value, params))
      assertEquals(2, gateway.requests.count { it.method == "sessions.usage" })
    }

  @Test
  fun onlyMethodRejectionsMeanUnsupported() =
    withGateway { gateway ->
      gateway.connect(methods = setOf("usage.status"))
      val runtime = gateway.runtime
      val revision = runtime.gatewayCatalogRevision.value

      fun reject(error: ErrorShape) {
        gateway.respond = { if (it.method == "sessions.usage") throw GatewayRequestRejected(error) else null }
      }

      reject(ErrorShape("INVALID_REQUEST", "unknown method: sessions.usage"))
      assertNull(runtime.sessionUsage(revision, params))
      reject(ErrorShape("UNSUPPORTED_METHOD", "Unavailable on this version"))
      assertNull(runtime.sessionUsage(revision, params))
      for (code in listOf("FORBIDDEN", "INVALID_REQUEST")) {
        reject(ErrorShape(code, "missing scope: operator.read"))
        assertThrows(SecurityException::class.java) { runBlocking { runtime.sessionUsage(revision, params) } }
      }
      reject(ErrorShape("UNAVAILABLE", "Try again", retryable = true))
      assertThrows(GatewayRequestRejected::class.java) { runBlocking { runtime.sessionUsage(revision, params) } }
      assertEquals(5, gateway.requests.count { it.method == "sessions.usage" })
    }

  private fun withGateway(test: suspend (NodeRuntimeGatewayTestFixture) -> Unit) =
    runBlocking {
      val app = RuntimeEnvironment.getApplication()
      val prefs = app.getSharedPreferences("openclaw.usage.test.${UUID.randomUUID()}", android.content.Context.MODE_PRIVATE)
      val gateway = NodeRuntimeGatewayTestFixture(NodeRuntime(app, SecurePrefs(app, securePrefsOverride = prefs)))
      try {
        test(gateway)
      } finally {
        gateway.close()
      }
    }
}
