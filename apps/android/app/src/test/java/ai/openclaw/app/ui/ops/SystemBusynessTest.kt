package ai.openclaw.app.ui.ops

import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SystemBusynessTest {
  @Test
  fun gatewayVitalsActivityAndVisibleSessionsAreSeparateFromPhoneLatency() =
    runTest {
      val requests = mutableMapOf<String, String?>()
      val connection =
        opsConnection(scopes = listOf("operator.read")) { method, params ->
          requests[method] = params
          when (method) {
            "system.info" -> """{"eventLoop":{"cpuCoreRatio":1.25,"cpuBreakdown":{"hostUtilization":0.4}},"processMemory":{"rssBytes":512},"memoryTotalBytes":8192,"memoryFreeBytes":3000,"uptimeMs":230000,"pingMs":600}"""
            "diagnostics.lanes" -> """{"lanes":[{"lane":"main","activeCount":2,"queuedCount":0},{"lane":"idle","activeCount":0,"queuedCount":0}],"dynamic":{"activeCount":1,"queuedCount":4},"workerCount":7}"""
            "sessions.list" -> """{"count":1,"totalCount":12,"hasMore":true}"""
            else -> error(method)
          }
        }
      var elapsed = 0L
      val sample = connection.sampleBusyness(BusynessSample()) { elapsed.also { elapsed += 17_000_000 } }
      assertEquals(mapOf("system.info" to "{}", "diagnostics.lanes" to "{}", "sessions.list" to """{"activeOnly":true,"rowMode":"compact","limit":1}"""), requests)
      assertEquals(GatewayVitals(1.25, 0.4, 512, 5192, 8192, 230000), sample.vitals)
      assertEquals(LaneActivity(3, 4, listOf("main"), 7), sample.activity)
      assertEquals(12L, sample.sessions)
      assertEquals(17L, sample.roundTripMs)
      val at = checkNotNull(sample.refreshedAt)
      assertFalse(sample.stale(at))
      assertTrue(sample.stale(at + 16000))
    }

  @Test
  fun missingScopeAndUnsupportedMethodsDoNotLeakPreviousSamplesOrSendRequests() =
    runTest {
      val previous = BusynessSample(sessions = 5, refreshedAt = 10)
      val denied = opsConnection(scopes = emptyList()) { _, _ -> error("unexpected") }.sampleBusyness(previous)
      assertEquals(BusynessSample(gaps = setOf(OpsGap.Permission)), denied)
      val partial = opsConnection(methods = setOf("system.info")) { _, _ -> """{"uptimeMs":12000}""" }.sampleBusyness(previous)
      assertEquals(setOf(OpsGap.Unsupported), partial.gaps)
      assertNull(partial.vitals?.cores)
      assertNull(partial.sessions)
      assertNull(partial.activity)
      val failed = opsConnection { _, _ -> error("offline") }.sampleBusyness(previous)
      assertEquals(10L, failed.refreshedAt)
      assertTrue(failed.stale(11))
      assertNull(failed.roundTripMs)
    }

  @Test
  fun gatewayRejectionsPreserveAvailableSectionsAndNeverInventMetricValues() =
    runTest {
      val client =
        opsConnection { method, _ ->
          when (method) {
            "system.info" -> throw GatewayRequestRejected(ErrorShape("FORBIDDEN", "missing scope: operator.read"))
            "diagnostics.lanes" -> throw GatewayRequestRejected(ErrorShape("INVALID_REQUEST", "unknown method: diagnostics.lanes"))
            else -> """{"totalCount":0}"""
          }
        }
      val sample = client.sampleBusyness(BusynessSample())
      assertEquals(setOf(OpsGap.Permission, OpsGap.Unsupported), sample.gaps)
      assertNull(sample.vitals)
      assertNull(sample.activity)
      assertEquals(0L, sample.sessions)
    }

  @Test
  fun pollsOnlyWhileResumedAndStopsOnCloseOrDisconnect() =
    runTest {
      Dispatchers.setMain(StandardTestDispatcher(testScheduler))
      try {
        val owner =
          object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
          }
        var connected = true
        var calls = 0
        val refresh = Channel<Unit>(Channel.CONFLATED)
        val client =
          opsConnection(methods = setOf("system.info"), selected = { connected }) { _, _ ->
            calls++
            """{"uptimeMs":1}"""
          }
        val job = launch { client.pollBusyness(owner.lifecycle, refresh) {} }
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        runCurrent()
        assertEquals(0, calls)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        advanceTimeBy(5100)
        assertEquals(2, calls)
        refresh.trySend(Unit)
        runCurrent()
        assertEquals(3, calls)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        advanceTimeBy(10000)
        assertEquals(3, calls)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        runCurrent()
        assertEquals(4, calls)
        connected = false
        advanceTimeBy(6000)
        assertEquals(4, calls)
        job.cancel()
        connected = true
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        advanceTimeBy(6000)
        assertEquals(4, calls)
      } finally {
        Dispatchers.resetMain()
      }
    }
}
