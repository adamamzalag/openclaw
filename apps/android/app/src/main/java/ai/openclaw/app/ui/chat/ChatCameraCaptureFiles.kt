package ai.openclaw.app.ui.chat

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/** Each capture gets its own cache directory; all of its file access stays off the main thread. */
internal class ChatCameraCaptureFiles(
  private val context: Context,
  private val io: CoroutineDispatcher = Dispatchers.IO,
) {
  private fun directory(captureId: String) = File(File(context.cacheDir, "chat-camera"), captureId)

  suspend fun create(captureId: String): Boolean = withContext(io) { directory(captureId).mkdirs() }

  /** Accepts only a non-empty file that this app's camera wrote into this capture's directory. */
  suspend fun isCaptured(
    captureId: String,
    uri: Uri,
  ): Boolean =
    withContext(io) {
      val file = uri.lastPathSegment?.let { File(directory(captureId), it) } ?: return@withContext false
      file.isFile && file.length() > 0 && file.parentFile == directory(captureId) &&
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file) == uri
    }

  /** Runs to completion even when the caller is already cancelled. */
  suspend fun delete(captureId: String) {
    withContext(NonCancellable + io) { directory(captureId).deleteRecursively() }
  }
}
