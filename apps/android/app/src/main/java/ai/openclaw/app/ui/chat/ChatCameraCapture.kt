package ai.openclaw.app.ui.chat

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppAlertDialog
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun rememberChatCameraCapture(
  viewModel: MainViewModel,
  owner: ChatComposerOwner,
  mainSessionKey: String,
): () -> Unit {
  val context = LocalContext.current
  val app = context.applicationContext
  val currentOwner by rememberUpdatedState(owner)
  val currentMainSessionKey by rememberUpdatedState(mainSessionKey)
  val composer = viewModel.chatComposerState
  val checkpoint = rememberSaveable(saver = ChatComposerMediaCheckpoint.Saver) { ChatComposerMediaCheckpoint() }
  var captureId by rememberSaveable { mutableStateOf<String?>(null) }
  var failure by remember { mutableStateOf<String?>(null) }
  var preparing by remember { mutableStateOf(false) }
  val files = remember(app) { ChatCameraCaptureFiles(app) }
  val scope = rememberCoroutineScope()

  val camera =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      val id = captureId
      captureId = null
      val lease = checkpoint.consume()
      val uri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
      // The ViewModel outlives this screen, so a rotation cannot drop an accepted photo.
      viewModel.viewModelScope.launch {
        try {
          if (id == null || uri == null || lease == null || !files.isCaptured(id, uri)) {
            if (result.resultCode == Activity.RESULT_OK) failure = nativeString("Could not stage an attachment for sending.")
            return@launch
          }
          val importOwner =
            if (shouldMigrateComposerDraft(lease.owner, currentOwner, currentMainSessionKey)) currentOwner else lease.owner
          // The originating composer owns admission; the camera never sends or changes the target chat.
          viewModel
            .importChatComposerAttachments(importOwner, lease.authorizationId, currentMainSessionKey) { current ->
              loadChatAttachments(listOf(uri), current, { sharedAttachmentFileName(app.contentResolver, it) }) {
                loadPickedMediaOrDocumentAttachment(app.contentResolver, it)
              }
            }?.join()
        } finally {
          // A no-op once the import has claimed the lease.
          lease?.let { composer.cancelMediaAcquisition(it.authorizationId) }
          id?.let { files.delete(it) }
        }
      }
    }

  fun launchCapture() {
    val lease = checkpoint.consume() ?: return
    if (!viewModel.isCurrentChatComposerOwner(lease.owner) || !composer.isMediaAcquisitionActive(lease.authorizationId)) {
      composer.cancelMediaAcquisition(lease.authorizationId)
      return
    }
    preparing = true
    // Saved state learns about the capture only once the camera really starts. Otherwise a rotation
    // while the directory is created would leave a capture that never reports back.
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
      val id = UUID.randomUUID().toString()
      var launched = false
      try {
        check(files.create(id))
        camera.launch(Intent(context, ChatCameraActivity::class.java).putExtra(ChatCameraActivity.EXTRA_CAPTURE_ID, id))
        checkpoint.begin(lease.owner, lease.authorizationId)
        captureId = id
        launched = true
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        failure = nativeString("Could not start the camera.")
      } finally {
        preparing = false
        if (!launched) {
          composer.cancelMediaAcquisition(lease.authorizationId)
          files.delete(id)
        }
      }
    }
  }

  fun cancelPermissionRequest() {
    checkpoint.clear()?.let { composer.cancelMediaAcquisition(it.authorizationId) }
  }

  val permission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        launchCapture()
      } else {
        cancelPermissionRequest()
        failure = nativeString("Permission required")
      }
    }

  failure?.let { message ->
    AppAlertDialog(
      onDismissRequest = { failure = null },
      title = { Text(nativeString("Camera")) },
      text = { Text(message) },
      confirmButton = {
        TextButton(onClick = {
          failure = null
          context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${app.packageName}".toUri()))
        }) { Text(nativeString("Open settings")) }
      },
      dismissButton = { TextButton(onClick = { failure = null }) { Text(nativeString("Cancel")) } },
    )
  }

  return capture@{
    if (preparing || checkpoint.owner != null || !viewModel.isCurrentChatComposerOwner(currentOwner)) return@capture
    val authorizationId = composer.beginMediaAcquisition(currentOwner) ?: return@capture
    checkpoint.begin(currentOwner, authorizationId)
    failure = null
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
      launchCapture()
    } else {
      try {
        permission.launch(Manifest.permission.CAMERA)
      } catch (_: Exception) {
        cancelPermissionRequest()
        failure = nativeString("Could not start the camera.")
      }
    }
  }
}
