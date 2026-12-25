package ai.openclaw.app.ui.talk

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawGroupedSelectionRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawLoadingState
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.voice.TalkVoiceEffect
import ai.openclaw.app.voice.TalkVoiceState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

@Composable
internal fun talkVoiceValue(state: TalkVoiceState): String =
  when {
    state.saving -> nativeString("Switching…")
    else -> state.activeVoiceLabel ?: nativeString("Gateway default")
  }

@Composable
internal fun TalkVoicePickerSheet(
  controller: ClawSheetController,
  state: TalkVoiceState,
  onSelect: (String) -> Unit,
  onRefresh: () -> Unit,
) {
  ClawSheetContainer(controller = controller, title = nativeString("Talk voice"), doneLabel = nativeString("Done")) { sheet ->
    val captionColor = ClawTheme.colors.captionColorOn(ClawTheme.colors.sheetBackground)
    Column(
      Modifier.fillMaxWidth().padding(horizontal = ClawTheme.spacing.sm).testTag("talk-voice-picker"),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    ) {
      state.errorText?.let { error ->
        ClawGroupedCard {
          ClawGroupedRow(
            title = error,
            subtitle = nativeString("Tap to reload voices"),
            icon = ClawIcons.AlertCircle,
            needsAttention = true,
            enabled = !state.loading && !state.saving,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            onClick = { sheet.update(onRefresh) },
          )
        }
      }
      when {
        state.supported -> {
          Text(
            when (state.effect) {
              TalkVoiceEffect.CurrentCall -> nativeString("Changing the voice briefly reconnects this call.")
              TalkVoiceEffect.NextCall -> nativeString("Used the next time you start Talk.")
              TalkVoiceEffect.NextReply -> nativeString("Used for the next spoken reply in Talk.")
            },
            style = ClawTheme.type.rowCaption,
            color = captionColor,
          )
          ClawGroupedCard(modifier = Modifier.selectableGroup()) {
            state.voices.forEach { voice ->
              ClawGroupedSelectionRow(
                title = voice.label,
                subtitle = null,
                value = nativeString("Switching…").takeIf { state.savingVoiceId == voice.id },
                selected = voice.id == state.activeVoiceId,
                enabled = !state.saving,
                onClick = { if (voice.id != state.activeVoiceId) sheet.update { onSelect(voice.id) } },
              )
            }
          }
          Text(
            nativeString("Your choice stays on this phone until OpenClaw restarts or you disconnect. To change it for good, set the Talk voice on the Gateway."),
            style = ClawTheme.type.rowCaption,
            color = captionColor,
          )
        }

        state.loading -> {
          ClawLoadingState(nativeString("Loading voices…"))
        }

        else -> {
          Text(
            nativeString("This Gateway did not list any voices for its Talk provider. Talk uses the voice set on the Gateway."),
            style = ClawTheme.type.body,
            color = captionColor,
          )
        }
      }
    }
  }
}
