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
import androidx.compose.foundation.layout.FlowRow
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
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

private data class UsageSnapshot(
  val report: SessionUsage,
  val fetchedAt: Date,
)

private enum class UsageFailure {
  Unsupported,
  Permission,
  Temporary,
}

@Composable
internal fun UsageCostSection(
  revision: Long,
  refresh: Int,
  currentAgentId: String?,
  load: suspend (JsonObject) -> JsonObject?,
) {
  var period by rememberSaveable { mutableStateOf(UsagePeriod.Month) }
  var allAgents by rememberSaveable { mutableStateOf(true) }
  val agentId = currentAgentId.takeUnless { allAgents }
  val query = remember(revision, period, agentId, refresh) { period.params(agentId = agentId) }
  var snapshot by remember(revision, query) { mutableStateOf<UsageSnapshot?>(null) }
  var failure by remember(revision, query) { mutableStateOf<UsageFailure?>(null) }
  LaunchedEffect(revision, query, refresh) {
    if (snapshot == null) failure = null
    try {
      snapshot = load(query)?.let { UsageSnapshot(parseSessionUsage(it), Date()) }
      failure = if (snapshot == null) UsageFailure.Unsupported else null
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: SecurityException) {
      snapshot = null
      failure = UsageFailure.Permission
    } catch (_: Exception) {
      failure = UsageFailure.Temporary
    }
  }

  FlowRow(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    UsagePeriod.entries.forEach { option ->
      val label =
        when (option) {
          UsagePeriod.Day -> nativeString("Today")
          UsagePeriod.Week -> nativeString("7d")
          UsagePeriod.Month -> nativeString("30d")
        }
      ClawPill(text = label, selected = option == period, onClick = { period = option })
    }
  }
  FlowRow(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    ClawPill(text = nativeString("All agents"), selected = agentId == null, onClick = { allAgents = true })
    if (currentAgentId != null) {
      ClawPill(text = nativeString("Current agent"), selected = agentId != null, onClick = { allAgents = false })
    }
  }
  val range =
    if (period == UsagePeriod.Day) {
      nativeString("Today since midnight")
    } else {
      "${query.getValue("startDate").jsonPrimitive.content} – ${query.getValue("endDate").jsonPrimitive.content}"
    }
  val zone = query.getValue("timeZone").jsonPrimitive.content
  Text(
    if (agentId == null) nativeString("\$range · \$zone", range, zone) else nativeString("\$agentId · \$range · \$zone", agentId, range, zone),
    style = ClawTheme.type.caption.tabularNumerals(),
    color = ClawTheme.colors.textMuted,
  )
  val result = snapshot
  when {
    failure == UsageFailure.Unsupported -> SettingsMessagePanel(text = nativeString("This gateway does not support session usage."))
    failure == UsageFailure.Permission -> SettingsMessagePanel(text = nativeString("You need permission to view session usage."))
    failure == UsageFailure.Temporary && result != null -> SettingsMessagePanel(text = nativeString("Session usage is stale. Refresh failed. Try again."), color = ClawTheme.colors.warning)
    failure == UsageFailure.Temporary -> SettingsMessagePanel(text = nativeString("Could not load usage. Refresh to try again."))
    result == null -> SettingsMessagePanel(text = nativeString("Loading usage…"))
  }
  if (result == null) return
  Text(
    nativeString("Session usage fetched \$time", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(result.fetchedAt)),
    style = ClawTheme.type.caption.tabularNumerals(),
    color = ClawTheme.colors.textMuted,
  )
  val usage = result.report
  when {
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
  UsageBreakdown(nativeString("By Provider"), usage.providers, title = ::providerDisplayName)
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
  title: (String) -> String,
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
