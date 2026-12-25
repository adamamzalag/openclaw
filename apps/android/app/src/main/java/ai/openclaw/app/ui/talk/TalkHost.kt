package ai.openclaw.app.ui.talk

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.SelectedTalkTarget
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.LiveCameraDialog
import ai.openclaw.app.ui.chat.chatHeaderSessionTitle
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
  return talkState(muted, speaking, thinking, listening)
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
  camera?.let { target ->
    val connected by viewModel.isConnected.collectAsState()
    val key by viewModel.chatSessionKey.collectAsState()
    LaunchedEffect(connected, key) {
      if (!connected || target != viewModel.selectedTalkTarget()) camera = null
    }
    LiveCameraDialog(viewModel, target) { camera = null }
  }
  if (!enabled) return
  val target = rememberSaveable { viewModel.selectedTalkTarget() }
  val entries by viewModel.talkConversation.collectAsState()
  val previous = rememberSaveable { entries.lastOrNull { it.text.isNotBlank() }?.id.orEmpty() }
  val route = rememberSpeakerRoute()
  if (!expanded) return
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
        ?.takeLast(400) ?: transcript?.takeLast(400),
    speaker = route.enabled,
    onShowChat = onShowChat,
    onMute = { viewModel.setTalkMicrophoneMuted(!muted) },
    onSpeaker = route.toggle,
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

private data class SpeakerRoute(
  val enabled: Boolean,
  val toggle: () -> Unit,
)

// Playback enablement is independent of where Android routes a real-time call.
@Composable
private fun rememberSpeakerRoute(): SpeakerRoute {
  val context = LocalContext.current
  val manager = remember(context) { context.getSystemService(AudioManager::class.java) }
  var speaker by remember(manager) { mutableStateOf(manager.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) }
  var selectedId by remember(manager) { mutableStateOf<Int?>(null) }
  DisposableEffect(manager) {
    val listener =
      AudioManager.OnCommunicationDeviceChangedListener { device ->
        speaker = device?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
      }
    manager.addOnCommunicationDeviceChangedListener(context.mainExecutor, listener)
    onDispose {
      manager.removeOnCommunicationDeviceChangedListener(listener)
      if (selectedId != null && manager.communicationDevice?.id == selectedId) manager.clearCommunicationDevice()
    }
  }
  return SpeakerRoute(speaker) {
    val type = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_EARPIECE else AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    val device = manager.availableCommunicationDevices.firstOrNull { it.type == type }
    if (device != null && runCatching { manager.setCommunicationDevice(device) }.getOrDefault(false)) {
      selectedId = device.id
      speaker = manager.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    } else {
      Toast.makeText(context, nativeString("Audio route unavailable"), Toast.LENGTH_SHORT).show()
    }
  }
}
