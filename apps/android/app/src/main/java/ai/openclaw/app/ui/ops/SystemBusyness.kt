package ai.openclaw.app.ui.ops

import ai.openclaw.app.gateway.GatewayRequestRejected
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal data class GatewayVitals(
  val cores: Double?,
  val hostCpu: Double?,
  val rss: Long?,
  val hostUsed: Long?,
  val hostTotal: Long?,
  val uptimeMs: Long?,
)

internal data class LaneActivity(
  val active: Long?,
  val queued: Long?,
  val busy: List<String>,
  val workers: Long?,
)

internal enum class OpsGap { Permission, Unsupported, Failed }

internal data class BusynessSample(
  val vitals: GatewayVitals? = null,
  val activity: LaneActivity? = null,
  val sessions: Long? = null,
  val roundTripMs: Long? = null,
  val refreshedAt: Long? = null,
  val gaps: Set<OpsGap> = emptySet(),
) {
  fun stale(now: Long): Boolean = refreshedAt != null && (now - refreshedAt !in 0..15_000 || OpsGap.Failed in gaps)
}

private fun JsonObject.count(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

private fun JsonObject.ratio(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }

private fun JsonObject.vitals(): GatewayVitals {
  val loop = obj("eventLoop")
  val total = count("memoryTotalBytes")
  val free = count("memoryFreeBytes")
  return GatewayVitals(
    cores = loop?.ratio("cpuCoreRatio"),
    hostCpu = loop?.obj("cpuBreakdown")?.ratio("hostUtilization")?.takeIf { it <= 1 },
    rss = obj("processMemory")?.count("rssBytes"),
    hostUsed = if (total != null && free != null && free <= total) total - free else null,
    hostTotal = total,
    uptimeMs = count("uptimeMs"),
  )
}

private fun JsonObject.activity(): LaneActivity {
  val lanes = this["lanes"] as? JsonArray
  val dynamic = obj("dynamic")

  fun total(key: String): Long? {
    var sum = if (dynamic == null) 0L else dynamic.count(key) ?: return null
    for (lane in lanes ?: return null) sum += (lane as? JsonObject)?.count(key) ?: return null
    return sum
  }
  val busy =
    lanes.orEmpty().filterIsInstance<JsonObject>().filter {
      (it.count("activeCount") ?: 0) > 0 || (it.count("queuedCount") ?: 0) > 0
    }
  return LaneActivity(total("activeCount"), total("queuedCount"), busy.mapNotNull { it.field("lane") }, count("workerCount"))
}

internal fun GatewayRequestRejected.gap(): OpsGap {
  val reason = gatewayError.message.lowercase()
  return when {
    gatewayError.code == "FORBIDDEN" || "scope" in reason || "permission" in reason || "forbidden" in reason -> OpsGap.Permission
    "unknown method" in reason || "unsupported" in reason || "method not found" in reason -> OpsGap.Unsupported
    else -> OpsGap.Failed
  }
}

internal suspend fun OpsConnection.sampleBusyness(
  previous: BusynessSample,
  nanos: () -> Long = System::nanoTime,
): BusynessSample =
  coroutineScope {
    data class Read(
      val value: JsonObject? = null,
      val gap: OpsGap? = null,
      val ms: Long? = null,
    )

    suspend fun readMetric(
      method: String,
      params: String = "{}",
    ): Read {
      if (!read) return Read(gap = OpsGap.Permission)
      if (!supports(method)) return Read(gap = OpsGap.Unsupported)
      return try {
        val start = nanos()
        val value = request(method, params)
        Read(value, ms = (nanos() - start) / 1_000_000)
      } catch (e: GatewayRequestRejected) {
        Read(gap = e.gap())
      } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        Read(gap = OpsGap.Failed)
      }
    }
    val info = async { readMetric("system.info") }
    val lanes = async { readMetric("diagnostics.lanes") }
    val active = async { readMetric("sessions.list", """{"activeOnly":true,"rowMode":"compact","limit":1}""") }
    val results = listOf(info.await(), lanes.await(), active.await())
    val (system, work, sessions) = results
    val gaps = results.mapNotNull { it.gap }.toSet()
    val ping = results.firstNotNullOfOrNull { it.ms }
    if (ping == null && gaps == setOf(OpsGap.Failed)) {
      previous.copy(gaps = gaps, roundTripMs = null)
    } else {
      BusynessSample(
        vitals = system.value?.vitals(),
        activity = work.value?.activity(),
        sessions = sessions.value?.count("totalCount"),
        roundTripMs = ping,
        refreshedAt = ping?.let { System.currentTimeMillis() },
        gaps = gaps,
      )
    }
  }

internal suspend fun OpsConnection.pollBusyness(
  lifecycle: Lifecycle,
  refresh: ReceiveChannel<Unit>,
  publish: (BusynessSample) -> Unit,
) {
  var sample = BusynessSample()
  lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
    while (isActive && current) {
      sample = sampleBusyness(sample)
      if (!current || !isActive) break
      publish(sample)
      if (OpsGap.Failed !in sample.gaps && sample.refreshedAt == null) break
      withTimeoutOrNull(5_000) { refresh.receive() }
    }
  }
}
