package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatReactionSummary
import ai.openclaw.app.chat.isReactionEmoji
import ai.openclaw.app.i18n.nativeStringResource
import ai.openclaw.app.ui.AppModalBottomSheet
import ai.openclaw.app.ui.design.ClawIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineStrongOn
import ai.openclaw.app.ui.design.tabularNumerals
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private val quickReactions = listOf("👍", "❤️", "🎉", "👀", "🚀", "😂")

@Composable
internal fun ChatMessageReactions(
  reactions: List<ChatReactionSummary>,
  viewerId: String?,
  onReact: ((String, Boolean) -> Unit)?,
  onAddReaction: (() -> Unit)?,
) {
  if (reactions.isEmpty()) return
  val you = nativeStringResource("You")
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
  ) {
    reactions.forEach { reaction ->
      val own = reaction.identities.any { it.id == viewerId }
      val names = reaction.identities.map { if (it.id == viewerId) you else it.label ?: it.id }.sortedByDescending { it == you }
      val shown = names.take(3).joinToString(", ")
      val reactorNames = if (names.size > 3) nativeStringResource("\$names and \$count others", shown, names.size - 3) else shown
      val reactors = nativeStringResource("\$names reacted with \$emoji", reactorNames, reaction.emoji)
      val description = nativeStringResource("\$emoji \$count. \$reactors", reaction.emoji, reaction.count, reactors)
      ReactionChip(
        text = nativeStringResource("\$emoji \$count", reaction.emoji, reaction.count),
        own = own,
        modifier =
          Modifier.semantics {
            contentDescription = description
            selected = own
          },
        onClick = onReact?.let { react -> { react(reaction.emoji, own) } },
      )
    }
    onAddReaction?.let {
      ClawIconButton(ClawIcons.Smile, nativeStringResource("Add reaction"), it)
    }
  }
}

/** Your own reaction reads as a stronger outline, not as an alert color. */
@Composable
private fun ReactionChip(
  text: String,
  own: Boolean,
  onClick: (() -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val colors = ClawTheme.colors
  Surface(
    modifier = if (onClick == null) modifier else modifier.selectable(selected = own, role = Role.Button, onClick = onClick),
    shape = RoundedCornerShape(ClawTheme.radii.pill),
    color = if (own) colors.fill else Color.Transparent,
    contentColor = if (own) colors.text else colors.captionColorOn(colors.canvas),
    border = BorderStroke(1.dp, if (own) colors.captionColorOn(colors.canvas) else colors.hairlineStrongOn(colors.canvas)),
  ) {
    Text(
      text = text,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      style = ClawTheme.type.caption.tabularNumerals(),
      maxLines = 1,
    )
  }
}

internal fun activeReactionEmoji(
  reactions: List<ChatReactionSummary>,
  viewerId: String?,
): Set<String> = reactions.filter { reaction -> reaction.identities.any { it.id == viewerId } }.map { it.emoji }.toSet()

/** Over its trigger when that fits, otherwise under it, and always clear of the edges, system bars and keyboard. */
internal data class ChatOverlayPosition(
  val gap: Int,
  val margin: Int,
  val statusBar: Int,
  val safeBottom: Int,
) : PopupPositionProvider {
  /** The tallest content that still fits between the status bar and the keyboard; anything longer has to scroll. */
  val maxContentHeight: Int get() = (safeBottom - statusBar - margin * 2).coerceAtLeast(0)

  override fun calculatePosition(
    anchorBounds: IntRect,
    windowSize: IntSize,
    layoutDirection: LayoutDirection,
    popupContentSize: IntSize,
  ): IntOffset {
    val highest = statusBar + margin
    val lowest = minOf(windowSize.height, safeBottom) - margin - popupContentSize.height
    val left = anchorBounds.center.x - popupContentSize.width / 2
    val above = anchorBounds.top - gap - popupContentSize.height
    val top = if (above >= highest) above else anchorBounds.bottom + gap
    return IntOffset(
      left.coerceIn(margin, (windowSize.width - margin - popupContentSize.width).coerceAtLeast(margin)),
      top.coerceIn(highest, lowest.coerceAtLeast(highest)),
    )
  }
}

/**
 * Floats [content] by the layout that encloses it. A popup still counts as a child there, so call this from a permanent
 * Box around the trigger, never from a spaced Column or Row: that is what keeps the transcript from moving.
 */
@Composable
internal fun ChatAnchoredOverlay(
  title: String,
  shape: Shape,
  onDismiss: () -> Unit,
  content: @Composable () -> Unit,
) {
  val density = LocalDensity.current
  val bottomInset = maxOf(WindowInsets.ime.getBottom(density), WindowInsets.navigationBars.getBottom(density))
  val rootHeight = LocalView.current.rootView.height
  val position =
    with(density) {
      ChatOverlayPosition(
        gap = 4.dp.roundToPx(),
        margin = 8.dp.roundToPx(),
        statusBar = WindowInsets.statusBars.getTop(this),
        safeBottom = if (rootHeight > 0) rootHeight - bottomInset else Int.MAX_VALUE,
      )
    }
  val configuration = LocalConfiguration.current
  Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = ChatOverlayProperties) {
    // A popup window starts over from the device's text size and language; the conversation's own still apply.
    CompositionLocalProvider(LocalDensity provides density, LocalConfiguration provides configuration) {
      Surface(
        // Placement can only move the overlay, so its height has to fit the safe area first.
        modifier = Modifier.heightIn(max = with(density) { position.maxContentHeight.toDp() }).semantics { paneTitle = title },
        shape = shape,
        color = ClawTheme.colors.surfaceRaised,
        contentColor = ClawTheme.colors.text,
        border = BorderStroke(1.dp, ClawTheme.colors.hairlineStrongOn(ClawTheme.colors.surfaceRaised)),
        shadowElevation = 4.dp,
        content = content,
      )
    }
  }
}

// Focusable for Back, TalkBack and outside taps, but not an input target: taking the keyboard
// away from the draft would resize the conversation behind the overlay.
private val ChatOverlayProperties =
  PopupProperties(flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)

@Composable
private fun QuickReaction(
  emoji: String,
  own: Boolean,
  select: (String) -> Unit,
) {
  Surface(
    onClick = { select(emoji) },
    modifier = Modifier.size(48.dp).semantics { selected = own },
    shape = CircleShape,
    color = if (own) ClawTheme.colors.fill else Color.Transparent,
    border = if (own) BorderStroke(1.dp, ClawTheme.colors.text) else null,
  ) {
    Box(contentAlignment = Alignment.Center) { Text(emoji, fontSize = 24.sp) }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatReactionPicker(
  reactions: List<ChatReactionSummary>,
  viewerId: String?,
  onDismiss: () -> Unit,
  onSelect: (String, Boolean) -> Unit,
) {
  var custom by remember { mutableStateOf(false) }
  var value by remember { mutableStateOf(TextFieldValue()) }
  var invalid by remember { mutableStateOf(false) }
  val focusRequester = remember { FocusRequester() }
  val activeEmoji = activeReactionEmoji(reactions, viewerId)
  val select: (String) -> Unit = { emoji -> onSelect(emoji, emoji in activeEmoji) }
  val applyCustom: () -> Unit = {
    if (value.composition == null) {
      val emoji = value.text.trim()
      if (isReactionEmoji(emoji)) select(emoji) else invalid = emoji.isNotEmpty()
    }
  }
  val configuration = LocalConfiguration.current
  if (!custom && configuration.screenWidthDp >= 360 && configuration.screenHeightDp >= 240 && LocalDensity.current.fontScale <= 1.4f) {
    val label = nativeStringResource("Quick reactions")
    ChatAnchoredOverlay(title = label, shape = RoundedCornerShape(32.dp), onDismiss = onDismiss) {
      Row(Modifier.padding(4.dp).semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
        quickReactions.forEach { QuickReaction(it, it in activeEmoji, select) }
        ClawIconButton(ClawIcons.MoreHorizontal, nativeStringResource("More…"), { custom = true })
      }
    }
    return
  }
  LaunchedEffect(custom) {
    if (custom) focusRequester.requestFocus()
  }
  AppModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = ClawTheme.colors.surface,
    contentColor = ClawTheme.colors.text,
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(if (custom) nativeStringResource("Add reaction") else nativeStringResource("Quick reactions"), style = ClawTheme.type.title)
      if (custom) {
        TextButton(onClick = {
          custom = false
          value = TextFieldValue()
          invalid = false
        }) { Text(nativeStringResource("Back to quick reactions")) }
        OutlinedTextField(
          value = value,
          onValueChange = { next ->
            value = next
            invalid = false
            // Commit the IME's completed emoji, never an intermediate composition.
            val emoji = next.text.trim()
            if (next.composition == null && isReactionEmoji(emoji)) select(emoji)
          },
          modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
          label = { Text(nativeStringResource("Emoji")) },
          placeholder = { Text(nativeStringResource("Any emoji")) },
          supportingText = { Text(if (invalid) nativeStringResource("Reactions are a single emoji.") else nativeStringResource("Type or paste an emoji.")) },
          isError = invalid,
          singleLine = true,
          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
          keyboardActions = KeyboardActions(onDone = { applyCustom() }),
        )
        TextButton(onClick = applyCustom, modifier = Modifier.align(Alignment.End)) { Text(nativeStringResource("Add reaction")) }
      } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          quickReactions.forEach { QuickReaction(it, it in activeEmoji, select) }
        }
        TextButton(onClick = { custom = true }) { Text(nativeStringResource("More…")) }
      }
    }
  }
}
