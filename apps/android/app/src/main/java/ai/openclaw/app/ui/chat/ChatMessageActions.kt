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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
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

private enum class SelectionAction {
  Reply,
  CopyMarkdown,
  ReadAloud,
}

private val LocalChatMessageMenu = staticCompositionLocalOf<(() -> Unit)?> { null }

internal fun AnnotatedString.selectedMarkdown(): String {
  val links = getLinkAnnotations(0, length)
  val edges = (spanStyles.flatMap { listOf(it.start, it.end) } + links.flatMap { listOf(it.start, it.end) } + listOf(0, length)).distinct().sorted()
  return edges.zipWithNext().joinToString("") { (start, end) ->
    val styles = spanStyles.filter { it.start <= start && it.end >= end }.map { it.item }
    val link = links.firstOrNull { it.start <= start && it.end >= end }?.item as? LinkAnnotation.Url
    var value = text.substring(start, end)
    if (styles.any { it.fontFamily == FontFamily.Monospace }) value = "`$value`"
    if (styles.any { it.fontWeight?.let { weight -> weight >= FontWeight.SemiBold } == true }) value = "**$value**"
    if (styles.any { it.fontStyle == FontStyle.Italic }) value = "_${value}_"
    if (link != null) value = "[$value](${link.url})"
    value
  }
}

@Composable
internal fun SelectableChatProse(
  enabled: Boolean,
  onReply: (String) -> Unit,
  onRead: ((String) -> Unit)?,
  content: @Composable () -> Unit,
) {
  if (!enabled) {
    content()
    return
  }
  val selection = rememberSelectionState()
  val context = LocalContext.current
  val reply = nativeString("Reply")
  val copyMarkdown = nativeString("Copy as markdown")
  val readAloud = nativeString("Read aloud")
  SelectionContainer(
    selection,
    modifier =
      Modifier.appendTextContextMenuComponents {
        val selected = selection.selectedTexts
        val text = selected.joinToString("\n") { it.text }
        if (text.isNotBlank()) {
          item(key = SelectionAction.Reply, label = reply) {
            close()
            selection.clear()
            onReply(text)
          }
          item(key = SelectionAction.CopyMarkdown, label = copyMarkdown) {
            copyChatText(context, selected.joinToString("\n") { it.selectedMarkdown() })
            close()
            selection.clear()
          }
          if (onRead != null) {
            item(key = SelectionAction.ReadAloud, label = readAloud) {
              close()
              selection.clear()
              onRead(text)
            }
          }
        }
      },
    content = content,
  )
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
  reactionPicker: @Composable () -> Unit = {},
) {
  val context = LocalContext.current
  val tint = ClawTheme.colors.captionColor
  val rowHeight = if (showInlineActions || hasChatMessageInfo(timestampMs, metadata)) 48.dp else 24.dp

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
    val menu = LocalChatMessageMenu.current
    val menuLabel = nativeString("Message actions")
    val trigger =
      if (menu == null) {
        Modifier
      } else {
        Modifier
          .sizeIn(minWidth = 48.dp, minHeight = rowHeight)
          .clickable(role = Role.Button, onClickLabel = menuLabel, onClick = menu)
          .semantics { contentDescription = menuLabel }
      }
    Row(Modifier.weight(1f, fill = false).then(trigger), verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = agentName,
        modifier = Modifier.weight(1f, fill = false),
        style = ClawTheme.type.caption,
        color = tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (menu != null) ClawIcon(ClawIcons.MoreHorizontal, contentDescription = null, size = 16.dp, tint = tint)
    }
    if (hasChatMessageInfo(timestampMs, metadata)) {
      Box(Modifier.padding(horizontal = 5.dp).size(2.dp).background(tint, CircleShape))
      ChatMessageTimestamp(timestampMs, metadata, relative = true, alwaysInteractive = true)
    }
    if (showInlineActions && text.isNotBlank()) {
      action(nativeString("Reply"), ClawIcons.Reply) { onReply(text) }
      action(nativeString("Copy"), ClawIcons.Copy) { copyChatText(context, text) }
      if (onToggleListen != null) {
        if (listenActive) {
          action(nativeString("Stop"), ClawIcons.Stop, onToggleListen)
        } else {
          action(nativeString("Listen"), ClawIcons.Volume, onToggleListen)
        }
      }
    }
    // Always here, so the picker has the same anchor on older replies without a smile and opening it adds nothing to the row.
    Box(Modifier.heightIn(min = rowHeight), contentAlignment = Alignment.Center) {
      if (showInlineActions && onAddReaction != null) action(nativeString("Add reaction"), ClawIcons.Smile, onAddReaction)
      reactionPicker()
    }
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
  selectableProse: Boolean = false,
  infoTimestamp: Long? = null,
  infoMetadata: List<Pair<String, String>> = emptyList(),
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
  val info = remember(infoTimestamp, infoMetadata) { ChatMessageInfoState() }
  val openActions = { launchSheet { actionsOpen = true } }
  val selectLabel = if (selectableProse) nativeString("Select raw text") else nativeString("Select text")
  val messageActions =
    buildList {
      if (hasChatMessageInfo(infoTimestamp, infoMetadata)) {
        add(ClawSheetAction(nativeString("Message info"), ClawIcons.History) { info.open = true })
      }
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
      add(ClawSheetAction(selectLabel, ClawIcons.SelectText) { selectText = true })
      add(ClawSheetAction(nativeString("Share"), ClawIcons.Share) { shareChatMessage(context, text) })
      add(ClawSheetAction(nativeString("Reply"), ClawIcons.Reply) { onReply(text) })
    }

  val menuLabel = nativeString("Message actions")
  val menuGesture =
    if (selectableProse) {
      Modifier.semantics {
        onLongClick(menuLabel) {
          openActions()
          true
        }
      }
    } else {
      Modifier.combinedClickable(onClick = {}, onLongClick = openActions, onLongClickLabel = menuLabel)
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
        }.then(menuGesture),
  ) {
    CompositionLocalProvider(
      LocalChatMessageMenu provides openActions,
      LocalChatMessageInfo provides info.takeIf { hasChatMessageInfo(infoTimestamp, infoMetadata) },
    ) {
      Column { content() }
    }
    // The timestamp carries its own info; a message drawn without one still answers the action.
    if (info.open && info.anchors == 0) ChatMessageInfoOverlay(infoTimestamp, infoMetadata) { info.open = false }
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
      title = selectLabel,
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

internal fun shareChatMessage(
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
