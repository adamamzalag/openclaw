package ai.openclaw.app.ui

import ai.openclaw.app.GatewayConnectionDisplay
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.gateway.GatewayRegistryEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetHandle
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.accentInkOn
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.hairlineOn
import ai.openclaw.app.ui.design.rememberClawSheetController
import ai.openclaw.app.ui.design.rowBackground
import ai.openclaw.app.ui.design.selection
import ai.openclaw.app.ui.design.selectionMarkerOn
import ai.openclaw.app.ui.design.sessionColorStripe
import ai.openclaw.app.ui.design.sheetScrim
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun SidebarGatewayControl(
  viewModel: MainViewModel,
  connection: GatewayConnectionDisplay,
  palette: SidebarPalette,
  openSettings: () -> Unit,
) {
  val entries by viewModel.pairedGateways.collectAsState()
  val handoff by viewModel.gatewayConnectionHandoff.collectAsState()
  val focused = entries.firstOrNull { it.stableId == handoff.focusedStableId }
  // A native window opening never survives replacement of its Activity or sidebar host.
  val sheet = rememberClawSheetController()
  LaunchedEffect(entries.size) { if (entries.size <= 1) sheet.close() }
  val label = if (entries.isEmpty()) nativeString("Add Gateway") else focused?.displayName ?: nativeString("Gateways")
  SidebarDockButton(
    icon = ClawIcons.Gateway,
    description = if (entries.isEmpty()) label else listOf(nativeString("Gateway"), label, savedGatewayCount(entries.size)).joinToString(", "),
    modifier = Modifier.testTag("sidebar-gateway-control").semantics { stateDescription = gatewayStatusLabel(connection) },
    dot = if (connection.isConnected) ClawTheme.colors.success else palette.muted,
    onClick = {
      if (entries.isEmpty()) {
        viewModel.openGatewayAddition()
      } else if (entries.size == 1) {
        openSettings()
      } else {
        sheet.open()
      }
    },
  )
  sheet.opening?.let { geometry ->
    key(geometry) {
      GatewayPickerSheet(
        geometry = geometry,
        entries = entries,
        focusedStableId = handoff.focusedStableId,
        connection = connection,
        selectionEnabled = !handoff.pending,
        onDismiss = { sheet.retire(geometry) },
        onSelect = { stableId ->
          if (geometry.refresh()) {
            sheet.close()
            viewModel.switchGatewayFromSidebar(stableId)
          }
        },
        onAdd = { if (geometry.refresh()) viewModel.openGatewayAddition() },
        openSettings = {
          if (geometry.refresh()) {
            sheet.close()
            openSettings()
          }
        },
      )
    }
  }
}

private fun savedGatewayCount(count: Int): String = if (count == 1) nativeString("1 gateway") else nativeString("\$count gateways", count)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GatewayPickerSheet(
  geometry: FoldAwareSheetState,
  entries: List<GatewayRegistryEntry>,
  focusedStableId: String?,
  connection: GatewayConnectionDisplay,
  selectionEnabled: Boolean,
  onDismiss: () -> Unit,
  onSelect: (String) -> Unit,
  onAdd: () -> Unit,
  openSettings: () -> Unit,
) {
  var query by rememberSaveable { mutableStateOf("") }
  val showSearch = entries.size > 4
  val filter = if (showSearch) query.trim() else ""
  val visible = entries.filter { it.displayName.contains(filter, ignoreCase = true) || it.address.contains(filter, ignoreCase = true) }
  val density = LocalDensity.current
  val colors = ClawTheme.colors
  // Match the other sheets exactly, including themes whose raised colour equals Material surface.
  // Surface also adds inherited tonal elevation, so zero elevation alone is insufficient.
  CompositionLocalProvider(LocalTonalElevationEnabled provides false) {
    ModalBottomSheet(
      modifier = Modifier.foldAwareSheet(geometry),
      onDismissRequest = onDismiss,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
      sheetGesturesEnabled = false,
      shape = RoundedCornerShape(topStart = ClawTheme.radii.sheetV3, topEnd = ClawTheme.radii.sheetV3),
      containerColor = colors.surfaceRaised,
      tonalElevation = 0.dp,
      contentColor = colors.text,
      scrimColor = colors.sheetScrim,
      contentWindowInsets = { WindowInsets.safeDrawing },
      dragHandle = {
        ClawSheetHandle(
          Modifier.semantics {
            dismiss {
              onDismiss()
              true
            }
          },
        )
      },
    ) {
      CompositionLocalProvider(LocalDensity provides density) {
        // Keep one bounded viewport as search and registry updates change the rows.
        // Resizing the content under the native fold host can leave its previous sheet offset.
        BoxWithConstraints(
          Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .fillMaxHeight()
            .testTag("gateway-picker-sheet"),
        ) {
          // The search field stays in the same lazy item when the keyboard changes pane height.
          // Only management moves into the list in a short pane so results retain a viewport.
          val scrollControls = maxHeight < 320.dp * density.fontScale
          val manage: @Composable () -> Unit = {
            Column {
              HorizontalDivider(color = colors.hairlineOn(colors.surfaceRaised), thickness = 1.dp, modifier = Modifier.padding(top = 8.dp))
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = openSettings)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                ClawIcon(ClawIcons.Settings, contentDescription = null, tint = colors.textMuted)
                Text(nativeString("Manage Gateways"), style = ClawTheme.type.row)
              }
            }
          }
          Column(Modifier.fillMaxHeight()) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("gateway-picker-list")) {
              item(key = "header") {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(Modifier.weight(1f)) {
                    Text(nativeString("Gateways"), style = ClawTheme.type.title)
                    Text(savedGatewayCount(entries.size), style = ClawTheme.type.rowCaption, color = colors.captionColor)
                  }
                  TextButton(onClick = onAdd, colors = ButtonDefaults.textButtonColors(contentColor = colors.text)) {
                    ClawIcon(ClawIcons.Plus, contentDescription = null)
                    Text(nativeString("Add Gateway"), modifier = Modifier.padding(start = 4.dp))
                  }
                }
                if (showSearch) {
                  OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(nativeString("Search gateways")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("gateway-picker-search"),
                  )
                }
              }
              if (visible.isEmpty()) {
                item {
                  Text(nativeString("No matching gateways"), color = colors.captionColor, modifier = Modifier.padding(20.dp))
                }
              }
              items(visible, key = GatewayRegistryEntry::stableId) { entry ->
                val selected = entry.stableId == focusedStableId
                val background = colors.rowBackground(colors.surfaceRaised, selected)
                val marker = colors.selectionMarkerOn(background)
                val caption = colors.captionColorOn(background)
                Row(
                  modifier =
                    Modifier
                      .padding(horizontal = 12.dp, vertical = 2.dp)
                      .fillMaxWidth()
                      .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
                      .background(if (selected) colors.selection else Color.Transparent)
                      .sessionColorStripe(marker.takeIf { selected })
                      .selectable(selected = selected, enabled = selectionEnabled, role = Role.RadioButton) { onSelect(entry.stableId) }
                      .semantics { if (selected) stateDescription = gatewayStatusLabel(connection) }
                      .heightIn(min = 64.dp)
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  ClawIcon(ClawIcons.Gateway, contentDescription = null, tint = if (selected) colors.accentInkOn(background) else colors.textMuted)
                  Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(entry.displayName, style = ClawTheme.type.row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.address, style = ClawTheme.type.rowCaption, color = caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (selected) {
                      GatewayStatus(connection, caption)
                    }
                  }
                  if (selected) ClawIcon(ClawIcons.Check, contentDescription = null, tint = marker)
                }
              }
              if (scrollControls) item(key = "manage") { manage() }
            }
            if (!scrollControls) manage()
          }
        }
      }
    }
  }
}

@Composable
private fun GatewayStatus(
  connection: GatewayConnectionDisplay,
  caption: Color,
) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(
      Modifier
        .size(6.dp)
        .clip(CircleShape)
        .background(if (connection.isConnected) ClawTheme.colors.success else caption)
        .clearAndSetSemantics {},
    )
    Text(
      gatewayStatusLabel(connection),
      modifier = Modifier.weight(1f, fill = false),
      style = ClawTheme.type.rowCaption,
      color = caption,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
