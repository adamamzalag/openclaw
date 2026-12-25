package ai.openclaw.app.ui.automations

import ai.openclaw.app.GatewayAgentSummary
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedSelectionRow
import ai.openclaw.app.ui.design.ClawGroupedSwitchRow
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun CronAddSheet(
  controller: ClawSheetController,
  agents: List<GatewayAgentSummary>,
  defaultAgentId: String?,
  onCreate: suspend (JsonObject) -> Unit,
  onCreated: () -> Unit,
) {
  ClawSheetContainer(
    controller = controller,
    title = nativeString("New automation"),
    subtitle = nativeString("Runs in a separate session without sending an announcement."),
    doneLabel = nativeString("Cancel"),
  ) {
    CronAddForm(agents, defaultAgentId, ZoneId.systemDefault().id, onCreate) {
      controller.close()
      onCreated()
    }
  }
}

@Composable
internal fun CronAddForm(
  agents: List<GatewayAgentSummary>,
  defaultAgentId: String?,
  zone: String,
  onCreate: suspend (JsonObject) -> Unit,
  onCreated: () -> Unit,
) {
  var form by remember { mutableStateOf(CronAddDraft()) }
  var error by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val agentId = form.agentId ?: defaultAgentId?.takeIf { id -> agents.any { it.id == id } } ?: agents.firstOrNull()?.id

  fun edit(next: CronAddDraft) {
    if (busy) return
    error = null
    form = next
  }

  Column(
    modifier = Modifier.padding(horizontal = ClawTheme.spacing.sm).imePadding(),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    ClawTextField(
      value = form.name,
      onValueChange = { edit(form.copy(name = it)) },
      placeholder = nativeString("e.g. Morning briefing"),
      label = nativeString("Name"),
      maxLines = 1,
      enabled = !busy,
    )
    ClawTextField(
      value = form.prompt,
      onValueChange = { edit(form.copy(prompt = it)) },
      placeholder = nativeString("What should the agent do?"),
      label = nativeString("Instruction"),
      minLines = 3,
      maxLines = 8,
      enabled = !busy,
    )
    CronScheduleFields(form, zone, !busy, ::edit)
    if (agents.size > 1) {
      ClawGroupedCard(header = nativeString("Agent")) {
        agents.forEach { agent ->
          ClawGroupedSelectionRow(
            title = agent.name?.takeIf { it.isNotBlank() } ?: agent.id,
            subtitle = agent.id.takeUnless { agent.name.isNullOrBlank() || agent.name == it },
            selected = agent.id == agentId,
            enabled = !busy,
            onClick = { edit(form.copy(agentId = agent.id)) },
          )
        }
      }
    }
    ClawGroupedCard {
      ClawGroupedSwitchRow(
        title = nativeString("Enabled"),
        checked = form.enabled,
        onCheckedChange = { edit(form.copy(enabled = it)) },
        enabled = !busy,
      )
    }
    error?.let { Text(it, style = ClawTheme.type.body, color = ClawTheme.colors.danger) }
    ClawPrimaryButton(
      text = nativeString("Create automation"),
      modifier = Modifier.fillMaxWidth(),
      enabled = !busy,
      loading = busy,
      onClick = {
        if (busy) return@ClawPrimaryButton
        val draft = form.copy(agentId = agentId)
        error = draft.error()
        if (agentId != null && agents.none { it.id == agentId }) error = nativeString("Choose an available agent.")
        if (error != null) return@ClawPrimaryButton
        busy = true
        scope.launch {
          try {
            onCreate(draft.params(zone))
            onCreated()
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            error = failure.message?.takeIf { it.isNotBlank() } ?: nativeString("Could not create automation.")
          } finally {
            busy = false
          }
        }
      },
    )
  }
}

@Composable
private fun CronScheduleFields(
  form: CronAddDraft,
  zone: String,
  enabled: Boolean,
  edit: (CronAddDraft) -> Unit,
) {
  ClawGroupedCard(header = nativeString("Schedule")) {
    Column(
      modifier = Modifier.padding(ClawTheme.spacing.xs),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    ) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs), verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs)) {
        CronPreset.entries.forEach { preset ->
          ClawPill(text = preset.label(), selected = form.preset == preset, onClick = { edit(form.copy(preset = preset)) })
        }
      }
      when (form.preset) {
        CronPreset.Minutes, CronPreset.Hours -> {
          val label = if (form.preset == CronPreset.Minutes) nativeString("Every N minutes") else nativeString("Every N hours")
          ClawTextField(
            value = form.interval,
            onValueChange = { edit(form.copy(interval = it)) },
            placeholder = label,
            label = label,
            maxLines = 1,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          )
        }

        CronPreset.Daily, CronPreset.Weekly -> {
          if (form.preset == CronPreset.Weekly) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs), verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs)) {
              DayOfWeek.entries.forEach { day ->
                val selected = day in form.weekdays
                ClawPill(
                  text = day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                  selected = selected,
                  onClick = { edit(form.copy(weekdays = if (selected) form.weekdays - day else form.weekdays + day)) },
                )
              }
            }
          }
          ClawTextField(
            value = form.time,
            onValueChange = { edit(form.copy(time = it)) },
            placeholder = nativeString("HH:MM"),
            label = nativeString("Time (HH:MM)"),
            maxLines = 1,
            enabled = enabled,
          )
        }

        CronPreset.Custom -> {
          ClawTextField(
            value = form.expression,
            onValueChange = { edit(form.copy(expression = it)) },
            placeholder = nativeString("Example: 0 8 * * 1-5"),
            label = nativeString("Cron expression"),
            maxLines = 1,
            enabled = enabled,
          )
        }
      }
      Text(form.preview(zone), color = ClawTheme.colors.textMuted, style = ClawTheme.type.caption.tabularNumerals())
    }
  }
}
