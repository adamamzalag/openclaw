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
  private fun root() = File(context.cacheDir, "chat-camera")

  private fun directory(captureId: String) = File(root(), captureId)

  private fun uriFor(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

  suspend fun create(captureId: String): Boolean = withContext(io) { directory(captureId).mkdirs() }

  /** Accepts only a non-empty file that this app's camera wrote into this capture's directory. */
  suspend fun isCaptured(
    captureId: String,
    uri: Uri,
  ): Boolean =
    withContext(io) {
      val file = uri.lastPathSegment?.let { File(directory(captureId), it) } ?: return@withContext false
      file.isFile && file.length() > 0 && file.parentFile == directory(captureId) &&
        uriFor(file) == uri
    }

  /** The camera only writes into a directory its composer has created. */
  suspend fun isPrepared(captureId: String): Boolean =
    withContext(io) {
      runCatching { directory(captureId).let { it.isDirectory && it.canonicalFile.parentFile == root().canonicalFile } }.getOrDefault(false)
    }

  suspend fun createOutput(
    captureId: String,
    prefix: String,
    suffix: String,
  ): File? = withContext(io) { runCatching { File.createTempFile(prefix, suffix, directory(captureId)) }.getOrNull() }

  /** Null when the camera left nothing usable in [file]. */
  suspend fun outputUri(
    file: File,
    maxBytes: Long,
  ): Uri? = withContext(io) { if (file.length() in 1..maxBytes) runCatching { uriFor(file) }.getOrNull() else null }

  suspend fun discard(file: File) {
    withContext(NonCancellable + io) { file.delete() }
  }

  /** Runs to completion even when the caller is already cancelled. */
  suspend fun delete(captureId: String) {
    withContext(NonCancellable + io) { directory(captureId).deleteRecursively() }
  }
}
