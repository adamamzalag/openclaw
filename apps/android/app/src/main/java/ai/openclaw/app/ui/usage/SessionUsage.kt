package ai.openclaw.app.ui.usage

import ai.openclaw.app.i18n.nativeString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

internal enum class UsagePeriod(
  val days: Long,
) {
  Day(1),
  Week(7),
  Month(30),
  Quarter(90),
  Year(365),
  All(0),
  ;

  fun params(
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
    agentId: String? = null,
  ): JsonObject =
    buildJsonObject {
      if (this@UsagePeriod == All) {
        // Only this preset includes undated records. Explicit dates override the preset.
        put("range", "all")
      } else {
        put("startDate", today.minusDays(days - 1).toString())
        put("endDate", today.toString())
      }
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

internal data class UsageMix(
  val input: Long,
  val output: Long,
  val cacheRead: Long,
  val cacheWrite: Long,
)

internal data class UsageDay(
  val date: LocalDate,
  val tokens: Long,
  val cost: Double?,
  val provider: String? = null,
  val modelRef: String? = null,
)

internal data class UsageAttribution(
  val label: String,
  val tokens: Long,
  val cost: Double?,
  val mix: UsageMix? = null,
  val missingPrices: Boolean = false,
)

internal data class SessionUsage(
  val mix: UsageMix?,
  val totalTokens: Long,
  val cost: Double?,
  val missingPrices: Boolean,
  val sessions: Long?,
  val models: List<UsageAttribution>,
  val providers: List<UsageAttribution>,
  val warning: String?,
  val agents: List<String>,
  val daily: List<UsageDay>,
  val modelDaily: List<UsageDay>,
) {
  val input get() = mix?.input
  val output get() = mix?.output
  val cached get() = mix?.let { it.cacheRead + it.cacheWrite }

  val hasUsage: Boolean get() = totalTokens > 0 || (cost ?: 0.0) > 0
}

private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.recordedCost(): Double? =
  (get("totalCost") as? JsonPrimitive)?.doubleOrNull?.takeIf {
    it.isFinite() && (it > 0 || (it == 0.0 && number("missingCostEntries") == 0L))
  }

private fun JsonObject.mix(): UsageMix? {
  return UsageMix(
    number("input") ?: return null,
    number("output") ?: return null,
    number("cacheRead") ?: return null,
    number("cacheWrite") ?: return null,
  )
}

private fun JsonObject.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun JsonObject.modelRef() = listOfNotNull(string("provider"), string("model")).joinToString("/").ifBlank { nativeString("Unknown") }

private fun JsonObject.days(key: String): List<UsageDay> =
  rows(key)
    .mapNotNull { day ->
      val date = day.string("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
      if (key == "costDaily") {
        UsageDay(date, day.number("totalTokens") ?: return@mapNotNull null, day.recordedCost())
      } else {
        val cost = (day["cost"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }
        UsageDay(date, day.number("tokens") ?: return@mapNotNull null, cost, day.string("provider"), day.modelRef())
      }
    }.sortedBy { it.date }

private fun JsonObject.attributions(key: String): List<UsageAttribution> =
  (get(key) as? JsonArray)
    .orEmpty()
    .mapNotNull { value ->
      val row = value as? JsonObject ?: return@mapNotNull null
      val totals = row["totals"] as? JsonObject ?: return@mapNotNull null
      UsageAttribution(
        row.modelRef(),
        totals.number("totalTokens") ?: return@mapNotNull null,
        totals.recordedCost(),
        totals.mix(),
        (totals.number("missingCostEntries") ?: 0) > 0,
      )
    }.sortedWith(compareByDescending<UsageAttribution> { it.cost ?: 0.0 }.thenByDescending { it.tokens }.thenBy { it.label })

internal fun parseSessionUsage(root: JsonObject): SessionUsage {
  val totals = requireNotNull(root["totals"] as? JsonObject)
  val aggregates = requireNotNull(root["aggregates"] as? JsonObject)
  val overview = root["overview"] as? JsonObject
  val count = overview?.number("selectedSessionCount") ?: aggregates.number("sessionCount")
  val cache = root["cacheStatus"] as? JsonObject
  val status = cache?.string("status")
  val partial = root["partial"] as? JsonObject ?: cache?.get("partial") as? JsonObject
  val warnings = (overview?.get("queryWarnings") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
  // The overview limit pages session rows, not aggregate totals.
  val incomplete =
    partial != null || (status != null && status != "fresh") ||
      (overview?.get("selectedUsageComplete") as? JsonPrimitive)?.booleanOrNull == false ||
      (cache?.number("pendingFiles") ?: 0) > 0 || (cache?.number("staleFiles") ?: 0) > 0
  val warning =
    (listOfNotNull(partial?.string("message")) + warnings).distinct().joinToString("\n").ifBlank {
      if (incomplete) nativeString("Usage data may be incomplete.") else null
    }
  val filters = overview?.get("filterOptions") as? JsonObject
  val agents =
    (
      aggregates.rows("byAgent").mapNotNull { it.string("agentId") } +
        root.rows("sessions").mapNotNull { it.string("agentId") } +
        (filters?.get("agent") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    ).filter(String::isNotBlank)
      .distinct()
      .sorted()
  return SessionUsage(
    mix = requireNotNull(totals.mix()),
    totalTokens = requireNotNull(totals.number("totalTokens")),
    cost = totals.recordedCost(),
    missingPrices = (totals.number("missingCostEntries") ?: 0) > 0,
    sessions = count ?: if ((root["sessions"] as? JsonArray)?.isEmpty() == true) 0L else null,
    models = aggregates.attributions("byModel"),
    providers = aggregates.attributions("byProvider"),
    warning = warning,
    agents = agents,
    daily = aggregates.days("costDaily").ifEmpty { aggregates.days("daily") },
    modelDaily = aggregates.days("modelDaily"),
  )
}

/** Filter billed usage, not sessions that may have used several models. */
internal fun SessionUsage.filtered(
  provider: String?,
  modelRef: String?,
): SessionUsage {
  val row =
    when {
      modelRef != null -> models.firstOrNull { it.label == modelRef }
      provider != null -> providers.firstOrNull { it.label == provider }
      else -> null
    } ?: return this
  val days =
    modelDaily
      .filter { if (modelRef != null) it.modelRef == modelRef else it.provider == provider }
      .groupBy { it.date }
      .map { (date, rows) ->
        val cost = if (rows.any { it.cost == null }) null else rows.sumOf { requireNotNull(it.cost) }
        UsageDay(date, rows.sumOf { it.tokens }, cost?.takeUnless { it == 0.0 && row.missingPrices })
      }
  return copy(
    mix = row.mix,
    totalTokens = row.tokens,
    cost = row.cost,
    missingPrices = row.missingPrices,
    sessions = null,
    models = if (modelRef != null) emptyList() else models.filter { it.label.startsWith("$provider/") },
    providers = emptyList(),
    daily = days,
  )
}
