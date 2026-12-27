package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatThinkingLevelOption
import ai.openclaw.app.currentAppLanguage
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.accentInkOn
import ai.openclaw.app.ui.design.clawSwitchColors
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.selectionMarkerOn
import ai.openclaw.app.ui.design.sheetBackground
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class ChatFastModeControl {
  Toggle,
  ClearUnsupportedOverride,
  ClearUnknownOverride,
  Unsupported,
  Unknown,
  ReadOnly,
  Disconnected,
  GatewayUnavailable,
  Loading,
  Running,
  Updating,
  ;

  val clearsOverride: Boolean get() = this == ClearUnsupportedOverride || this == ClearUnknownOverride
  val enabled: Boolean get() = this == Toggle || clearsOverride

  val reason: String?
    get() =
      when (this) {
        Toggle -> null
        ClearUnsupportedOverride -> nativeString("Fast mode is unavailable here. You can remove the saved setting.")
        Unsupported -> nativeString("Not supported by this model or runtime.")
        ClearUnknownOverride, Unknown -> nativeString("The gateway hasn’t confirmed Fast mode support.")
        ReadOnly -> nativeString("You have read-only access.")
        Disconnected -> nativeString("Reconnect to the gateway to change Fast mode.")
        GatewayUnavailable -> nativeString("Waiting for the gateway to be ready.")
        Loading -> nativeString("Waiting for the chat to load.")
        Running -> nativeString("Wait for the current response to finish.")
        Updating -> nativeString("Updating chat settings…")
      }
}

internal fun chatFastModeControl(
  capability: Boolean?,
  hasOverride: Boolean,
  writeAuthorized: Boolean,
  connected: Boolean,
  gatewayAvailable: Boolean,
  loading: Boolean,
  sending: Boolean,
  activeRun: Boolean,
  streaming: Boolean,
  settingsMutationPending: Boolean,
): ChatFastModeControl =
  when {
    !connected -> ChatFastModeControl.Disconnected
    !writeAuthorized -> ChatFastModeControl.ReadOnly
    !gatewayAvailable -> ChatFastModeControl.GatewayUnavailable
    loading -> ChatFastModeControl.Loading
    settingsMutationPending -> ChatFastModeControl.Updating
    sending || activeRun || streaming -> ChatFastModeControl.Running
    capability == true -> ChatFastModeControl.Toggle
    hasOverride && capability == false -> ChatFastModeControl.ClearUnsupportedOverride
    hasOverride -> ChatFastModeControl.ClearUnknownOverride
    capability == false -> ChatFastModeControl.Unsupported
    else -> ChatFastModeControl.Unknown
  }

private val ChatEffortThumbSize = 28.dp

/** Quietest first: an unreached stop takes the faintest tone that still shows on the track. */
private val openStopAlphas = listOf(0.55f, 0.65f, 0.75f, 0.85f)

@Immutable
internal data class ChatEffortSliderColors(
  val track: Color,
  val fill: Color,
  val thumb: Color,
  val thumbRing: Color,
  val stop: Color,
  val reachedStop: Color,
  val label: Color,
)

/**
 * The accent means "this is your level", shifted toward the text color where it would not show at 3:1.
 * A slider that cannot change drops it rather than fading it.
 */
internal fun chatEffortSliderColors(
  colors: ClawColors,
  enabled: Boolean,
): ChatEffortSliderColors {
  val sheet = colors.sheetBackground

  fun ink(alpha: Float) = colors.text.copy(alpha = alpha).compositeOver(sheet)
  val track = ink(if (enabled) 0.10f else 0.06f)
  val level = colors.selectionMarkerOn(listOf(sheet, track))
  val fill = if (enabled) level else ink(0.16f)
  val onFill = listOf(Color.White, Color.Black).maxBy { contrastRatio(it, fill) }
  return ChatEffortSliderColors(
    track = track,
    fill = fill,
    thumb = if (enabled) level else ink(0.38f),
    thumbRing = sheet,
    stop = if (enabled) openStopAlphas.map(::ink).firstOrNull { contrastRatio(it, track) >= 3f } ?: colors.text else ink(0.28f),
    reachedStop = onFill.copy(alpha = if (enabled) 0.80f else 0.38f).compositeOver(fill),
    label = if (enabled) colors.accentInkOn(sheet) else colors.textMuted,
  )
}

internal data class ChatEffortStop(
  val fraction: Float,
  val reached: Boolean,
)

internal fun chatEffortStops(
  optionCount: Int,
  activeFraction: Float,
): List<ChatEffortStop> = chatEffortStopFractions(optionCount).map { ChatEffortStop(it, reached = it <= activeFraction + 0.001f) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatEffortSliderControl(
  options: List<ChatThinkingLevelOption>,
  selectedId: String,
  enabled: Boolean,
  onPreviewChange: (String?) -> Unit = {},
  onSelect: (String) -> Unit,
) {
  val languageTag = currentAppLanguage().languageTag
  val colors = chatEffortSliderColors(ClawTheme.colors, enabled)
  val selectedPosition = resolveChatEffortPosition(selectedId, options)
  var previewing by remember(selectedId, options, enabled) { mutableStateOf(false) }
  val sliderState =
    remember(selectedId, options, enabled) {
      SliderState(
        value = selectedPosition.optionIndex.coerceAtLeast(0).toFloat(),
        steps = (options.size - 2).coerceAtLeast(0),
        valueRange = 0f..options.lastIndex.coerceAtLeast(0).toFloat(),
      )
    }
  var active by remember(sliderState) { mutableStateOf(true) }

  fun resetPreview() {
    sliderState.value = selectedPosition.optionIndex.coerceAtLeast(0).toFloat()
    previewing = false
    onPreviewChange(null)
  }
  val interactionSource =
    remember(sliderState) {
      val delegate = MutableInteractionSource()
      object : MutableInteractionSource by delegate {
        // Material finishes both releases and cancellations. Foundation emits
        // Cancel first; observe it synchronously rather than racing a collector.
        override suspend fun emit(interaction: Interaction) {
          if (interaction is DragInteraction.Cancel) resetPreview()
          delegate.emit(interaction)
        }

        override fun tryEmit(interaction: Interaction): Boolean {
          if (interaction is DragInteraction.Cancel) resetPreview()
          return delegate.tryEmit(interaction)
        }
      }
    }
  DisposableEffect(sliderState) {
    onDispose {
      active = false
      resetPreview()
    }
  }
  sliderState.onValueChange = { value ->
    if (active && enabled) {
      sliderState.value = value
      previewing = true
      onPreviewChange(options.getOrNull(sliderState.value.roundToInt())?.id)
    }
  }
  sliderState.onValueChangeFinished = {
    if (active && enabled && previewing) {
      options.getOrNull(sliderState.value.roundToInt())?.let { option ->
        if (!option.id.equals(selectedId, ignoreCase = true)) onSelect(option.id)
      }
    }
    resetPreview()
  }
  val sliderIndex = sliderState.value.roundToInt()
  val previewOption = if (previewing) options.getOrNull(sliderIndex) else null
  val selectedLabel =
    chatThinkingOptionLabel(
      previewOption ?: options.getOrNull(selectedPosition.optionIndex) ?: ChatThinkingLevelOption(selectedId, selectedId),
      languageTag,
    )

  Column {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(nativeString("Effort"), style = ClawTheme.type.label.copy(fontWeight = FontWeight.SemiBold))
      Text(selectedLabel, style = ClawTheme.type.label.copy(fontWeight = FontWeight.SemiBold), color = colors.label)
    }
    // Material treats two endpoints as continuous; use explicit choices for binary
    // profiles and unknown selections so accessibility can reach every option.
    if (options.size > 2 && selectedPosition.anchored) {
      Slider(
        state = sliderState,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier =
          Modifier.padding(horizontal = 20.dp).semantics {
            contentDescription = nativeString("Thinking")
            stateDescription = selectedLabel
          },
        thumb = {
          // The sheet-coloured ring keeps the thumb distinct from a filled track of the same accent.
          Box(
            Modifier
              .size(ChatEffortThumbSize)
              .background(colors.thumbRing, CircleShape)
              .padding(3.dp)
              .background(colors.thumb, CircleShape),
          )
        },
        track = { state -> ChatEffortSliderTrack(state, options.size, colors) },
      )
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(nativeString("Faster"), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
        Text(nativeString("Smarter"), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
      }
    } else {
      options.forEachIndexed { index, option ->
        val optionSelected = selectedPosition.optionIndex == index
        Surface(
          onClick = { if (!optionSelected) onSelect(option.id) },
          enabled = enabled,
          modifier = Modifier.fillMaxWidth().heightIn(min = ClawTheme.spacing.touchTarget).semantics { selected = optionSelected },
          color = Color.Transparent,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(chatThinkingOptionLabel(option, languageTag), style = ClawTheme.type.body)
            if (optionSelected) ClawIcon(ClawIcons.Check, contentDescription = nativeString("Selected"), tint = colors.label)
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatEffortSliderTrack(
  state: SliderState,
  optionCount: Int,
  colors: ChatEffortSliderColors,
) {
  val activeFraction = (state.value / (optionCount - 1)).coerceIn(0f, 1f)
  Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
    // Material insets this canvas by half a thumb. Painting the round caps into that space
    // puts the first and last stop inside the track instead of on its edge.
    val cap = size.height / 2f
    val cornerRadius = CornerRadius(cap, cap)
    drawRoundRect(
      color = colors.track,
      topLeft = Offset(x = -cap, y = 0f),
      size = Size(width = size.width + cap * 2, height = size.height),
      cornerRadius = cornerRadius,
    )
    if (activeFraction > 0f) {
      val activeWidth = size.width * activeFraction + cap * 2
      drawRoundRect(
        color = colors.fill,
        topLeft = Offset(x = if (layoutDirection == LayoutDirection.Rtl) size.width + cap - activeWidth else -cap, y = 0f),
        size = Size(width = activeWidth, height = size.height),
        cornerRadius = cornerRadius,
      )
    }
    chatEffortStops(optionCount, activeFraction).forEach { stop ->
      drawCircle(
        color = if (stop.reached) colors.reachedStop else colors.stop,
        radius = 2.dp.toPx(),
        center = Offset(size.width * chatEffortVisualFraction(stop.fraction, layoutDirection), size.height / 2f),
      )
    }
  }
}

@Composable
internal fun ChatEffortSheet(
  opening: ChatModelPickerSession,
  admit: () -> Boolean,
  modelRef: String?,
  selectionGeneration: Long,
  options: List<ChatThinkingLevelOption>,
  selectedId: String,
  thinkingSupported: Boolean,
  thinkingLevelEnabled: Boolean,
  fastMode: Boolean,
  fastModeControl: ChatFastModeControl,
  onPreviewChange: (String?) -> Unit,
  onSelect: (String) -> Unit,
  onFastModeChange: (Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val thinkingOptions = if (thinkingSupported) options else emptyList()
  ChatComposerSheet(opening.geometry, nativeString("Effort"), admit, onDismiss) { admitAction ->
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(bottom = 8.dp),
    ) {
      if (thinkingOptions.isNotEmpty()) {
        // Geometry belongs to the native opening. Only the gesture subtree may
        // restart when the model/selection changes; detaching the sheet revokes it.
        key(modelRef, selectionGeneration) {
          ChatEffortSliderControl(
            options = thinkingOptions,
            selectedId = selectedId,
            enabled = thinkingLevelEnabled,
            onPreviewChange = { if (it == null || admitAction()) onPreviewChange(it) },
            onSelect = { if (admitAction()) onSelect(it) },
          )
        }
      }
      if (thinkingOptions.isNotEmpty()) {
        HorizontalDivider(color = ClawTheme.colors.border, modifier = Modifier.padding(top = 14.dp))
      }
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        ClawIcon(ChatIcons.Zap, contentDescription = null, tint = ClawTheme.colors.text, size = 20.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(nativeString("Fast mode"), style = ClawTheme.type.body.copy(fontWeight = FontWeight.Medium))
          fastModeControl.reason?.let { reason ->
            Text(reason, style = ClawTheme.type.caption, color = ClawTheme.colors.text)
          }
          if (fastModeControl.clearsOverride) {
            TextButton(onClick = { if (admitAction()) onFastModeChange(false) }) {
              Text(nativeString("Clear override"))
            }
          } else {
            Text(
              nativeString("Faster responses, higher usage of limits."),
              style = ClawTheme.type.caption,
              color = ClawTheme.colors.textMuted,
            )
          }
        }
        if (!fastModeControl.clearsOverride) {
          Switch(
            colors = clawSwitchColors(),
            checked = fastMode,
            onCheckedChange = { if (admitAction()) onFastModeChange(it) },
            enabled = fastModeControl.enabled,
            modifier =
              Modifier.semantics {
                contentDescription = nativeString("Fast mode")
                fastModeControl.reason?.let { stateDescription = it }
              },
          )
        }
      }
    }
  }
}
