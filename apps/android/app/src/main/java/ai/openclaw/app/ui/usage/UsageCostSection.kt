package ai.openclaw.app.ui.usage

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.providerDisplayName
import ai.openclaw.app.ui.SettingsMessagePanel
import ai.openclaw.app.ui.chat.chatModelDisplayName
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun UsageCostSection(
  revision: Long,
  refresh: Int,
  load: suspend (JsonObject) -> JsonObject?,
) {
  var period by rememberSaveable { mutableStateOf(UsagePeriod.Month) }
  val query = remember(revision, period, refresh) { period.params() }
  var report by remember(revision, query) { mutableStateOf<SessionUsage?>(null) }
  var notice by remember(revision, query) { mutableStateOf<String?>(null) }
  LaunchedEffect(revision, period, refresh) {
    notice = null
    try {
      val result = load(query)?.let(::parseSessionUsage)
      if (result == null) {
        report = null
        notice = nativeString("This gateway does not support session usage.")
      } else {
        report = result
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      notice = nativeString("Could not load usage. Refresh to try again.")
    }
  }

  Row(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    UsagePeriod.entries.forEach { option ->
      ClawPill(text = option.label, selected = option == period, onClick = { period = option })
    }
  }
  val range =
    if (period == UsagePeriod.Day) {
      nativeString("Today since midnight")
    } else {
      "${query.getValue("startDate").jsonPrimitive.content} – ${query.getValue("endDate").jsonPrimitive.content}"
    }
  val zone = query.getValue("timeZone").jsonPrimitive.content
  Text(nativeString("\$range · \$zone", range, zone), style = ClawTheme.type.caption.tabularNumerals(), color = ClawTheme.colors.textMuted)
  notice?.let { SettingsMessagePanel(text = it) }
  val usage = report
  when {
    usage == null -> if (notice == null) SettingsMessagePanel(text = nativeString("Loading usage…"))
    usage.warning != null && !usage.hasUsage -> SettingsMessagePanel(text = usage.warning, color = ClawTheme.colors.warning)
    !usage.hasUsage && usage.sessions == 0L -> SettingsMessagePanel(text = nativeString("No usage in this date range."))
    else -> UsageReportCards(usage)
  }
}

private fun formatCost(cost: Double?): String =
  when {
    cost == null -> "—"
    cost > 0 && cost < 0.01 -> "<$0.01"
    else -> NumberFormat.getCurrencyInstance(Locale.US).format(cost)
  }

internal data class UsageModelName(
  val title: String,
  /** The title alone does not say which provider billed the model. */
  val provider: String?,
)

/** Friendly names by model reference. Models that would read the same show their path, or the full reference if that is shared too. */
internal fun usageModelNames(refs: List<String>): Map<String, UsageModelName> {
  fun path(ref: String): String = ref.substringAfter('/').ifBlank { ref }

  var names =
    refs.distinct().associateWith { ref ->
      UsageModelName(
        title = chatModelDisplayName(ref, catalogName = null).ifBlank { path(ref) },
        provider = ref.substringBefore('/', missingDelimiterValue = "").takeIf(String::isNotBlank)?.let(::providerDisplayName),
      )
    }

  fun shared(): Set<UsageModelName> =
    names.values
      .groupingBy { it }
      .eachCount()
      .filterValues { it > 1 }
      .keys

  var clashes = shared()
  names = names.mapValues { (ref, name) -> if (name in clashes) name.copy(title = path(ref)) else name }
  clashes = shared()
  // References are distinct, so this ends once every remaining clash shows its own.
  while (clashes.isNotEmpty()) {
    names = names.mapValues { (ref, name) -> if (name in clashes) name.copy(title = ref) else name }
    clashes = shared()
  }
  return names
}

@Composable
private fun UsageReportCards(usage: SessionUsage) {
  val numbers = NumberFormat.getIntegerInstance()
  usage.warning?.let { SettingsMessagePanel(text = it, color = ClawTheme.colors.warning) }
  ClawGroupedCard(header = nativeString("Usage & Cost")) {
    UsageMetric(nativeString("Total cost"), formatCost(usage.cost))
    UsageMetric(nativeString("Input tokens"), numbers.format(usage.input))
    UsageMetric(nativeString("Output tokens"), numbers.format(usage.output))
    UsageMetric(nativeString("Cached tokens"), numbers.format(usage.cached))
    UsageMetric(nativeString("Sessions"), usage.sessions?.let { numbers.format(it) } ?: "—")
  }
  if (usage.missingPrices || usage.cost == null) {
    Text(nativeString("Cost excludes usage without pricing."), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
  }
  val modelNames = remember(usage.models) { usageModelNames(usage.models.map(UsageAttribution::label)) }
  UsageBreakdown(
    header = nativeString("By Model"),
    rows = usage.models,
    title = { modelNames.getValue(it).title },
    subtitle = { modelNames.getValue(it).provider },
  )
  UsageBreakdown(nativeString("By Provider"), usage.providers)
}

@Composable
private fun UsageMetric(
  label: String,
  value: String,
  subtitle: String? = null,
) {
  ClawGroupedRow(title = label, subtitle = subtitle, trailing = { Text(value, style = ClawTheme.type.body.tabularNumerals(), color = ClawTheme.colors.text) })
}

@Composable
private fun UsageBreakdown(
  header: String,
  rows: List<UsageAttribution>,
  title: (String) -> String = { it },
  subtitle: (String) -> String? = { null },
) {
  if (rows.isEmpty()) return
  val numbers = NumberFormat.getIntegerInstance()
  ClawGroupedCard(header = header) {
    rows.forEach { row ->
      val tokens = numbers.format(row.tokens)
      UsageMetric(title(row.label), nativeString("\$tokens tokens · \$cost", tokens, formatCost(row.cost)), subtitle(row.label))
    }
  }
}
