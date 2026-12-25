package ai.openclaw.app.ui.talk

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.SelectedTalkTarget
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.requiresSetup
import ai.openclaw.app.ui.chat.LiveCameraDialog
import ai.openclaw.app.ui.chat.chatHeaderSessionTitle
import android.widget.Toast
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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

@Composable
internal fun TalkHost(
  viewModel: MainViewModel,
  enabled: Boolean,
  expanded: Boolean,
  started: Long,
  onShowChat: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var camera by remember { mutableStateOf<SelectedTalkTarget?>(null) }
  camera?.let { target -> TalkCamera(viewModel, target) { camera = null } }
  if (!enabled) return
  val target = rememberSaveable { viewModel.selectedTalkTarget() }
  val entries by viewModel.talkConversation.collectAsState()
  val previous = rememberSaveable { entries.lastOrNull { it.text.isNotBlank() }?.id.orEmpty() }
  if (!expanded) return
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
    state = currentTalkState(viewModel),
    lastWords =
      entries
        .lastOrNull { it.text.isNotBlank() }
        ?.takeUnless { it.id == previous }
        ?.text
        ?: transcript,
    speaker = speaker.takeIf { speakerControlAvailable },
    onShowChat = onShowChat,
    onMute = { viewModel.setTalkMicrophoneMuted(!muted) },
    onSpeaker = { viewModel.setTalkSpeakerEnabled(!speaker) },
    onCamera = {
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
    onEnd = { viewModel.setTalkModeEnabled(false) },
  )
}
