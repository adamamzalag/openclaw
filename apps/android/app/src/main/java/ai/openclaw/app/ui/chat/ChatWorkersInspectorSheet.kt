package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatWorker
import ai.openclaw.app.chat.ChatWorkerMessage
import ai.openclaw.app.chat.ChatWorkerOutput
import ai.openclaw.app.chat.ChatWorkerState
import ai.openclaw.app.chat.ChatWorkerStop
import ai.openclaw.app.chat.ChatWorkers
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppConfirmationDialog
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPrimaryButton
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColor
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.ui.design.statusColorOn
import ai.openclaw.app.ui.relativeSessionTime
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private data class PendingWorkerStop(
  val workerKey: String,
  val runId: String,
  val title: String,
)

/**
 * The open chat's workers, looked at without leaving the chat. Back goes from a worker to the list, then closes the
 * sheet. Only [onOpenThread] changes the chat behind it.
 */
@Composable
internal fun ChatWorkersInspectorSheet(
  controller: ClawSheetController,
  workers: ChatWorkers,
  loading: Boolean,
  loadFailed: Boolean,
  stops: Map<String, ChatWorkerStop>,
  canStop: (ChatWorker) -> Boolean,
  loadOutput: suspend (workerKey: String) -> ChatWorkerOutput,
  onReload: () -> Unit,
  onStop: (worker: ChatWorker, runId: String) -> Unit,
  onOpenThread: (ChatWorker) -> Unit,
) {
  var selectedKey by remember(controller) { mutableStateOf<String?>(null) }
  val selected = workers.all.firstOrNull { it.key == selectedKey }
  ClawSheetContainer(
    controller = controller,
    title = nativeString("Workers").takeIf { selected == null },
    subtitle = workersSummary(workers).takeIf { selected == null },
    scrollable = false,
  ) {
    BackHandler(enabled = selected != null) { selectedKey = null }
    ChatWorkersInspector(
      workers = workers,
      selectedKey = selectedKey,
      loading = loading,
      loadFailed = loadFailed,
      stops = stops,
      canStop = canStop,
      loadOutput = loadOutput,
      onReload = onReload,
      onStop = onStop,
      onOpenThread = onOpenThread,
      onSelect = { selectedKey = it.key },
      onBack = { selectedKey = null },
    )
  }
}

/** The worker list, or one worker. The caller owns the selection; without [onBack] it also draws the way back. */
@Composable
internal fun ChatWorkersInspector(
  workers: ChatWorkers,
  selectedKey: String?,
  loading: Boolean,
  loadFailed: Boolean,
  stops: Map<String, ChatWorkerStop>,
  canStop: (ChatWorker) -> Boolean,
  loadOutput: suspend (workerKey: String) -> ChatWorkerOutput,
  onReload: () -> Unit,
  onStop: (worker: ChatWorker, runId: String) -> Unit,
  onOpenThread: (ChatWorker) -> Unit,
  onSelect: (ChatWorker) -> Unit,
  onBack: (() -> Unit)?,
) {
  var pendingStop by remember { mutableStateOf<PendingWorkerStop?>(null) }
  val listState = rememberLazyListState()
  val selected = workers.all.firstOrNull { it.key == selectedKey }
  if (selected == null) {
    WorkerList(workers, loading, loadFailed, listState, onReload, onSelect)
  } else {
    val title = workerTitle(selected)
    WorkerDetail(
      worker = selected,
      title = title,
      stop = stops[selected.key],
      canStop = canStop(selected),
      loadOutput = loadOutput,
      onBack = onBack,
      onStop = { runId -> pendingStop = PendingWorkerStop(selected.key, runId, title) },
      onOpenThread = { onOpenThread(selected) },
    )
  }
  val pending = pendingStop
  if (pending != null) {
    val target = workers.all.firstOrNull { it.key == pending.workerKey && it.stopRunId == pending.runId && canStop(it) }
    // The question names one run. Once that run ends, or may not be stopped any more, there is nothing left to confirm.
    LaunchedEffect(pending, target == null) {
      if (target == null) pendingStop = null
    }
    if (target != null) {
      AppConfirmationDialog(
        title = nativeString("Stop this worker?"),
        confirmLabel = nativeString("Stop"),
        onConfirm = {
          pendingStop = null
          // Permission can end between this frame and the tap.
          if (canStop(target)) onStop(target, pending.runId)
        },
        onDismiss = { pendingStop = null },
        text = { Text(nativeString("“\$title” stops where it is. This chat and its other workers keep going.", pending.title)) },
      )
    }
  }
}

/** One line for the pill and the sheet header: what is going on now, or else what finished lately. */
@Composable
internal fun workersSummary(workers: ChatWorkers): String? =
  when {
    workers.working > 0 -> nativeString("\$count working", workers.working)
    workers.unlistedActivity -> nativeString("Working")
    workers.paused > 0 -> nativeString("\$count paused", workers.paused)
    workers.recentlyFinished > 0 -> nativeString("\$count finished", workers.recentlyFinished)
    else -> null
  }

/** The number in [workersSummary], when it has one. */
internal fun workersCount(workers: ChatWorkers): Int? =
  when {
    workers.working > 0 -> workers.working
    workers.unlistedActivity -> null
    else -> workers.paused.takeIf { it > 0 } ?: workers.recentlyFinished.takeIf { it > 0 }
  }

@Composable
internal fun workerTitle(worker: ChatWorker): String {
  val unnamed = nativeString("Worker")
  return chatHeaderSessionTitle(worker.session) { unnamed }
}

@Composable
private fun workerStateLabel(state: ChatWorkerState): String =
  when (state) {
    ChatWorkerState.Running -> nativeString("Running")
    ChatWorkerState.Queued -> nativeString("Queued")
    ChatWorkerState.WaitingOnWorkers -> nativeString("Waiting for its workers")
    ChatWorkerState.Paused -> nativeString("Paused")
    ChatWorkerState.Done -> nativeString("Done")
    ChatWorkerState.Failed -> nativeString("Failed")
    ChatWorkerState.Stopped -> nativeString("Stopped")
    ChatWorkerState.TimedOut -> nativeString("Timed out")
    ChatWorkerState.Interrupted -> nativeString("Interrupted")
    ChatWorkerState.Idle -> nativeString("Idle")
  }

@Composable
internal fun workerStatusLine(worker: ChatWorker): String {
  val label = workerStateLabel(worker.state)
  val since = (if (worker.state.unfinished) worker.session.startedAt else worker.finishedAtMs) ?: return label
  return nativeString("\$state · \$time", label, relativeSessionTime(since))
}

private fun workerActivity(worker: ChatWorker): String? {
  val session = worker.session
  val failure = session.lastRunError.takeIf { worker.state == ChatWorkerState.Failed || worker.state == ChatWorkerState.TimedOut }
  return listOf(failure, session.observerDigest?.headline, session.agentStatus?.note, session.swarmLog)
    .firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
}

@Composable
private fun WorkerList(
  workers: ChatWorkers,
  loading: Boolean,
  loadFailed: Boolean,
  listState: LazyListState,
  onReload: () -> Unit,
  onSelect: (ChatWorker) -> Unit,
) {
  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxWidth().testTag("chat-workers-list"),
    contentPadding = PaddingValues(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    // The chat reports background work that the finished read did not list.
    val unlisted = workers.unlistedActivity && !loading
    if (loadFailed || unlisted) {
      item("failed") {
        Column(verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
          WorkerNote(if (loadFailed) nativeString("Couldn’t load every worker. Check your connection, then try again.") else nativeString("Work is still running for this chat, but it isn’t listed yet."), problem = loadFailed)
          ClawSecondaryButton(nativeString("Try again"), onReload, Modifier.fillMaxWidth(), enabled = !loading)
        }
      }
    }
    if (workers.all.isEmpty() && !loadFailed && !unlisted) {
      item("empty") {
        WorkerNote(if (loading) nativeString("Loading workers…") else nativeString("No workers in this chat."))
      }
    }
    workerGroup(workers.unfinished, nativeString("Active"), onSelect)
    workerGroup(workers.finished, nativeString("Finished"), onSelect)
  }
}

private fun LazyListScope.workerGroup(
  group: List<ChatWorker>,
  header: String,
  onSelect: (ChatWorker) -> Unit,
) {
  if (group.isEmpty()) return
  item(key = if (group.first().state.unfinished) "header:active" else "header:finished") {
    Text(
      text = header,
      modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
      style = ClawTheme.type.sectionQuiet,
      color = ClawTheme.colors.captionColor,
    )
  }
  items(group, key = { "worker:${it.key}" }) { worker ->
    ClawGroupedCard {
      ClawGroupedRow(
        title = workerTitle(worker),
        subtitle = listOfNotNull(workerStatusLine(worker), workerActivity(worker)).joinToString("\n"),
        titleMaxLines = 2,
        leading = { WorkerMarker(worker.state) },
        onClick = { onSelect(worker) },
      )
    }
  }
}

/** The state is always spelled out beside the marker, so the marker stays silent. */
@Composable
private fun WorkerMarker(state: ChatWorkerState) {
  val surface = ClawTheme.colors.surface
  when (state) {
    ChatWorkerState.Running, ChatWorkerState.Queued, ChatWorkerState.WaitingOnWorkers -> {
      CircularProgressIndicator(
        modifier = Modifier.size(16.dp).clearAndSetSemantics { },
        color = ClawTheme.colors.selectionMarker,
        strokeWidth = 1.67.dp,
        trackColor = Color.Transparent,
      )
    }

    ChatWorkerState.Paused -> {
      ClawIcon(ChatIcons.Pause, contentDescription = null, tint = ClawTheme.colors.captionColorOn(surface), size = 16.dp)
    }

    ChatWorkerState.Done -> {
      ClawIcon(ClawIcons.Check, contentDescription = null, tint = ClawTheme.colors.success, size = 16.dp)
    }

    ChatWorkerState.Failed, ChatWorkerState.TimedOut, ChatWorkerState.Interrupted -> {
      ClawIcon(ClawIcons.AlertCircle, contentDescription = null, tint = ClawTheme.colors.statusColorOn(ClawTheme.colors.danger, surface), size = 16.dp)
    }

    ChatWorkerState.Stopped, ChatWorkerState.Idle -> {
      ClawIcon(ClawIcons.Stop, contentDescription = null, tint = ClawTheme.colors.captionColorOn(surface), size = 16.dp)
    }
  }
}

@Composable
private fun WorkerDetail(
  worker: ChatWorker,
  title: String,
  stop: ChatWorkerStop?,
  canStop: Boolean,
  loadOutput: suspend (workerKey: String) -> ChatWorkerOutput,
  onBack: (() -> Unit)?,
  onStop: (runId: String) -> Unit,
  onOpenThread: () -> Unit,
) {
  var output by remember(worker.key) { mutableStateOf<ChatWorkerOutput>(ChatWorkerOutput.Loading) }
  // Row events mark new activity; the transcript itself is only read while someone looks at it.
  LaunchedEffect(worker.key, worker.state, worker.session.updatedAtMs, worker.session.lastActivityAt) {
    val next = loadOutput(worker.key)
    // A failed re-read keeps what is already on screen.
    if (next !is ChatWorkerOutput.Unavailable || output !is ChatWorkerOutput.Loaded) output = next
  }
  Column(Modifier.fillMaxWidth().testTag("chat-worker-detail")) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else ClawTheme.spacing.xs, end = 20.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      onBack?.let { ClawIconButton(ClawIcons.ArrowLeft, nativeString("Back to workers"), it) }
      Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
        Text(title, style = ClawTheme.type.title, color = ClawTheme.colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
          text = workerStatusLine(worker),
          modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
          style = ClawTheme.type.rowCaption,
          color = ClawTheme.colors.captionColor,
        )
      }
    }
    Column(
      modifier =
        Modifier
          .weight(1f, fill = false)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
    ) {
      workerActivity(worker)?.let { activity ->
        ClawGroupedCard(header = nativeString("Activity")) { WorkerText(activity) }
      }
      WorkerOutput(output)
    }
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
      verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    ) {
      WorkerStopControl(worker, stop, canStop, onStop)
      ClawPrimaryButton(
        text = nativeString("Open full thread"),
        onClick = onOpenThread,
        modifier = Modifier.fillMaxWidth().heightIn(min = ClawTheme.spacing.touchTarget),
        icon = ClawIcons.ExternalLink,
      )
    }
  }
}

@Composable
private fun WorkerStopControl(
  worker: ChatWorker,
  stop: ChatWorkerStop?,
  canStop: Boolean,
  onStop: (runId: String) -> Unit,
) {
  if (!worker.state.working) return
  val runId = worker.stopRunId
  val current = stop?.takeIf { it.runId == runId }
  when {
    !canStop -> {
      WorkerNote(nativeString("You can watch this worker but not stop it."))
    }

    // Several runs, or only its own workers: stopping "it" would not name one run.
    runId == null -> {
      WorkerNote(nativeString("Open the full thread to stop this worker."))
    }

    else -> {
      if (current?.failed == true) WorkerNote(nativeString("Couldn’t stop this worker. Try again."), problem = true)
      val stopping = current != null && !current.failed
      ClawSecondaryButton(
        text = if (stopping) nativeString("Stopping…") else nativeString("Stop"),
        onClick = { onStop(runId) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !stopping,
        icon = ClawIcons.Stop,
      )
    }
  }
}

@Composable
private fun WorkerOutput(output: ChatWorkerOutput) {
  when (output) {
    ChatWorkerOutput.Loading -> {
      WorkerNote(nativeString("Loading messages…"))
    }

    ChatWorkerOutput.Unavailable -> {
      WorkerNote(nativeString("Messages aren’t available here. Open the full thread to read them."))
    }

    is ChatWorkerOutput.Loaded -> {
      if (output.messages.isEmpty()) {
        WorkerNote(nativeString("No messages yet."))
      } else {
        ClawGroupedCard(header = nativeString("Latest messages")) {
          output.messages.forEach { WorkerMessage(it) }
        }
      }
    }
  }
}

@Composable
private fun WorkerMessage(message: ChatWorkerMessage) {
  val surface = ClawTheme.colors.surface
  val role =
    when (message.role) {
      "user" -> nativeString("Task")
      "tool" -> nativeString("Tool")
      else -> nativeString("Worker")
    }
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(role, style = ClawTheme.type.caption, color = ClawTheme.colors.captionColorOn(surface))
    if (message.role == "tool") {
      Text(message.text, style = ClawTheme.type.rowCaption, color = ClawTheme.colors.captionColorOn(surface), maxLines = 3, overflow = TextOverflow.Ellipsis)
    } else {
      CompositionLocalProvider(LocalChatMarkdownSurface provides surface) {
        ChatMarkdown(text = message.text, textColor = ClawTheme.colors.text)
      }
    }
  }
}

@Composable
private fun WorkerText(text: String) {
  Text(text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = ClawTheme.type.body, color = ClawTheme.colors.text)
}

@Composable
private fun WorkerNote(
  text: String,
  problem: Boolean = false,
) {
  val surface = ClawTheme.colors.sheetBackground
  Text(
    text = text,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    style = ClawTheme.type.rowCaption,
    color = if (problem) ClawTheme.colors.statusColorOn(ClawTheme.colors.danger, surface) else ClawTheme.colors.captionColorOn(surface),
  )
}
