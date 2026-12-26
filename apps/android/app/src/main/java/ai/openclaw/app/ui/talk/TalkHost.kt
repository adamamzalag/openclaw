package ai.openclaw.app.ui.talk

import ai.openclaw.app.ACTION_RETURN_TO_TALK
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.SelectedTalkTarget
import ai.openclaw.app.hasPermission
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.requiresSetup
import ai.openclaw.app.ui.chat.LiveCameraDialog
import ai.openclaw.app.ui.chat.chatHeaderSessionTitle
import ai.openclaw.app.ui.design.rememberClawSheetController
import android.Manifest
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.util.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.Serializable

@Composable
internal fun currentTalkState(viewModel: MainViewModel): TalkState {
  val muted by viewModel.talkMicrophoneMuted.collectAsState()
  val speaking by viewModel.talkModeSpeaking.collectAsState()
  val thinking by viewModel.talkAwaitingAgent.collectAsState()
  val listening by viewModel.talkModeListening.collectAsState()
  val connecting by viewModel.talkConnecting.collectAsState()
  return talkState(muted, speaking, thinking, listening, connecting)
}

internal class TalkLauncher(
  val starting: Boolean,
  val cameraOpen: Boolean,
  val toggle: () -> Unit,
)

@Composable
internal fun rememberTalkLauncher(
  viewModel: MainViewModel,
  onToggleRelay: () -> Unit,
): TalkLauncher {
  val scope = rememberCoroutineScope()
  val relay by rememberUpdatedState(onToggleRelay)
  var starting by remember { mutableStateOf(false) }
  var camera by remember { mutableStateOf<SelectedTalkTarget?>(null) }
  camera?.let { target -> TalkCamera(viewModel, target) { camera = null } }
  return TalkLauncher(starting, camera != null) {
    if (!starting && camera == null) {
      if (viewModel.talkModeEnabled.value || viewModel.talkSetupReadiness.value.launch.requiresSetup) {
        relay()
      } else {
        val target = viewModel.selectedTalkTarget()
        starting = true
        scope.launch {
          try {
            if (viewModel.shouldStartWebRtcTalk(target)) camera = target else relay()
          } catch (error: CancellationException) {
            throw error
          } catch (_: Exception) {
            viewModel.showTalkSetupMessage(nativeText("Could not load Talk configuration. Check the selected Gateway and try again."))
          } finally {
            starting = false
          }
        }
      }
    }
  }
}

@Composable
private fun TalkCamera(
  viewModel: MainViewModel,
  target: SelectedTalkTarget,
  dismiss: () -> Unit,
) {
  val connected by viewModel.isConnected.collectAsState()
  val gateway by viewModel.activeGatewayStableId.collectAsState()
  val selection by viewModel.chatSelectionGeneration.collectAsState()
  val key by viewModel.chatSessionKey.collectAsState()
  val owner by viewModel.chatSessionOwnerAgentId.collectAsState()
  LaunchedEffect(connected, gateway, selection, key, owner, target) {
    if (!connected || target != viewModel.selectedTalkTarget()) dismiss()
  }
  key(target) { LiveCameraDialog(viewModel, target, onDismiss = dismiss) }
}

private data class TalkFailure(
  val message: String,
  val endsTalk: Boolean,
  val started: Long,
) : Serializable

@Composable
internal fun TalkHost(
  viewModel: MainViewModel,
  enabled: Boolean,
  expanded: Boolean,
  started: Long,
  onReturnToTalk: () -> Unit,
  onShowChat: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var camera by remember { mutableStateOf<SelectedTalkTarget?>(null) }
  camera?.let { target -> TalkCamera(viewModel, target) { camera = null } }
  var failure by rememberSaveable { mutableStateOf<TalkFailure?>(null) }
  val currentFailure = failure?.takeIf { it.started == started }
  val recovering = !enabled && currentFailure?.endsTalk == true
  val returnToTalk by rememberUpdatedState(onReturnToTalk)
  val activity = LocalActivity.current as? ComponentActivity
  DisposableEffect(activity) {
    // The call notification reopens a call that was minimized to chat before the app was left.
    val listener =
      Consumer<Intent> {
        if (it.action == ACTION_RETURN_TO_TALK) {
          it.action = null
          returnToTalk()
        }
      }
    // A recreated activity receives the tap before this screen exists.
    activity?.intent?.let(listener::accept)
    activity?.addOnNewIntentListener(listener)
    onDispose { activity?.removeOnNewIntentListener(listener) }
  }
  val visible by rememberUpdatedState((enabled && expanded) || recovering)
  LaunchedEffect(viewModel) {
    viewModel.talkFailureNotice.filterNotNull().collect { notice ->
      if (!visible) return@collect
      failure = TalkFailure(notice.text, notice.endsTalk, viewModel.talkStartedAtMs.value)
      viewModel.acknowledgeTalkModeFailure(notice)
    }
  }
  if (!enabled && !recovering) return
  val target = rememberSaveable { viewModel.selectedTalkTarget() }
  val entries by viewModel.talkConversation.collectAsState()
  val previous = rememberSaveable { entries.lastOrNull { it.text.isNotBlank() }?.id.orEmpty() }
  if (!expanded && !recovering) return
  val connected by viewModel.isConnected.collectAsState()
  val voice by viewModel.talkVoice.collectAsState()
  val voiceSheet = rememberClawSheetController()
  TalkVoicePickerSheet(voiceSheet, voice, viewModel::selectTalkVoice, viewModel::refreshTalkVoices)
  val dismissFailure = {
    // Try again keeps this screen up until audio retires; leaving it must revoke that start.
    if (recovering) viewModel.cancelTalkStart()
    failure = null
  }
  val showChat = {
    dismissFailure()
    onShowChat()
  }
  val state = currentTalkState(viewModel)
  LaunchedEffect(state) {
    if (enabled && state == TalkState.Thinking) failure = null
  }
  val speaker by viewModel.talkSpeakerEnabled.collectAsState()
  val speakerControlAvailable by viewModel.talkSpeakerControlAvailable.collectAsState()
  val sessions by viewModel.chatSessions.collectAsState()
  val active = sessions.firstOrNull { it.key == target.selectedKey } ?: sessions.firstOrNull { it.key == target.callKey }
  val messages by viewModel.chatMessages.collectAsState()
  val selected by viewModel.chatSessionKey.collectAsState()
  val transcript =
    if (selected == target.selectedKey) {
      messages.asReversed().firstNotNullOfOrNull { message ->
        if (message.isSyntheticDisplay || message.isError || (message.role != "user" && message.role != "assistant")) {
          null
        } else {
          message
            .retiringPrivateCommandDisplay()
            .content
            .lastOrNull { it.type == "text" && !it.text.isNullOrBlank() }
            ?.text
        }
      }
    } else {
      null
    }
  val muted by viewModel.talkMicrophoneMuted.collectAsState()
  TalkFullScreen(
    title = chatHeaderSessionTitle(active) { nativeString("New chat") },
    started = started,
    state = state,
    lastWords =
      entries
        .lastOrNull { it.text.isNotBlank() }
        ?.takeUnless { it.id == previous }
        ?.text
        ?: transcript,
    speaker = speaker.takeIf { speakerControlAvailable },
    onShowChat = showChat,
    onMute = { viewModel.setTalkMicrophoneMuted(!muted) },
    onSpeaker = { viewModel.setTalkSpeakerEnabled(!speaker) },
    onCamera = {
      failure = null
      scope.launch {
        try {
          viewModel.handoffTalkToCamera(target)
          camera = target
        } catch (error: CancellationException) {
          throw error
        } catch (_: Exception) {
          Toast.makeText(context, nativeString("Could not start live camera."), Toast.LENGTH_LONG).show()
        }
      }
    },
    onEnd = {
      failure = null
      viewModel.setTalkModeEnabled(false)
    },
    voice =
      TalkVoiceButton(
        label = talkVoiceValue(voice),
        enabled = recovering || state != TalkState.Connecting,
        onClick = { if (voiceSheet.open()) viewModel.refreshTalkVoices() },
      ).takeIf { voice.supported },
    problem =
      currentFailure?.let {
        TalkProblem(
          message = it.message,
          ended = recovering,
          canRetry = connected,
          onRetry = {
            val current = viewModel.selectedTalkTarget()
            if (current.gatewayId == target.gatewayId && current.selectedKey == target.selectedKey && context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
              viewModel.startTalkAfterPermission(current)
            } else {
              showChat()
            }
          },
          onDismiss = dismissFailure,
        )
      },
  )
}
