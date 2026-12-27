package ai.openclaw.app.ui.ops

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppConfirmationDialog
import ai.openclaw.app.ui.SettingsDetailFrame
import ai.openclaw.app.ui.SettingsMessagePanel
import ai.openclaw.app.ui.SettingsMetric
import ai.openclaw.app.ui.SettingsMetricPanel
import ai.openclaw.app.ui.SettingsRoute
import ai.openclaw.app.ui.design.ClawFloatingIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPrimaryButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun GatewayUpdatesScreen(
  viewModel: MainViewModel,
  onBack: () -> Unit,
) {
  val gatewayId by viewModel.activeGatewayStableId.collectAsState()
  val available by viewModel.gatewayUpdateAvailable.collectAsState()
  val connection = rememberOpsConnection(viewModel, gatewayId)
  val updates = remember(gatewayId) { GatewayUpdates(viewModel.updateWatch) }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val scope = rememberCoroutineScope()
  LaunchedEffect(connection, lifecycle) {
    updates.bind(gatewayId, connection)
    if (connection == null) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      updates.refresh()
    }
  }
  LaunchedEffect(connection, lifecycle, updates.running) {
    if (!updates.running || connection == null) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (updates.running && connection.current) {
        delay(2_500)
        updates.refresh()
      }
    }
  }
  LaunchedEffect(available, connection) {
    if (connection != null && (!connection.admin || !connection.supports("update.status"))) updates.refresh()
  }
  val offer = updates.offer.takeIf { connection != null }
  val target = offer?.targetLabel
  val missing = nativeString("Not reported")
  SettingsDetailFrame(
    route = SettingsRoute.About,
    title = nativeString("Gateway software updates"),
    subtitle = nativeString("Updates the connected Gateway, not this Android app."),
    onBack = onBack,
    trailingAction = {
      ClawFloatingIconButton(
        icon = ClawIcons.Refresh,
        contentDescription = nativeString("Refresh"),
        enabled = connection != null && !updates.loading,
        onClick = { scope.launch { updates.refresh(manual = true) } },
      )
    },
  ) {
    if (connection == null) {
      SettingsMessagePanel(updates.message.takeIf { updates.attempt != null } ?: nativeString("Gateway offline"))
      return@SettingsDetailFrame
    }
    SettingsMetricPanel(
      listOfNotNull(
        SettingsMetric(nativeString("Current version"), offer?.current ?: missing),
        SettingsMetric(nativeString("Channel"), offer?.channel ?: missing),
        offer?.branch?.let { SettingsMetric(nativeString("Branch"), it) },
        SettingsMetric(nativeString("Available target"), target ?: missing),
      ),
    )
    if (updates.loading || updates.running) LinearProgressIndicator(Modifier.fillMaxWidth())
    SettingsMessagePanel(
      title = if (target != null) nativeString("Update available") else nativeString("No update reported"),
      text = listOfNotNull(offer?.summary, updates.message).joinToString("\n").ifEmpty { nativeString("Refresh to check for new releases.") },
    )
    if (updates.retryVerification) {
      ClawPrimaryButton(
        text = nativeString("Retry"),
        onClick = { scope.launch { updates.refresh() } },
        enabled = !updates.loading,
        modifier = Modifier.fillMaxWidth(),
      )
    } else if (connection.admin && target != null && !updates.running && offer.managed != true && connection.supports("update.run")) {
      ClawPrimaryButton(
        text = nativeString("Review update"),
        onClick = updates::review,
        enabled = updates.canUpdate,
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
  val review = updates.confirmation
  if (review != null && connection != null) {
    AppConfirmationDialog(
      title = nativeString("Update Gateway software?"),
      confirmLabel = nativeString("Update Gateway"),
      onConfirm = { scope.launch { updates.confirm() } },
      confirmEnabled = updates.canUpdate,
      onDismiss = updates::dismiss,
    ) {
      Text(
        nativeString(
          "\$current → \$target\n\nThe Gateway will restart. Active work and connected clients may be interrupted.",
          review.current.orEmpty(),
          review.targetLabel.orEmpty(),
        ),
      )
    }
  }
}
