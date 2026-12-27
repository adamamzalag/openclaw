package ai.openclaw.app.ui.ops

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SettingsDetailFrame
import ai.openclaw.app.ui.SettingsMessagePanel
import ai.openclaw.app.ui.SettingsMetric
import ai.openclaw.app.ui.SettingsMetricPanel
import ai.openclaw.app.ui.SettingsRoute
import ai.openclaw.app.ui.design.ClawFloatingIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun SystemBusynessScreen(
  viewModel: MainViewModel,
  onBack: () -> Unit,
) {
  val gatewayId by viewModel.activeGatewayStableId.collectAsState()
  val connection = rememberOpsConnection(viewModel, gatewayId)
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val refresh = remember(connection) { Channel<Unit>(Channel.CONFLATED) }
  var sample by remember(connection) { mutableStateOf(BusynessSample()) }
  var now by remember { mutableStateOf(System.currentTimeMillis()) }
  LaunchedEffect(lifecycle, connection) {
    connection?.pollBusyness(lifecycle, refresh) { sample = it }
  }
  LaunchedEffect(lifecycle, sample.refreshedAt) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      now = System.currentTimeMillis()
      val at = sample.refreshedAt ?: return@repeatOnLifecycle
      delay((at + 15_001 - now).coerceAtLeast(0))
      now = System.currentTimeMillis()
    }
  }
  val unavailable = nativeString("Not reported")
  val timestamp = sample.refreshedAt?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(it)) }
  val blocked = timestamp == null && sample.gaps.isNotEmpty() && OpsGap.Failed !in sample.gaps
  SettingsDetailFrame(
    route = SettingsRoute.Health,
    title = nativeString("System busyness"),
    subtitle =
      when {
        connection == null -> nativeString("Gateway offline")
        timestamp != null && sample.stale(now) -> nativeString("Stale · Last refreshed \$timestamp", timestamp)
        timestamp != null -> nativeString("Last refreshed \$timestamp", timestamp)
        sample.gaps.isNotEmpty() -> nativeString("No live data")
        else -> nativeString("Reading Gateway activity…")
      },
    onBack = onBack,
    trailingAction = {
      ClawFloatingIconButton(ClawIcons.Refresh, nativeString("Refresh"), onClick = { refresh.trySend(Unit) }, enabled = connection != null && !blocked)
    },
  ) {
    if (connection == null) {
      SettingsMessagePanel(nativeString("Connect to a Gateway to see live activity."))
      return@SettingsDetailFrame
    }
    for (gap in sample.gaps) SettingsMessagePanel(gap.description())
    val activity = sample.activity
    val vitals = sample.vitals
    Text(nativeString("Gateway activity"), style = ClawTheme.type.section, color = ClawTheme.colors.text)
    SettingsMetricPanel(
      listOf(
        SettingsMetric(nativeString("Running sessions"), sample.sessions?.toString() ?: unavailable),
        SettingsMetric(nativeString("Active lane tasks"), activity?.active?.toString() ?: unavailable),
        SettingsMetric(nativeString("Queued tasks"), activity?.queued?.toString() ?: unavailable),
        SettingsMetric(nativeString("Background workers"), activity?.workers?.toString() ?: unavailable),
      ),
    )
    if (!activity?.busy.isNullOrEmpty()) {
      SettingsMessagePanel(activity.busy.joinToString(", "), title = nativeString("Busy lanes"))
    }
    Text(nativeString("Gateway resources"), style = ClawTheme.type.section, color = ClawTheme.colors.text)
    val format = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }

    fun memory(bytes: Long) = nativeString("\$size MiB", format.format(bytes / 1048576.0))
    SettingsMetricPanel(
      listOf(
        SettingsMetric(nativeString("Process CPU"), vitals?.cores?.let { nativeString("\$count cores", format.format(it)) } ?: unavailable),
        SettingsMetric(nativeString("Process memory (RSS)"), vitals?.rss?.let(::memory) ?: unavailable),
        SettingsMetric(nativeString("Host CPU"), vitals?.hostCpu?.let { NumberFormat.getPercentInstance().format(it) } ?: unavailable),
        SettingsMetric(
          nativeString("Host memory"),
          if (vitals?.hostUsed != null && vitals.hostTotal != null) nativeString("\$used of \$total", memory(vitals.hostUsed), memory(vitals.hostTotal)) else unavailable,
        ),
        SettingsMetric(
          nativeString("Gateway uptime"),
          vitals?.uptimeMs?.let { nativeString("\$hours h \$minutes min \$seconds s", it / 3600000, it / 60000 % 60, it / 1000 % 60) } ?: unavailable,
        ),
        SettingsMetric(nativeString("Gateway version"), connection.version ?: unavailable),
      ),
    )
    Text(nativeString("Phone connection"), style = ClawTheme.type.section, color = ClawTheme.colors.text)
    SettingsMetricPanel(
      listOf(SettingsMetric(nativeString("RPC round trip"), sample.roundTripMs?.let { nativeString("\$ping ms", it) } ?: unavailable)),
    )
  }
}

private fun OpsGap.description(): String =
  when (this) {
    OpsGap.Permission -> nativeString("Some diagnostics require additional Gateway permissions.")
    OpsGap.Unsupported -> nativeString("This Gateway does not advertise all diagnostics.")
    OpsGap.Failed -> nativeString("Some readings failed. Refresh to try again.")
  }
