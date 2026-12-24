package ai.openclaw.app.ui.chat

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.NodeApp
import ai.openclaw.app.SecurePrefs
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.i18n.resolveNativeText
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import java.io.InputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class ChatAttachmentImportTest {
  @Test
  fun documentReadsAtAdmissionBoundaries() {
    val limit = chatComposerAttachmentDecodedByteLimit("application/pdf")
    val cases =
      listOf(
        ReadCase("known-under", limit - 1, limit - 1),
        ReadCase("known-equal", limit, limit),
        ReadCase("known-over", limit + 1, limit + 1),
        ReadCase("known-144mib", 144L * 1024 * 1024, 144L * 1024 * 1024),
        ReadCase("unknown-equal", limit, null),
        ReadCase("unknown-over", limit + 1, null),
        ReadCase("stale-underreported", limit + 1, 1),
        ReadCase("unavailable-size", 32, 32, IllegalStateException("metadata unavailable")),
      )
    for (fixture in cases) {
      val document = registerDocument(fixture)
      val stream = document.stream
      val result =
        runCatching {
          loadPickedMediaOrDocumentAttachment(RuntimeEnvironment.getApplication().contentResolver, document.uri)
        }
      if (fixture.actualSize <= limit) {
        val attachment = result.getOrThrow()
        val bytes = Base64.decode(attachment.base64, Base64.NO_WRAP)
        assertEquals(fixture.actualSize, bytes.size.toLong())
        val expected = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(8192)
        var offset = 0L
        while (offset < fixture.actualSize) {
          val count = minOf(block.size.toLong(), fixture.actualSize - offset).toInt()
          repeat(count) { block[it] = ((offset + it) % 251).toByte() }
          expected.update(block, 0, count)
          offset += count
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        assertTrue(expected.digest().contentEquals(digest))
        println("attachment-import " + fixture.name + " accepted bytes=" + bytes.size + " sha256=" + digest.joinToString("") { "%02x".format(it) })
      } else {
        assertEquals("attachment too large", result.exceptionOrNull()?.message)
      }
      val rejectedFromMetadata = fixture.queryFailure == null && fixture.declaredSize != null && fixture.declaredSize > limit
      assertEquals(if (rejectedFromMetadata) 0L else minOf(fixture.actualSize, limit + 8192), stream.bytesRead)
      assertEquals(!rejectedFromMetadata, stream.closed)
      println("attachment-import " + fixture.name + " declared=" + fixture.declaredSize + " actual=" + fixture.actualSize + " read=" + stream.bytesRead + " calls=" + stream.readCalls + " closed=" + stream.closed + " error=" + result.exceptionOrNull()?.message)
    }
  }

  @Test
  fun metadataCancellationDoesNotFallThroughToBodyRead() {
    val cancellation = CancellationException("picker import cancelled")
    val document = registerDocument(ReadCase("cancelled", 32, 32, cancellation))

    val error =
      assertThrows(CancellationException::class.java) {
        loadPickedMediaOrDocumentAttachment(RuntimeEnvironment.getApplication().contentResolver, document.uri)
      }

    assertSame(cancellation, error)
    assertEquals(0L, document.stream.bytesRead)
  }

  @Test
  fun oversizedFileAfterAValidOneIsNamedWhileDraftAndStagedFilesStay() =
    runBlocking {
      val app = RuntimeEnvironment.getApplication() as NodeApp
      val prefs = SecurePrefs(app, securePrefsOverride = app.getSharedPreferences("attachment-import-test", Context.MODE_PRIVATE))
      val model = MainViewModel(app, prefs, SavedStateHandle())
      val models = ViewModelStore().apply { put("attachment-import", model) }
      val owner = ChatComposerOwner("gateway-a", "main", "main")
      val valid = registerDocument(ReadCase("valid", 32, 32))
      val oversized = registerDocument(ReadCase("omitted", 144L * 1024 * 1024, 144L * 1024 * 1024))
      val last = registerDocument(ReadCase("last", 64, 64))
      val staged = PendingAttachment("staged", "staged.txt", "text/plain", "YQ==")
      try {
        model.chatComposerState.textDrafts[owner] = "Keep this draft"
        model.chatComposerState.addAttachments(owner, listOf(staged))
        val authorization = requireNotNull(model.chatComposerState.beginMediaAcquisition(owner))
        requireNotNull(
          model.importChatComposerAttachments(owner, authorization, "main") { current ->
            loadChatAttachments(listOf(valid, oversized, last), current, { sharedAttachmentFileName(app.contentResolver, it.uri) }) {
              loadPickedMediaOrDocumentAttachment(app.contentResolver, it.uri)
            }
          },
        ).join()

        assertEquals(0L, oversized.stream.bytesRead)
        assertFalse(model.chatComposerState.hasPendingImport(owner))
        val attachments = requireNotNull(model.chatComposerState.attachments.value[owner])
        assertEquals(listOf("staged.txt", "document.pdf", "document.pdf"), attachments.map { it.fileName })
        assertEquals(listOf(1, 32, 64), attachments.map { Base64.decode(it.base64, Base64.NO_WRAP).size })
        val notice = requireNotNull(model.chatComposerState.attachmentNotices.value[owner])
        assertEquals(listOf(ChatAttachmentRejection.FileTooLarge("document.pdf", 8L * 1024 * 1024, video = false)), notice.rejections)
        assertEquals("“document.pdf” is over the 8 MiB file limit. Choose a smaller file.", notice.text().resolveNativeText())
        assertEquals("Keep this draft", model.chatComposerState.textDrafts[owner])
      } finally {
        models.clear()
      }
    }

  @Test
  fun filesBeyondTheRemainingSlotsAreSkippedByNameWithoutBeingRead() =
    runBlocking {
      val current = List(CHAT_COMPOSER_MAX_ATTACHMENTS - 2) { attachment("staged-$it") }
      val read = mutableListOf<String>()

      val loaded =
        loadChatAttachments(listOf("a", "b", "c", "d"), current, { it }) {
          read += it
          attachment(it)
        }

      assertEquals(listOf("a", "b"), read)
      assertEquals(listOf("a", "b"), loaded.attachments.map { it.fileName })
      assertEquals(listOf(ChatAttachmentRejection.MessageFull("c"), ChatAttachmentRejection.MessageFull("d")), loaded.rejections)
      assertEquals(
        "2 files were skipped, starting with “c”. A message can hold 8 attachments.",
        ChatComposerAttachmentNotice(loaded.rejections).text().resolveNativeText(),
      )
      assertEquals(
        "“c” was skipped. A message can hold 8 attachments.",
        ChatComposerAttachmentNotice(loaded.rejections.take(1)).text().resolveNativeText(),
      )
    }

  @Test
  fun oneUnreadableFileDoesNotStopTheRest() =
    runBlocking {
      val loaded =
        loadChatAttachments(listOf("a", "broken", "c"), emptyList(), { it }) {
          if (it == "broken") throw java.io.IOException("offline")
          attachment(it)
        }

      assertEquals(listOf("a", "c"), loaded.attachments.map { it.fileName })
      assertEquals(listOf(ChatAttachmentRejection.Unreadable("broken")), loaded.rejections)
    }

  @Test
  fun oneFileThatExhaustsMemoryDoesNotStopTheRest() =
    runBlocking {
      val loaded =
        loadChatAttachments(listOf("a", "huge", "c"), emptyList(), { it }) {
          if (it == "huge") throw OutOfMemoryError("synthetic")
          attachment(it)
        }

      assertEquals(listOf("a", "c"), loaded.attachments.map { it.fileName })
      assertEquals(listOf(ChatAttachmentRejection.NotEnoughMemory("huge")), loaded.rejections)
    }

  @Test
  fun emptyFilesAreNamedAndSkipped() =
    runBlocking {
      val resolver = RuntimeEnvironment.getApplication().contentResolver
      val valid = registerDocument(ReadCase("beside-empty", 32, 32))
      val empty = registerDocument(ReadCase("empty", 0, 0))
      val emptyWithoutSize = registerDocument(ReadCase("empty-unknown", 0, null))

      val loaded =
        loadChatAttachments(listOf(empty, valid, emptyWithoutSize), emptyList(), { "unused" }) {
          loadPickedMediaOrDocumentAttachment(resolver, it.uri)
        }

      assertEquals(listOf(32L), loaded.attachments.map { decodedBase64ByteCount(it.base64) })
      assertEquals(List(2) { ChatAttachmentRejection.FileEmpty("document.pdf") }, loaded.rejections)
      assertEquals("“document.pdf” is empty. Choose another file.", noticeText(loaded.rejections.first()))
    }

  @Test
  fun noticesStateTheEnforcedLimitsWithoutRoundingUp() {
    val video = ChatAttachmentRejection.FileTooLarge("clip.mp4", chatComposerAttachmentDecodedByteLimit("video/mp4"), video = true)
    assertEquals("“clip.mp4” is over the 11.8 MiB video limit. Choose a shorter or smaller video.", noticeText(video))
    assertEquals("“notes.pdf” doesn’t fit. This message has 1.9 MiB of attachment space left.", noticeText(ChatAttachmentRejection.MessageSpaceExceeded("notes.pdf", 2L * 1024 * 1024 - 1)))
    assertEquals("“notes.pdf” doesn’t fit. This message has 0 KiB of attachment space left.", noticeText(ChatAttachmentRejection.MessageSpaceExceeded("notes.pdf", 1)))
    assertEquals("This message already has 8 attachments. Remove one to add another.", noticeText(ChatAttachmentRejection.NoSlotsLeft))
  }

  @Test
  fun longNoticesStayBoundedAndCountWhatTheyHide() {
    val text = ChatComposerAttachmentNotice(List(6) { ChatAttachmentRejection.Unreadable("file-$it") }).text().resolveNativeText()

    assertEquals(4, text.lines().size)
    assertEquals("More files not attached: 3", text.lines().last())
  }

  private fun noticeText(rejection: ChatAttachmentRejection) = ChatComposerAttachmentNotice(listOf(rejection)).text().resolveNativeText()

  private fun attachment(name: String) = PendingAttachment(name, name, "text/plain", "YQ==")

  private fun registerDocument(fixture: ReadCase): DocumentInput {
    val authority = "ai.openclaw.app.document-import-" + fixture.name
    val uri = Uri.parse("content://$authority/document.pdf")
    val provider = SizedDocumentProvider(fixture.declaredSize, fixture.queryFailure)
    provider.attachInfo(RuntimeEnvironment.getApplication(), ProviderInfo().apply { this.authority = authority })
    ShadowContentResolver.registerProviderInternal(authority, provider)
    val stream = PatternInputStream(fixture.actualSize)
    shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(uri, stream)
    return DocumentInput(uri, stream)
  }
}

private data class ReadCase(
  val name: String,
  val actualSize: Long,
  val declaredSize: Long?,
  val queryFailure: RuntimeException? = null,
)

private data class DocumentInput(
  val uri: Uri,
  val stream: PatternInputStream,
)

private class PatternInputStream(
  private val size: Long,
) : InputStream() {
  var bytesRead = 0L
  var readCalls = 0
  var closed = false

  override fun read(): Int {
    readCalls += 1
    if (bytesRead == size) return -1
    return (bytesRead++ % 251).toInt()
  }

  override fun read(
    buffer: ByteArray,
    offset: Int,
    length: Int,
  ): Int {
    readCalls += 1
    if (bytesRead == size) return -1
    val count = minOf(length.toLong(), size - bytesRead).toInt()
    repeat(count) { buffer[offset + it] = ((bytesRead + it) % 251).toByte() }
    bytesRead += count
    return count
  }

  override fun close() {
    closed = true
  }
}

private class SizedDocumentProvider(
  private val size: Long?,
  private val queryFailure: RuntimeException?,
) : ContentProvider() {
  override fun onCreate(): Boolean = true

  override fun getType(uri: Uri): String = "application/pdf"

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor {
    queryFailure?.let { throw it }
    val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    return MatrixCursor(columns).apply {
      addRow(
        columns.map { column ->
          when (column) {
            OpenableColumns.DISPLAY_NAME -> "document.pdf"
            OpenableColumns.SIZE -> size
            else -> null
          }
        },
      )
    }
  }

  override fun insert(
    uri: Uri,
    values: ContentValues?,
  ): Uri? = null

  override fun delete(
    uri: Uri,
    selection: String?,
    selectionArgs: Array<out String>?,
  ): Int = 0

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?,
  ): Int = 0
}
