package ai.openclaw.app.ui.talk

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairline
import ai.openclaw.app.ui.design.isDark
import ai.openclaw.app.ui.design.statusColorOn
import ai.openclaw.app.ui.rememberSystemAnimationsEnabled
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

internal enum class TalkState(
  val amplitude: Float,
) {
  Connecting(0.12f),
  Listening(0.5f),
  Thinking(0.24f),
  Speaking(1f),
  Muted(0f),
  ;

  fun label() =
    when (this) {
      Listening -> nativeString("Listening")
      Thinking -> nativeString("Thinking")
      Speaking -> nativeString("Speaking")
      Muted -> nativeString("Muted")
      Connecting -> nativeString("Connecting")
    }
}

internal fun talkState(
  muted: Boolean,
  speaking: Boolean,
  thinking: Boolean,
  listening: Boolean,
  connecting: Boolean = false,
) = when {
  muted -> TalkState.Muted
  speaking -> TalkState.Speaking
  connecting -> TalkState.Connecting
  thinking -> TalkState.Thinking
  listening -> TalkState.Listening
  else -> TalkState.Connecting
}

internal fun talkTime(elapsedMs: Long): String {
  val seconds = elapsedMs.coerceAtLeast(0) / 1000
  return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}

@Composable
private fun Timer(
  started: Long,
  color: Color,
) {
  val time by produceState(talkTime(SystemClock.elapsedRealtime() - started), started) {
    while (true) {
      val elapsed = SystemClock.elapsedRealtime() - started
      value = talkTime(elapsed)
      delay(1000 - elapsed % 1000)
    }
  }
  Text(time, color = color, style = ClawTheme.type.rowCaption.copy(fontFeatureSettings = "tnum"), maxLines = 1, modifier = Modifier.testTag("talk-time"))
}

@Composable
internal fun TalkReturnPill(
  state: TalkState,
  started: Long,
  onReturn: () -> Unit,
  onEnd: () -> Unit,
) {
  val colors = ClawTheme.colors
  Row(Modifier.padding(horizontal = 12.dp).clip(CircleShape).background(colors.fill), verticalAlignment = Alignment.CenterVertically) {
    Row(
      Modifier
        .weight(1f, fill = false)
        .clickable(role = Role.Button, onClickLabel = nativeString("Return to Talk"), onClick = onReturn)
        .heightIn(min = 48.dp)
        .padding(start = 12.dp)
        .testTag("return-to-talk"),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ClawIcon(ClawIcons.Waveform, null, tint = colors.text)
      Text(state.label(), Modifier.weight(1f, fill = false), style = ClawTheme.type.label, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Timer(started, colors.captionColorOn(colors.fill))
    }
    ClawPlainIconButton(ClawIcons.Stop, nativeString("End Talk"), onEnd, Modifier.testTag("talk-pill-end"))
  }
}

internal data class TalkVoiceButton(
  val label: String,
  val enabled: Boolean,
  val onClick: () -> Unit,
)

internal data class TalkProblem(
  val message: String,
  val ended: Boolean,
  val canRetry: Boolean,
  val onRetry: () -> Unit,
  val onDismiss: () -> Unit,
)

@Composable
internal fun TalkFullScreen(
  title: String,
  started: Long,
  state: TalkState,
  lastWords: String?,
  speaker: Boolean?,
  onShowChat: () -> Unit,
  onMute: () -> Unit,
  onSpeaker: () -> Unit,
  onCamera: () -> Unit,
  onEnd: () -> Unit,
  voice: TalkVoiceButton? = null,
  problem: TalkProblem? = null,
) {
  BackHandler(onBack = onShowChat)
  val colors = ClawTheme.colors
  val ended = problem?.ended == true
  val talkLabel = nativeString("Talk")
  val muted = state == TalkState.Muted
  val endColors = clawColorsForTheme(dark = colors.isDark, accentArgb = null)
  val endLabel = nativeString("End Talk")
  val wide = LocalWindowInfo.current.containerSize.let { it.width > it.height }
  Surface(Modifier.fillMaxSize().testTag("talk-full-screen").semantics { paneTitle = talkLabel }, color = colors.canvas, contentColor = colors.text) {
    Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
          Text(title, style = ClawTheme.type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
          if (!ended) Timer(started, colors.captionColor)
        }
        if (wide) voice?.let { VoicePill(it) }
        Row(
          Modifier
            .clip(CircleShape)
            .background(colors.fill)
            .clickable(role = Role.Button, onClick = onShowChat)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ClawIcon(ClawIcons.Chat, null, tint = colors.text)
          Text(nativeString("Show chat"), style = ClawTheme.type.label)
        }
      }
      if (!wide) voice?.let { VoicePill(it, Modifier.align(Alignment.Start).padding(start = 8.dp, top = 8.dp)) }
      BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 212.dp
        Column(
          Modifier.verticalScroll(rememberScrollState(), reverseScrolling = true).padding(horizontal = 16.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 16.dp),
        ) {
          Waveform(if (ended) TalkState.Muted else state, Modifier.widthIn(max = 236.dp).fillMaxWidth().height(if (compact) 36.dp else 112.dp))
          Text(
            if (ended) nativeString("Talk stopped") else state.label(),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = ClawTheme.type.display,
            textAlign = TextAlign.Center,
          )
          if (problem != null && ended) {
            Text(
              problem.message,
              Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("talk-problem"),
              style = ClawTheme.type.body,
              color = colors.statusColorOn(colors.warning, colors.canvas),
              textAlign = TextAlign.Center,
            )
            if (!problem.canRetry) {
              Text(
                nativeString("Reconnect to the Gateway to continue."),
                style = ClawTheme.type.body,
                color = colors.captionColorOn(colors.canvas),
                textAlign = TextAlign.Center,
              )
            }
          } else if (!lastWords.isNullOrBlank()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
              val style = ClawTheme.type.reading
              val tail = lastWords.trimEnd().takeLast(400)
              val layout = rememberTextMeasurer().measure(tail, style, constraints = Constraints(maxWidth = constraints.maxWidth))
              val start = layout.getLineStart((layout.lineCount - if (compact) 2 else 4).coerceAtLeast(0))
              Text(tail.substring(start), Modifier.fillMaxWidth(), style = style, color = colors.captionColorOn(colors.canvas), textAlign = TextAlign.Center)
            }
          }
        }
      }
      if (problem != null && ended) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ClawSecondaryButton(nativeString("Close"), problem.onDismiss, Modifier.weight(1f))
          ClawPrimaryButton(nativeString("Try again"), problem.onRetry, Modifier.weight(1f), enabled = problem.canRetry, icon = ClawIcons.Refresh)
        }
        return@Column
      }
      problem?.let { ProblemBanner(it) }
      Row(Modifier.widthIn(max = 640.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
        Control(
          if (muted) ClawIcons.MicOff else ClawIcons.Mic,
          if (muted) nativeString("Unmute") else nativeString("Mute"),
          muted,
          if (muted) nativeString("Microphone muted") else nativeString("Microphone on"),
          onMute,
        )
        if (speaker != null) {
          Control(ClawIcons.Volume, nativeString("Speaker"), speaker, if (speaker) nativeString("Speakerphone on") else nativeString("Speakerphone off"), onSpeaker)
        }
        Control(ClawIcons.Camera, nativeString("Camera"), null, null, onCamera)
        Box(
          Modifier
            .widthIn(min = 84.dp)
            .height(60.dp)
            .clip(CircleShape)
            .background(endColors.primary)
            .clickable(role = Role.Button, onClick = onEnd)
            .semantics { contentDescription = endLabel }
            .padding(horizontal = 10.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(nativeString("End"), style = ClawTheme.type.label, color = endColors.primaryText)
        }
      }
    }
  }
}

@Composable
private fun VoicePill(
  voice: TalkVoiceButton,
  modifier: Modifier = Modifier,
) {
  val colors = ClawTheme.colors
  val description = nativeString("Talk voice")
  Row(
    modifier
      .widthIn(max = 200.dp)
      .clip(CircleShape)
      .background(colors.fill)
      .clickable(enabled = voice.enabled, role = Role.Button, onClickLabel = nativeString("Change voice"), onClick = voice.onClick)
      .semantics {
        contentDescription = description
        stateDescription = voice.label
      }.heightIn(min = 48.dp)
      .padding(horizontal = 12.dp)
      .testTag("talk-voice-pill"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    val tint = if (voice.enabled) colors.text else colors.captionColorOn(colors.canvas)
    ClawIcon(ClawIcons.Waveform, null, tint = tint)
    Text(voice.label, Modifier.weight(1f, fill = false), style = ClawTheme.type.label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    ClawIcon(ClawIcons.ChevronDown, null, size = ClawTheme.spacing.iconChevron, tint = tint)
  }
}

@Composable
private fun ProblemBanner(problem: TalkProblem) {
  val colors = ClawTheme.colors
  Surface(
    Modifier
      .widthIn(max = 640.dp)
      .fillMaxWidth()
      .padding(bottom = 12.dp)
      .testTag("talk-problem"),
    shape = RoundedCornerShape(ClawTheme.radii.group),
    color = colors.surface,
    contentColor = colors.text,
    border = BorderStroke(1.dp, colors.hairline),
  ) {
    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ClawIcon(ClawIcons.AlertCircle, null, tint = colors.statusColorOn(colors.warning, colors.surface))
      Text(
        problem.message,
        Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = ClawTheme.type.body,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
      )
      ClawPlainIconButton(ClawIcons.Close, nativeString("Dismiss"), problem.onDismiss)
    }
  }
}

@Composable
private fun RowScope.Control(
  icon: ImageVector,
  label: String,
  selected: Boolean?,
  state: String?,
  action: () -> Unit,
) {
  val colors = ClawTheme.colors
  val interaction =
    if (selected == null) {
      Modifier.clickable(role = Role.Button, onClick = action)
    } else {
      Modifier.toggleable(selected, role = Role.Switch) { action() }
    }
  Column(
    Modifier.weight(1f).then(interaction).semantics { if (state != null) stateDescription = state },
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(Modifier.size(60.dp).background(if (selected == true) colors.text else colors.fill, CircleShape).testTag("talk-control-circle"), contentAlignment = Alignment.Center) {
      ClawIcon(icon, null, size = 24.dp, tint = if (selected == true) colors.canvas else colors.text)
    }
    Text(label, style = ClawTheme.type.rowCaption, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
private fun Waveform(
  state: TalkState,
  modifier: Modifier,
) {
  val animated = rememberSystemAnimationsEnabled() && state != TalkState.Muted
  val phase =
    if (animated) {
      rememberInfiniteTransition().animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(950, easing = ClawMotion.StandardEasing), RepeatMode.Reverse),
      )
    } else {
      null
    }
  val color = if (state == TalkState.Listening || state == TalkState.Speaking) ClawTheme.colors.accent else ClawTheme.colors.text
  Canvas(modifier.testTag(if (animated) "talk-wave" else "talk-wave-static")) {
    val step = size.width / 24
    val width = step * 0.6f
    val t = phase?.value ?: 0f
    repeat(24) { i ->
      val signal = abs(sin(i * 1.7f + t * 4f) * sin(i * 0.41f + t))
      val height = width + (size.height - width) * state.amplitude * signal
      drawRoundRect(color, Offset(step * (i + 0.2f), (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
    }
  }
}
