package ai.openclaw.app.ui.chat

import ai.openclaw.app.R
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppAlertDialog
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.rememberClawSheetController
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.first

internal fun chatMessagePlainText(content: List<ChatMessageContent>): String =
  content
    .asSequence()
    .filter { it.type == "text" }
    .mapNotNull(ChatMessageContent::text)
    .filter(String::isNotBlank)
    .joinToString("\n\n")

internal fun quoteChatMessage(text: String): String {
  val quoted =
    text
      .lineSequence()
      .joinToString("\n") { line -> if (line.isEmpty()) ">" else "> $line" }
  return nativeString("\$quoted\n\n", quoted)
}

@Composable
internal fun ChatAssistantFooter(
  agentName: String,
  showInlineActions: Boolean = true,
  timestampMs: Long?,
  metadata: List<Pair<String, String>>,
  text: String,
  onReply: (String) -> Unit,
  onToggleListen: (() -> Unit)?,
  listenActive: Boolean,
  onAddReaction: (() -> Unit)?,
) {
  val context = LocalContext.current
  val tint = ClawTheme.colors.captionColor

  @Composable
  fun action(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
  ) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
      ClawIcon(icon, contentDescription = label, size = 16.dp, tint = tint)
    }
  }

  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(
      text = agentName,
      modifier = Modifier.weight(1f, fill = false),
      style = ClawTheme.type.caption,
      color = tint,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    if (timestampMs != null) {
      Box(Modifier.padding(horizontal = 5.dp).size(2.dp).background(tint, CircleShape))
      ChatMessageTimestamp(timestampMs, metadata, relative = true, compact = !showInlineActions)
    }
    if (!showInlineActions) return@Row
    if (text.isNotBlank()) {
      action(nativeString("Reply"), ClawIcons.Reply) { onReply(quoteChatMessage(text)) }
      action(nativeString("Copy"), ClawIcons.Copy) { copyChatText(context, text) }
      if (onToggleListen != null) {
        if (listenActive) {
          action(nativeString("Stop"), ClawIcons.Stop, onToggleListen)
        } else {
          action(nativeString("Listen"), ClawIcons.Volume, onToggleListen)
        }
      }
    }
    if (onAddReaction != null) action(nativeString("Add reaction"), ClawIcons.Smile, onAddReaction)
  }
}

/** Long-press message actions shared by the full Chat tab and compact chat sheet. */
@Composable
internal fun ChatMessageActionHost(
  text: String,
  onReply: (String) -> Unit,
  modifier: Modifier = Modifier,
  showSessionActions: Boolean = false,
  onRewind: (() -> Unit)? = null,
  onRetry: (() -> Unit)? = null,
  onFork: (() -> Unit)? = null,
  enabled: Boolean = true,
  listenActive: Boolean = false,
  onToggleListen: (() -> Unit)? = null,
  onAddReaction: (() -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  if (!enabled || (text.isBlank() && !showSessionActions && onAddReaction == null)) {
    Box(modifier = modifier) { content() }
    return
  }

  val context = LocalContext.current
  val launchSheet = rememberChatSheetLauncher()
  var actionsOpen by remember { mutableStateOf(false) }
  var selectText by remember { mutableStateOf(false) }
  val messageActions =
    buildList {
      onAddReaction?.let { add(ClawSheetAction(nativeString("Add reaction"), ClawIcons.Smile, onAction = it)) }
      if (text.isBlank()) return@buildList
      onToggleListen?.let {
        add(
          if (listenActive) {
            ClawSheetAction(nativeString("Stop"), ClawIcons.Stop, onAction = it)
          } else {
            ClawSheetAction(nativeString("Listen"), ClawIcons.Volume, onAction = it)
          },
        )
      }
      add(ClawSheetAction(nativeString("Copy"), ClawIcons.Copy) { copyChatText(context, text) })
      add(ClawSheetAction(nativeString("Select text"), ClawIcons.SelectText) { selectText = true })
      add(ClawSheetAction(nativeString("Share"), ClawIcons.Share) { shareChatMessage(context, text) })
      add(ClawSheetAction(nativeString("Reply"), ClawIcons.Reply) { onReply(quoteChatMessage(text)) })
    }

  Box(
    modifier =
      modifier
        .semantics {
          customActions =
            messageActions.map { action ->
              CustomAccessibilityAction(action.label) {
                action.onAction()
                true
              }
            }
        }.combinedClickable(
          onClick = {},
          onLongClick = { launchSheet { actionsOpen = true } },
          onLongClickLabel = nativeString("Message actions"),
        ),
  ) {
    content()
    if (actionsOpen) {
      ClawActionSheet(
        controller = rememberOpenChatSheet { actionsOpen = false },
        title = nativeString("Message actions"),
        groups =
          listOf(
            buildList {
              if (!showSessionActions) return@buildList
              // Rewind already returns the prompt to the composer; the leading item names that use.
              onRewind?.let { add(ClawSheetAction(nativeString("Edit & resend"), ClawIcons.Pencil, onAction = it)) }
              onRetry?.let { add(ClawSheetAction(nativeString("Retry"), ClawIcons.Refresh, onAction = it)) }
            },
            messageActions,
            buildList {
              if (!showSessionActions) return@buildList
              onRewind?.let { add(ClawSheetAction(nativeString("Rewind to here"), ClawIcons.History, onAction = it)) }
              onFork?.let { add(ClawSheetAction(nativeString("Fork from here"), ClawIcons.Fork, onAction = it)) }
            },
          ),
      )
    }
  }

  if (selectText) {
    ChatTextReaderDialog(
      text = text,
      title = nativeString("Select text"),
      dismissLabel = nativeString("Done"),
      onDismiss = { selectText = false },
    )
  }
}

/** Mounted only while wanted, so the messages in a transcript do not each watch the window. */
@Composable
internal fun rememberOpenChatSheet(onClosed: () -> Unit): ClawSheetController {
  val sheet = rememberClawSheetController()
  LaunchedEffect(sheet) {
    if (sheet.openWhenReady()) snapshotFlow { sheet.isOpen }.first { !it }
    onClosed()
  }
  return sheet
}

@Composable
internal fun ChatTextReaderDialog(
  text: String,
  title: String,
  dismissLabel: String,
  onDismiss: () -> Unit,
  onCopy: (() -> Unit)? = null,
) {
  val colors = ClawTheme.colors
  val body = ClawTheme.type.body
  val fontSizePx = with(LocalDensity.current) { body.fontSize.toPx() }
  val lineHeightPx = with(LocalDensity.current) { body.lineHeight.roundToPx() }
  val pages = remember(text) { chatTextLayoutRanges(text) }
  var page by remember(text) { mutableIntStateOf(0) }
  val pageText = remember(text, page) { text.substring(pages[page]) }
  AppAlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        key(text, page) {
          AndroidView(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 400.dp),
            factory = { context ->
              TextView(context).apply {
                gravity = Gravity.TOP or Gravity.START
                typeface = resources.getFont(R.font.manrope_500_medium)
                includeFontPadding = false
                isVerticalScrollBarEnabled = true
                setHorizontallyScrolling(false)
                setTextIsSelectable(true)
                this.text = pageText
              }
            },
            update = { view ->
              view.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSizePx)
              view.setLineHeight(lineHeightPx)
              view.setTextColor(colors.text.toArgb())
              view.highlightColor = colors.text.copy(alpha = 0.22f).toArgb()
            },
          )
        }
        if (pages.size > 1) {
          val pageNumber = page + 1
          val pageCount = pages.size
          Text(nativeString("Page \$pageNumber of \$pageCount · Select text on this page", pageNumber, pageCount), style = ClawTheme.type.caption)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ClawIconButton(ChatIcons.ChevronFirst, nativeString("First page"), { page = 0 }, enabled = page > 0)
            ClawIconButton(ChatIcons.ChevronLeft, nativeString("Previous page"), { page = (page - 1).coerceAtLeast(0) }, enabled = page > 0)
            ClawIconButton(ClawIcons.ChevronRight, nativeString("Next page"), { page = (page + 1).coerceAtMost(pages.lastIndex) }, enabled = page < pages.lastIndex)
            ClawIconButton(ChatIcons.ChevronLast, nativeString("Last page"), { page = pages.lastIndex }, enabled = page < pages.lastIndex)
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    dismissButton = onCopy?.let { copy -> { TextButton(onClick = copy) { Text(nativeString("Copy")) } } },
  )
}

internal fun copyChatText(
  context: Context,
  text: String,
) {
  val clipboard = context.getSystemService(ClipboardManager::class.java)
  clipboard.setPrimaryClip(ClipData.newPlainText("OpenClaw text", text))
  Toast.makeText(context, nativeString("Text copied"), Toast.LENGTH_SHORT).show()
}

private fun shareChatMessage(
  context: Context,
  text: String,
) {
  val sendIntent =
    Intent(Intent.ACTION_SEND)
      .setType("text/plain")
      .putExtra(Intent.EXTRA_TEXT, text)
  val chooser = Intent.createChooser(sendIntent, nativeString("Share message"))
  if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  runCatching { context.startActivity(chooser) }
    .onFailure {
      Toast.makeText(context, nativeString("No app can share this message"), Toast.LENGTH_SHORT).show()
    }
}
