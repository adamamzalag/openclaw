package ai.openclaw.app.ui.chat

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatCameraCaptureFilesTest {
  private val app = RuntimeEnvironment.getApplication()
  private val captureId = UUID.randomUUID().toString()
  private val directory = File(app.cacheDir, "chat-camera/$captureId")

  /** FileProvider remembers its roots statically, but Robolectric gives every test a new cache directory. */
  @Before
  @After
  fun forgetFileProviderRoots() = ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache").clear()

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
  fun cameraOutputIsCreatedCheckedAndDiscardedOffTheCallingThread() =
    runTest {
      val files = ChatCameraCaptureFiles(app, StandardTestDispatcher(testScheduler))
      assertFalse("A capture needs the directory its composer created", files.isPrepared(captureId))
      assertNull(files.createOutput(captureId, "photo-", ".jpg"))
      files.create(captureId)
      assertTrue(files.isPrepared(captureId))
      assertFalse("outside the capture root", files.isPrepared("../$captureId"))

      val creating = async(start = CoroutineStart.UNDISPATCHED) { files.createOutput(captureId, "photo-", ".jpg") }
      assertEquals(emptyList<String>(), directory.list().orEmpty().toList())
      val photo = checkNotNull(creating.await())

      assertNull("empty", files.outputUri(photo, maxBytes = 5))
      photo.writeText("photo")
      assertNull("too large", files.outputUri(photo, maxBytes = 4))
      assertTrue(files.isCaptured(captureId, checkNotNull(files.outputUri(photo, maxBytes = 5))))

      val discarding = launch(start = CoroutineStart.UNDISPATCHED) { files.discard(photo) }
      assertTrue(photo.exists())
      discarding.join()
      assertFalse(photo.exists())
      files.delete(captureId)
    }

  @Test
  fun cameraScreenChecksItsDirectoryWithoutBlockingStartup() {
    val intent = Intent(app, ChatCameraActivity::class.java).putExtra(ChatCameraActivity.EXTRA_CAPTURE_ID, captureId)
    val camera = Robolectric.buildActivity(ChatCameraActivity::class.java, intent)
    try {
      camera.create()
      assertFalse("onCreate must not wait for the directory check", camera.get().isFinishing)
      val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
      while (!camera.get().isFinishing && System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
      }
      assertTrue("A capture without a directory closes the camera", camera.get().isFinishing)
      assertEquals(Activity.RESULT_CANCELED, shadowOf(camera.get()).resultCode)
    } finally {
      camera.destroy()
    }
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
