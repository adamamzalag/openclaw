package ai.openclaw.app.ui.chat

import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatCameraCaptureFilesTest {
  private val app = RuntimeEnvironment.getApplication()
  private val captureId = UUID.randomUUID().toString()
  private val directory = File(app.cacheDir, "chat-camera/$captureId")

  @Test
  fun fileAccessWaitsForItsOwnDispatcher() =
    runTest {
      val io = StandardTestDispatcher(testScheduler)
      val files = ChatCameraCaptureFiles(app, io)
      val created = async(start = CoroutineStart.UNDISPATCHED) { files.create(captureId) }
      assertFalse("The calling thread must not create the directory", directory.exists())
      assertTrue(created.await())
      assertTrue(directory.isDirectory)

      val deleted = launch(start = CoroutineStart.UNDISPATCHED) { files.delete(captureId) }
      assertTrue("The calling thread must not delete it either", directory.exists())
      deleted.join()
      assertFalse(directory.exists())
    }

  @Test
  fun onlyANonEmptyFileFromThisCaptureIsAccepted() =
    runTest {
      val files = ChatCameraCaptureFiles(app)
      assertTrue(files.create(captureId))
      val photo = File(directory, "capture.jpg")
      val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", photo)

      assertFalse("missing", files.isCaptured(captureId, uri))
      photo.createNewFile()
      assertFalse("empty", files.isCaptured(captureId, uri))
      photo.writeText("photo")
      assertTrue(files.isCaptured(captureId, uri))
      assertFalse("another provider", files.isCaptured(captureId, Uri.parse("content://elsewhere/chat_camera/$captureId/capture.jpg")))
      assertFalse("another capture", files.isCaptured(UUID.randomUUID().toString(), uri))
      files.delete(captureId)
    }

  @Test
  fun cancelledCaptureStillRemovesItsDirectory() =
    runTest {
      val files = ChatCameraCaptureFiles(app)
      val capture =
        launch {
          try {
            files.create(captureId)
            awaitCancellation()
          } finally {
            files.delete(captureId)
          }
        }
      while (!directory.exists()) {
        runCurrent()
        Thread.sleep(5)
      }
      capture.cancel(CancellationException("screen closed"))
      capture.join()
      assertFalse(directory.exists())
    }
}
