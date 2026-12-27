package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelGateway
import ai.openclaw.app.chat.ChatPanelTarget
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.ChatIcons
import ai.openclaw.app.ui.chat.ChatMarkdown
import ai.openclaw.app.ui.chat.LocalChatMarkdownSurface
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawTextField
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.sheetBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** The Gateway's own side chat for this chat: it is stored there, and none of it enters the transcript. */
@Composable
internal fun ChatSideChatPanel(
  model: ChatSideChatModel,
  target: ChatPanelTarget,
  gateway: ChatPanelGateway,
  canReset: Boolean,
  isCurrent: () -> Boolean,
) {
  LaunchedEffect(target) { model.exchanges.read { gateway.sideChat(target) } }
  val exchanges = model.exchanges.value.orEmpty()
  val pending = model.pending
  val listState = rememberLazyListState()
  LaunchedEffect(exchanges.size, pending?.askId) {
    val last = listState.layoutInfo.totalItemsCount - 1
    if (last >= 0) listState.scrollToItem(last)
  }
  Column(Modifier.fillMaxSize()) {
    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("chat-side-chat"),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = ClawTheme.spacing.xs),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
    ) {
      if (exchanges.isEmpty() && pending == null) {
        item("empty") {
          Text(
            when {
              model.exchanges.failed -> nativeString("Couldn’t load the side chat. Check your connection, then try again.")
              model.exchanges.value == null -> nativeString("Loading side chat…")
              else -> nativeString("Ask about this chat without adding to it.")
            },
            style = ClawTheme.type.body,
            color = ClawTheme.colors.textMuted,
          )
        }
      }
      itemsIndexed(exchanges, key = { index, exchange -> "$index:${exchange.atMs}" }) { _, exchange ->
        Column(verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
          SideQuestion(exchange.question)
          CompositionLocalProvider(LocalChatMarkdownSurface provides ClawTheme.colors.sheetBackground) {
            ChatMarkdown(text = exchange.answer, textColor = ClawTheme.colors.text)
          }
        }
      }
      if (pending != null) {
        item("pending") {
          Column(verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
            SideQuestion(pending.text)
            Text(if (pending.stopping) nativeString("Stopping…") else nativeString("Answering…"), style = ClawTheme.type.rowCaption, color = ClawTheme.colors.textMuted)
          }
        }
      }
      if (model.failed) {
        item("failed") { Text(nativeString("The side chat couldn’t finish that. Try again."), style = ClawTheme.type.rowCaption, color = ClawTheme.colors.danger) }
      }
      if (canReset && pending == null && exchanges.isNotEmpty()) {
        item("clear") { ClawSecondaryButton(nativeString("Clear side chat"), { model.clear(gateway, target, isCurrent) }, Modifier.fillMaxWidth()) }
      }
    }
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = ClawTheme.spacing.sm, end = ClawTheme.spacing.xs, top = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ClawTextField(
        value = model.draft,
        onValueChange = model::edit,
        placeholder = nativeString("Ask the side chat"),
        modifier = Modifier.weight(1f).testTag("chat-side-chat-input"),
        maxLines = 4,
      )
      if (pending != null && canReset) {
        ClawPlainIconButton(ClawIcons.Stop, nativeString("Stop answering"), { model.stop(gateway, target, isCurrent) }, enabled = !pending.stopping)
      } else {
        ClawPlainIconButton(ChatIcons.Send, nativeString("Ask"), { model.ask(gateway, target, isCurrent) }, enabled = pending == null && model.draft.isNotBlank())
      }
    }
  }
}

@Composable
private fun SideQuestion(text: String) {
  Text(
    text = text,
    modifier = Modifier.clip(RoundedCornerShape(ClawTheme.radii.row)).background(ClawTheme.colors.fill).padding(horizontal = 12.dp, vertical = 8.dp),
    style = ClawTheme.type.body,
    color = ClawTheme.colors.text,
  )
}
