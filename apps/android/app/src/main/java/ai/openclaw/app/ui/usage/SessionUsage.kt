package ai.openclaw.app.ui.usage

import ai.openclaw.app.R
import ai.openclaw.app.i18n.nativeString
import androidx.annotation.StringRes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

internal enum class UsagePeriod(
  val days: Long,
  @StringRes val label: Int,
) {
  Day(1, R.string.usage_today),
  Week(7, R.string.usage_week),
  Month(30, R.string.usage_month),
  ;

  fun params(
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
    agentId: String? = null,
  ): JsonObject =
    buildJsonObject {
      put("startDate", today.minusDays(days - 1).toString())
      put("endDate", today.toString())
      if (agentId == null) put("agentScope", "all") else put("agentId", agentId)
      put("mode", "specific")
      put("timeZone", zone.id)
      put("groupBy", "family")
      put("projection", "overview")
      put("limit", 50)
      put("includeContextWeight", false)
      put("sort", "tokens")
      put("sortDirection", "desc")
    }
}

internal data class UsageAttribution(
  val label: String,
  val tokens: Long,
  val cost: Double?,
)

internal data class SessionUsage(
  val input: Long,
  val output: Long,
  val cached: Long,
  val totalTokens: Long,
  val cost: Double?,
  val missingPrices: Boolean,
  val sessions: Long?,
  val models: List<UsageAttribution>,
  val providers: List<UsageAttribution>,
  val warning: String?,
) {
  val hasUsage: Boolean get() = totalTokens > 0 || (cost ?: 0.0) > 0
}

private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.recordedCost(): Double? =
  (get("totalCost") as? JsonPrimitive)?.doubleOrNull?.takeIf {
    it.isFinite() && (it > 0 || (it == 0.0 && number("missingCostEntries") == 0L))
  }

private fun JsonObject.attributions(key: String): List<UsageAttribution> =
  (get(key) as? JsonArray)
    .orEmpty()
    .mapNotNull { value ->
      val row = value as? JsonObject ?: return@mapNotNull null
      val totals = row["totals"] as? JsonObject ?: return@mapNotNull null
      val name = listOfNotNull(row.string("provider"), row.string("model")).joinToString("/")
      UsageAttribution(name.ifBlank { nativeString("Unknown") }, totals.number("totalTokens") ?: return@mapNotNull null, totals.recordedCost())
    }.sortedWith(compareByDescending<UsageAttribution> { it.cost ?: 0.0 }.thenByDescending { it.tokens }.thenBy { it.label })

internal fun parseSessionUsage(root: JsonObject): SessionUsage {
  val totals = requireNotNull(root["totals"] as? JsonObject)
  val aggregates = requireNotNull(root["aggregates"] as? JsonObject)
  val count = (root["overview"] as? JsonObject)?.number("selectedSessionCount") ?: aggregates.number("sessionCount")
  val status = (root["cacheStatus"] as? JsonObject)?.string("status")
  val partial = root["partial"] as? JsonObject
  val warning =
    partial?.string("message")
      ?: if (partial != null || (status != null && status != "fresh")) nativeString("Usage data may be incomplete.") else null
  return SessionUsage(
    input = requireNotNull(totals.number("input")),
    output = requireNotNull(totals.number("output")),
    cached = requireNotNull(totals.number("cacheRead")) + requireNotNull(totals.number("cacheWrite")),
    totalTokens = requireNotNull(totals.number("totalTokens")),
    cost = totals.recordedCost(),
    missingPrices = (totals.number("missingCostEntries") ?: 0) > 0,
    sessions = count ?: if ((root["sessions"] as? JsonArray)?.isEmpty() == true) 0L else null,
    models = aggregates.attributions("byModel"),
    providers = aggregates.attributions("byProvider"),
    warning = warning,
  )
}
