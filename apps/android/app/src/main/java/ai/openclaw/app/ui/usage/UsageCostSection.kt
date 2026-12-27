package ai.openclaw.app.ui.usage

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.providerDisplayName
import ai.openclaw.app.ui.SettingsMessagePanel
import ai.openclaw.app.ui.chat.chatModelDisplayName
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.DateFormat
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

private data class UsageSnapshot(
  val report: SessionUsage,
  val fetchedAt: Date,
  val query: JsonObject,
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
  knownAgents: List<String> = emptyList(),
  today: (ZoneId) -> LocalDate = { LocalDate.now(it) },
) {
  var period by rememberSaveable { mutableStateOf(UsagePeriod.Month) }
  var allAgents by rememberSaveable { mutableStateOf(true) }
  var picked by remember(revision) { mutableStateOf<String?>(null) }
  var discovered by remember(revision) { mutableStateOf(emptyList<String>()) }
  val agentId = picked ?: currentAgentId.takeUnless { allAgents }
  // Re-selecting Today after midnight must also read the current local date.
  var selection by remember { mutableIntStateOf(0) }
  val query =
    remember(revision, period, agentId, refresh, selection) {
      val zone = ZoneId.systemDefault()
      period.params(zone, today(zone), agentId)
    }
  var snapshot by remember(revision) { mutableStateOf<UsageSnapshot?>(null) }
  var loading by remember(revision, query, refresh) { mutableStateOf(true) }
  var failure by remember(revision, query) { mutableStateOf<UsageFailure?>(null) }
  LaunchedEffect(revision, query, refresh) {
    failure = null
    try {
      val response = load(query)
      ensureActive()
      snapshot = response?.let { UsageSnapshot(parseSessionUsage(it), Date(), query) }
      if (agentId == null) discovered = snapshot?.report?.agents.orEmpty()
      failure = if (snapshot == null) UsageFailure.Unsupported else null
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: SecurityException) {
      ensureActive()
      discovered = emptyList()
      snapshot = null
      failure = UsageFailure.Permission
    } catch (_: Exception) {
      ensureActive()
      if (snapshot?.query != query) snapshot = null
      failure = UsageFailure.Temporary
    } finally {
      if (isActive) loading = false
    }
  }

  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    UsagePeriod.entries.forEach { option ->
      val label =
        when (option) {
          UsagePeriod.Day -> nativeString("Today")
          UsagePeriod.Week -> nativeString("7d")
          UsagePeriod.Month -> nativeString("30d")
          UsagePeriod.Quarter -> nativeString("90d")
          UsagePeriod.Year -> nativeString("1y")
          UsagePeriod.All -> nativeString("All")
        }
      ClawPill(text = label, selected = option == period, onClick = {
        period = option
        selection++
      })
    }
  }
  Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    ClawPill(text = nativeString("All agents"), selected = agentId == null, onClick = {
      picked = null
      allAgents = true
      selection++
    })
    if (currentAgentId != null) {
      ClawPill(text = nativeString("Current agent"), selected = agentId == currentAgentId, onClick = {
        picked = null
        allAgents = false
        selection++
      })
    }
    if (failure != UsageFailure.Permission) {
      (knownAgents + discovered + snapshot?.report?.agents.orEmpty() + listOfNotNull(picked))
        .distinct()
        .filter { it.isNotBlank() && it != currentAgentId }
        .sorted()
        .forEach { id ->
          ClawPill(text = id, selected = id == agentId, onClick = {
            picked = id
            selection++
          })
        }
    }
  }
  val result = snapshot
  val shownQuery = result?.query ?: query
  val shownAgent = shownQuery["agentId"]?.jsonPrimitive?.content
  val range =
    when {
      "range" in shownQuery -> nativeString("Available history")
      shownQuery == query && period == UsagePeriod.Day -> nativeString("Today since midnight")
      else -> "${shownQuery.getValue("startDate").jsonPrimitive.content} – ${shownQuery.getValue("endDate").jsonPrimitive.content}"
    }
  val zone = shownQuery.getValue("timeZone").jsonPrimitive.content
  if (loading && result != null) {
    SettingsMessagePanel(text = nativeString("Loading usage… Showing the previous report."))
  }
  Text(
    if (shownAgent == null) nativeString("\$range · \$zone", range, zone) else nativeString("\$agentId · \$range · \$zone", shownAgent, range, zone),
    style = ClawTheme.type.caption.tabularNumerals(),
    color = ClawTheme.colors.textMuted,
  )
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
  if ("range" in shownQuery && usage.warning != null) {
    SettingsMessagePanel(text = nativeString("History may be incomplete. Totals cover reported usage only."), color = ClawTheme.colors.warning)
  }
  when {
    usage.warning != null && !usage.hasUsage -> SettingsMessagePanel(text = usage.warning, color = ClawTheme.colors.warning)
    !usage.hasUsage && usage.sessions == 0L -> SettingsMessagePanel(text = nativeString("No usage in this date range."))
    else -> UsageReportCards(usage)
  }
}

internal fun formatCost(cost: Double?): String =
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
private fun UsageReportCards(report: SessionUsage) {
  val numbers = NumberFormat.getIntegerInstance()
  report.warning?.let { SettingsMessagePanel(text = it, color = ClawTheme.colors.warning) }
  val modelNames = remember(report.models) { usageModelNames(report.models.map(UsageAttribution::label)) }
  val providerIds = report.providers.map { it.label }
  var provider by remember(providerIds) { mutableStateOf<String?>(null) }
  val modelIds = report.models.map { it.label }.filter { provider == null || it.startsWith("$provider/") }
  var model by remember(provider, modelIds) { mutableStateOf<String?>(null) }
  UsageFilterRow(providerIds, provider, nativeString("All providers"), { id ->
    nativeString("Provider: \$name", providerDisplayName(id))
  }) { provider = it }
  UsageFilterRow(modelIds, model, nativeString("All models"), { id ->
    val name = modelNames.getValue(id)
    nativeString("Model: \$name", listOfNotNull(name.title, name.provider).joinToString(" · "))
  }) { model = it }
  val usage = remember(report, provider, model) { report.filtered(provider, model) }
  ClawGroupedCard(header = nativeString("Usage & Cost")) {
    UsageMetric(nativeString("Total cost"), formatCost(usage.cost))
    UsageMetric(nativeString("Total tokens"), numbers.format(usage.totalTokens))
    if (model == null && provider == null) UsageMetric(nativeString("Sessions"), usage.sessions?.let { numbers.format(it) } ?: "—")
  }
  if (usage.missingPrices || usage.cost == null) {
    Text(nativeString("Cost excludes usage without pricing."), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
  }
  DailyUsageChart(usage)
  usage.mix?.let { mix ->
    ClawGroupedCard(header = nativeString("Token mix")) {
      UsageMetric(nativeString("Input tokens"), numbers.format(mix.input))
      UsageMetric(nativeString("Output tokens"), numbers.format(mix.output))
      UsageMetric(nativeString("Cached tokens"), numbers.format(mix.cacheRead + mix.cacheWrite))
      UsageMetric(nativeString("Cache read"), numbers.format(mix.cacheRead))
      UsageMetric(nativeString("Cache write"), numbers.format(mix.cacheWrite))
    }
  }
  UsageBreakdown(nativeString("By Provider"), usage.providers, title = ::providerDisplayName)
  UsageBreakdown(
    header = nativeString("By Model"),
    rows = usage.models,
    title = { modelNames.getValue(it).title },
    subtitle = { modelNames.getValue(it).provider },
  )
}

@Composable
private fun UsageFilterRow(
  ids: List<String>,
  selected: String?,
  all: String,
  label: (String) -> String,
  change: (String?) -> Unit,
) {
  if (ids.size < 2) return
  Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    ClawPill(all, selected = selected == null) { change(null) }
    ids.forEach { id -> ClawPill(label(id), selected = id == selected) { change(id) } }
  }
}

@Composable
private fun UsageMetric(
  label: String,
  value: String,
  subtitle: String? = null,
) {
  FlowRow(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(label, style = ClawTheme.type.label, color = ClawTheme.colors.text)
    subtitle?.let { Text(it, style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted) }
    Text(value, style = ClawTheme.type.body.tabularNumerals(), color = ClawTheme.colors.text)
  }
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
