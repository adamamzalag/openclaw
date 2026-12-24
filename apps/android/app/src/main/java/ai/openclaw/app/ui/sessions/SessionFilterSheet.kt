package ai.openclaw.app.ui.sessions

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppModalBottomSheet
import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class SessionViewOptions(
  val status: SessionFilter = SessionFilter.Recent,
  val newest: Boolean = true,
  val folders: Boolean = true,
) {
  val modified get() = this != SessionViewOptions()

  fun encode() = listOf(status.name, newest, folders).joinToString(":")

  companion object {
    fun decode(raw: String?): SessionViewOptions {
      val parts = raw?.split(':') ?: return SessionViewOptions()
      return SessionViewOptions(
        status = SessionFilter.entries.firstOrNull { it.name == parts.first() } ?: SessionFilter.Recent,
        newest = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true,
        folders = parts.getOrNull(2)?.toBooleanStrictOrNull() ?: true,
      )
    }
  }
}

@Composable
internal fun SessionFilterButton(
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
  extraChoices: @Composable () -> Unit = {},
) {
  var open by remember { mutableStateOf(false) }
  Box {
    ClawPlainIconButton(
      icon = Icons.Default.FilterList,
      contentDescription = if (options.modified) nativeString("Filter and sort, filters applied") else nativeString("Filter and sort"),
      onClick = { open = true },
    )
    if (options.modified) {
      Box(
        Modifier
          .align(Alignment.TopEnd)
          .padding(ClawTheme.spacing.xxs)
          .size(8.dp)
          .background(ClawTheme.colors.accent, CircleShape),
      )
    }
  }
  if (open) SessionFilterSheet(options, onChange, extraChoices) { open = false }
}

@Composable
internal fun SessionSortSummary(
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
) {
  var open by remember { mutableStateOf(false) }
  val order = if (options.newest) nativeString("Newest first") else nativeString("Oldest first")
  TextButton(onClick = { open = true }) {
    Text(nativeString("Sort: \$sortOrder", order), style = ClawTheme.type.label)
  }
  if (open) SessionFilterSheet(options, onChange) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionFilterSheet(
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
  extraChoices: @Composable () -> Unit = {},
  dismiss: () -> Unit,
) {
  AppModalBottomSheet(
    onDismissRequest = dismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = RoundedCornerShape(topStart = ClawTheme.radii.sheet, topEnd = ClawTheme.radii.sheet),
    containerColor = ClawTheme.colors.surfaceRaised,
    contentColor = ClawTheme.colors.text,
  ) {
    HorizontalDivider(thickness = 1.dp, color = ClawTheme.colors.borderStrong)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = ClawTheme.spacing.sm).padding(bottom = ClawTheme.spacing.sm)) {
      Row(Modifier.heightIn(min = ClawTheme.spacing.touchTarget), verticalAlignment = Alignment.CenterVertically) {
        Text(nativeString("Filter and sort"), Modifier.weight(1f), style = ClawTheme.type.title)
        if (options.modified) {
          TextButton(onClick = { onChange(SessionViewOptions()) }) { Text(nativeString("Reset"), style = ClawTheme.type.label) }
        }
        TextButton(onClick = dismiss) { Text(nativeString("Done"), style = ClawTheme.type.label) }
      }
      Choices(
        nativeString("Status"),
        options.status,
        listOf(
          SessionFilter.Recent to nativeString("Active"),
          SessionFilter.Current to nativeString("Current"),
          SessionFilter.Snoozed to nativeString("Snoozed"),
          SessionFilter.Automations to nativeString("Automations"),
          SessionFilter.Archived to nativeString("Archived"),
        ),
      ) { onChange(options.copy(status = it)) }
      Choices(
        nativeString("Sort"),
        options.newest,
        listOf(
          true to nativeString("Last updated (newest)"),
          false to nativeString("Oldest first"),
        ),
      ) {
        onChange(options.copy(newest = it))
        dismiss()
      }
      Choices(
        nativeString("Group by"),
        options.folders,
        listOf(
          true to nativeString("Folders"),
          false to nativeString("None"),
        ),
      ) { onChange(options.copy(folders = it)) }
      extraChoices()
    }
  }
}

@Composable
internal fun <T> Choices(
  title: String,
  selected: T,
  choices: List<Pair<T, String>>,
  select: (T) -> Unit,
) {
  Column(Modifier.selectableGroup()) {
    Text(title, Modifier.padding(vertical = ClawTheme.spacing.xxs), style = ClawTheme.type.section, color = ClawTheme.colors.textMuted)
    choices.forEach { (value, label) ->
      Row(
        Modifier
          .fillMaxWidth()
          .heightIn(min = ClawTheme.spacing.touchTarget)
          .selectable(selected = selected == value, role = Role.RadioButton, onClick = { select(value) }),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(label, Modifier.weight(1f), style = ClawTheme.type.body)
        RadioButton(selected = selected == value, onClick = null)
      }
    }
  }
}
