package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.joinedNativeText
import ai.openclaw.app.i18n.nativeText
import kotlinx.coroutines.CancellationException
import java.math.RoundingMode
import java.text.NumberFormat

private const val CHAT_ATTACHMENT_NOTICE_MAX_LINES = 3
private const val BYTES_PER_KIB = 1024L
private const val BYTES_PER_MIB = 1024L * 1024L

/** Why one picked, shared, or restored file did not join the draft. */
internal sealed interface ChatAttachmentRejection {
  data class FileTooLarge(
    val fileName: String,
    val limitBytes: Long,
    val video: Boolean,
  ) : ChatAttachmentRejection

  /** The file fits on its own, but not beside what the message already holds. */
  data class MessageSpaceExceeded(
    val fileName: String,
    val remainingBytes: Long,
  ) : ChatAttachmentRejection

  data class MessageFull(
    val fileName: String,
  ) : ChatAttachmentRejection

  /** Refused before a picker opened, so there is no file to name. */
  data object NoSlotsLeft : ChatAttachmentRejection

  data class OtherDraftsFull(
    val fileName: String,
  ) : ChatAttachmentRejection

  data class Unreadable(
    val fileName: String,
  ) : ChatAttachmentRejection

  data class FileEmpty(
    val fileName: String,
  ) : ChatAttachmentRejection

  /** This phone could not hold the decoded file, whatever its size on disk. */
  data class NotEnoughMemory(
    val fileName: String,
  ) : ChatAttachmentRejection

  /** A rewound or forked message had files that did not come back; the Gateway does not name them. */
  data object OriginalFilesMissing : ChatAttachmentRejection
}

internal class ChatAttachmentRejectedException(
  val rejection: ChatAttachmentRejection,
  message: String,
) : IllegalStateException(message)

/** [unidentified] covers files dropped before the composer learned their names. */
internal data class ChatComposerAttachmentNotice(
  val rejections: List<ChatAttachmentRejection> = emptyList(),
  val unidentified: Boolean = false,
) {
  fun merge(other: ChatComposerAttachmentNotice) =
    ChatComposerAttachmentNotice(
      rejections = (rejections + other.rejections).distinct(),
      unidentified = unidentified || other.unidentified,
    )
}

internal data class LoadedChatAttachments(
  val attachments: List<PendingAttachment> = emptyList(),
  val rejections: List<ChatAttachmentRejection> = emptyList(),
)

/**
 * Loads one file at a time against the room left after [current], so a refused file neither costs
 * the files around it nor keeps its bytes in memory.
 */
internal suspend fun <T> loadChatAttachments(
  candidates: List<T>,
  current: List<PendingAttachment>,
  nameOf: (T) -> String,
  load: suspend (T) -> PendingAttachment,
): LoadedChatAttachments {
  val accepted = mutableListOf<PendingAttachment>()
  val rejections = mutableListOf<ChatAttachmentRejection>()
  for (candidate in candidates) {
    if (current.size + accepted.size >= CHAT_COMPOSER_MAX_ATTACHMENTS) {
      rejections += ChatAttachmentRejection.MessageFull(nameOf(candidate))
      continue
    }
    try {
      val admission = admitChatAttachments(current + accepted, listOf(load(candidate)))
      accepted += admission.accepted
      rejections += admission.rejections
    } catch (err: CancellationException) {
      throw err
    } catch (err: ChatAttachmentRejectedException) {
      rejections += err.rejection
    } catch (_: OutOfMemoryError) {
      // The failed allocation belongs to this file alone; the ones around it can still fit.
      rejections += ChatAttachmentRejection.NotEnoughMemory(nameOf(candidate))
    } catch (_: Exception) {
      rejections += ChatAttachmentRejection.Unreadable(nameOf(candidate))
    }
  }
  return LoadedChatAttachments(accepted, rejections)
}

internal fun ChatComposerAttachmentNotice.text(): NativeText {
  val (full, others) = rejections.partition { it is ChatAttachmentRejection.MessageFull }
  val lines =
    buildList {
      others.forEach { add(it.text()) }
      if (full.size == 1) {
        add(full.single().text())
      } else if (full.isNotEmpty()) {
        val first = (full.first() as ChatAttachmentRejection.MessageFull).fileName
        add(nativeText("${full.size} files were skipped, starting with “$first”. A message can hold $CHAT_COMPOSER_MAX_ATTACHMENTS attachments.", full.size, first, CHAT_COMPOSER_MAX_ATTACHMENTS))
      }
      if (unidentified) add(nativeText("Could not stage an attachment for sending."))
    }
  val hidden = lines.size - CHAT_ATTACHMENT_NOTICE_MAX_LINES
  val visible = if (hidden > 0) lines.take(CHAT_ATTACHMENT_NOTICE_MAX_LINES) + nativeText("More files not attached: $hidden", hidden) else lines
  return joinedNativeText(separator = "\n", parts = visible)
}

private fun ChatAttachmentRejection.text(): NativeText =
  when (this) {
    is ChatAttachmentRejection.FileTooLarge -> {
      val limit = chatAttachmentSizeText(limitBytes)
      if (video) {
        nativeText("“$fileName” is over the $limit video limit. Choose a shorter or smaller video.", fileName, limit)
      } else {
        nativeText("“$fileName” is over the $limit file limit. Choose a smaller file.", fileName, limit)
      }
    }

    is ChatAttachmentRejection.MessageSpaceExceeded -> {
      val remaining = chatAttachmentSizeText(remainingBytes)
      nativeText("“$fileName” doesn’t fit. This message has $remaining of attachment space left.", fileName, remaining)
    }

    is ChatAttachmentRejection.MessageFull -> {
      nativeText("“$fileName” was skipped. A message can hold $CHAT_COMPOSER_MAX_ATTACHMENTS attachments.", fileName, CHAT_COMPOSER_MAX_ATTACHMENTS)
    }

    ChatAttachmentRejection.NoSlotsLeft -> {
      nativeText("This message already has $CHAT_COMPOSER_MAX_ATTACHMENTS attachments. Remove one to add another.", CHAT_COMPOSER_MAX_ATTACHMENTS)
    }

    is ChatAttachmentRejection.OtherDraftsFull -> {
      nativeText("“$fileName” was skipped. Unsent drafts in other chats are using the attachment space.", fileName)
    }

    is ChatAttachmentRejection.Unreadable -> {
      nativeText("Couldn’t attach “$fileName”. It may be unavailable or an unsupported type.", fileName)
    }

    is ChatAttachmentRejection.FileEmpty -> {
      nativeText("“$fileName” is empty. Choose another file.", fileName)
    }

    is ChatAttachmentRejection.NotEnoughMemory -> {
      nativeText("This phone doesn’t have enough memory to attach “$fileName”. Choose a smaller file.", fileName)
    }

    ChatAttachmentRejection.OriginalFilesMissing -> {
      nativeText("Some files from the original message couldn’t be restored. Add them again before sending.")
    }
  }

/** Rounds down so a stated limit or remaining space is never larger than the enforced one. */
internal fun chatAttachmentSizeText(bytes: Long): String {
  val number =
    NumberFormat.getNumberInstance().apply {
      maximumFractionDigits = 1
      roundingMode = RoundingMode.DOWN
    }
  return if (bytes >= BYTES_PER_MIB) {
    number.format(bytes.toDouble() / BYTES_PER_MIB) + " MiB"
  } else {
    number.format(bytes.coerceAtLeast(0) / BYTES_PER_KIB) + " KiB"
  }
}
