package ai.openclaw.app.ui.design

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppModalBottomSheet
import ai.openclaw.app.ui.FoldAwareSheetState
import ai.openclaw.app.ui.WindowDisplayFeatureSnapshot
import ai.openclaw.app.ui.foldAwareSheet
import ai.openclaw.app.ui.rememberWindowDisplayFeatureState
import android.app.Activity
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal val LocalClawSheetOnCancel = compositionLocalOf<(() -> Unit)?> { null }

internal val ClawColors.sheetBackground: Color
  get() = if (isDark) surfaceRaised else canvas

/** Selected chips and the sheet's Done action, as painted over the sheet. */
internal val ClawColors.sheetSelection: Color
  get() = selectionRaised.compositeOver(sheetBackground)

@Stable
internal class ClawSheetController(
  private val activity: Activity?,
  private val host: View,
  private val lifecycle: Lifecycle,
) {
  internal var opening by mutableStateOf<FoldAwareSheetState?>(null)
    private set
  private var features by mutableStateOf(WindowDisplayFeatureSnapshot())

  val isOpen: Boolean
    get() = opening != null

  /** For a sheet mounted only while it is wanted, which has to hear about the window's folds first. */
  suspend fun openWhenReady(): Boolean {
    snapshotFlow { features.ready }.first { it }
    return open()
  }

  fun open(): Boolean {
    if (opening != null) return true
    var next: FoldAwareSheetState? = null
    next =
      FoldAwareSheetState(activity, host, lifecycle) {
        host.post { if (opening === next) opening = null }
      }
    next.publishFeatures(features)
    if (!next.canOpen()) return false
    opening = next
    return true
  }

  fun close() {
    opening?.let(::retire)
  }

  internal fun retire(expected: FoldAwareSheetState) {
    expected.revoke()
    if (opening === expected) opening = null
  }

  internal fun publishFeatures(next: WindowDisplayFeatureSnapshot) {
    features = next
    opening?.publishFeatures(next)
  }
}

@Composable
internal fun rememberClawSheetController(): ClawSheetController {
  val activity = LocalActivity.current
  val host = LocalView.current
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val controller = remember(activity, host, lifecycle) { ClawSheetController(activity, host, lifecycle) }
  val features by rememberWindowDisplayFeatureState(controller::publishFeatures)
  DisposableEffect(controller) {
    controller.publishFeatures(features)
    onDispose { controller.close() }
  }
  return controller
}

/** One sheet shared by everything that can ask for it. [shown] is the latest request while its sheet is open. */
@Stable
internal class ClawSheetRequests<T : Any>(
  val controller: ClawSheetController,
) {
  private var requested by mutableStateOf<T?>(null)

  val shown: T?
    get() = requested?.takeIf { controller.isOpen }

  fun show(next: T) {
    controller.close()
    requested = next.takeIf { controller.open() }
  }
}

@Composable
internal fun <T : Any> rememberClawSheetRequests(): ClawSheetRequests<T> {
  val controller = rememberClawSheetController()
  return remember(controller) { ClawSheetRequests(controller) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class ClawSheetScope(
  private val onDismiss: () -> Unit,
  private val geometry: FoldAwareSheetState,
  private val sheetState: SheetState,
  private val coroutineScope: CoroutineScope,
) {
  var closing = false
    private set

  fun update(action: () -> Unit) {
    if (!closing && geometry.refresh()) action()
  }

  fun finish(action: () -> Unit = {}) =
    update {
      closing = true
      action()
      // A replacement sheet may have retired this one synchronously.
      if (geometry.revoked) return@update
      coroutineScope.launch {
        try {
          sheetState.hide()
        } finally {
          onDismiss()
        }
      }
    }
}

@Immutable
internal data class ClawSheetReset(
  val label: String,
  val enabled: Boolean = true,
  val onReset: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClawSheetContainer(
  controller: ClawSheetController,
  modifier: Modifier = Modifier,
  title: String? = null,
  subtitle: String? = null,
  reset: ClawSheetReset? = null,
  doneLabel: String? = null,
  scrollable: Boolean = true,
  content: @Composable ColumnScope.(ClawSheetScope) -> Unit,
) {
  val geometry = controller.opening ?: return
  val onCancel = LocalClawSheetOnCancel.current
  ClawSheetContainer(
    geometry = geometry,
    onDismissRequest = { controller.retire(geometry) },
    onCancel =
      onCancel?.let { restore ->
        {
          if (controller.opening === geometry && !geometry.revoked) {
            controller.retire(geometry)
            restore()
          }
        }
      },
    modifier = modifier,
    title = title,
    subtitle = subtitle,
    reset = reset,
    doneLabel = doneLabel,
    scrollable = scrollable,
    content = content,
  )
}

/** Pickers which already own a session-bound fold lease use it for the sheet too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClawSheetContainer(
  geometry: FoldAwareSheetState,
  onDismissRequest: () -> Unit,
  onCancel: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  title: String? = null,
  subtitle: String? = null,
  reset: ClawSheetReset? = null,
  doneLabel: String? = null,
  scrollable: Boolean = true,
  content: @Composable ColumnScope.(ClawSheetScope) -> Unit,
) {
  key(geometry) {
    val colors = ClawTheme.colors
    val hostHaptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val sheet =
      remember(geometry, sheetState, coroutineScope) {
        ClawSheetScope(onDismissRequest, geometry, sheetState, coroutineScope)
      }
    val dismissed = { if (!sheet.closing && onCancel != null) onCancel() else onDismissRequest() }
    // Same ending as a swipe or Back. It never waits for the pane to settle, so a keyboard that is
    // still moving cannot swallow the tap.
    val close: () -> Unit = {
      coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) dismissed() }
    }
    CompositionLocalProvider(LocalTonalElevationEnabled provides false) {
      AppModalBottomSheet(
        onDismissRequest = dismissed,
        sheetState = sheetState,
        containerColor = colors.sheetBackground,
        contentColor = colors.text,
        modifier = modifier.foldAwareSheet(geometry),
        shape = RoundedCornerShape(topStart = ClawTheme.radii.sheetV3, topEnd = ClawTheme.radii.sheetV3),
        scrimColor = colors.sheetScrim,
        // Material's handle slot is a small centred tooltip target. A finger landing just below it reached
        // the list, which kept the drag whenever it was scrolled, so the grip is a full row of its own.
        dragHandle = null,
      ) {
        SheetGrip(onClose = close, showClose = doneLabel == null)
        CompositionLocalProvider(LocalHapticFeedback provides hostHaptics) {
          if (scrollable) {
            Column(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .weight(1f, fill = false)
                  .verticalScroll(rememberScrollState())
                  .padding(bottom = ClawTheme.spacing.sm),
            ) {
              if (title != null || reset != null || doneLabel != null) {
                SheetHeader(title = title, subtitle = subtitle, reset = reset, doneLabel = doneLabel, sheet = sheet)
              }
              content(sheet)
            }
          } else {
            if (title != null || reset != null || doneLabel != null) {
              SheetHeader(title = title, subtitle = subtitle, reset = reset, doneLabel = doneLabel, sheet = sheet)
            }
            Column(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .weight(1f, fill = false)
                  .padding(bottom = ClawTheme.spacing.sm),
            ) {
              content(sheet)
            }
          }
        }
      }
    }
  }
}

/** A full-width place to hold the sheet, outside any list in it. Sheets with a Done action already have their way out. */
@Composable
private fun SheetGrip(
  onClose: () -> Unit,
  showClose: Boolean,
) {
  val dismissLabel = nativeString("Dismiss")
  Box(Modifier.fillMaxWidth().height(ClawTheme.spacing.touchTarget).testTag("sheet-grip")) {
    Box(
      modifier =
        Modifier
          .align(Alignment.Center)
          .size(width = 96.dp, height = ClawTheme.spacing.touchTarget)
          .clearAndSetSemantics {
            dismiss(dismissLabel) {
              onClose()
              true
            }
          }.clickable(interactionSource = null, indication = null, onClick = onClose),
      contentAlignment = Alignment.Center,
    ) {
      ClawSheetHandle()
    }
    if (showClose) {
      ClawPlainIconButton(
        icon = ClawIcons.Close,
        contentDescription = nativeString("Close"),
        onClick = onClose,
        modifier = Modifier.align(Alignment.CenterEnd).padding(end = ClawTheme.spacing.xxxs),
      )
    }
  }
}

@Composable
internal fun ClawSheetHandle(modifier: Modifier = Modifier) {
  Box(
    modifier
      .padding(vertical = 11.dp)
      .size(width = 32.dp, height = 4.dp)
      .background(ClawTheme.colors.hairlineStrongOn(ClawTheme.colors.surfaceRaised), CircleShape),
  )
}

@Composable
private fun SheetHeader(
  title: String?,
  subtitle: String?,
  reset: ClawSheetReset?,
  doneLabel: String?,
  sheet: ClawSheetScope,
) {
  Layout(
    contents =
      listOf(
        {
          Column(modifier = Modifier.semantics(mergeDescendants = true) { heading() }) {
            if (title != null) {
              Text(
                text = title,
                style = ClawTheme.type.title,
                color = ClawTheme.colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
            if (subtitle != null) {
              Text(
                text = subtitle,
                style = ClawTheme.type.rowCaption,
                color = ClawTheme.colors.captionColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs, Alignment.End)) {
            if (reset != null) {
              SheetHeaderPill(label = reset.label, enabled = reset.enabled, onClick = { sheet.update(reset.onReset) })
            }
            if (doneLabel != null) {
              SheetHeaderPill(label = doneLabel, enabled = true, accented = true, onClick = { sheet.finish() })
            }
          }
        },
      ),
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = ClawTheme.spacing.touchTarget)
        .padding(start = 20.dp, end = ClawTheme.spacing.xs, bottom = 4.dp),
  ) { (headingSlot, actionSlot), constraints ->
    val heading = headingSlot.single()
    val actions = actionSlot.single()
    val width = constraints.maxWidth
    val actionsWidth = actions.maxIntrinsicWidth(Constraints.Infinity)
    val inlineWidth = width - if (actionsWidth > 0) actionsWidth + ClawTheme.spacing.xxs.roundToPx() else 0
    val comfortableWidth =
      minOf(
        heading.maxIntrinsicWidth(Constraints.Infinity),
        maxOf(heading.minIntrinsicWidth(Constraints.Infinity), width / 2),
      )
    val inline = inlineWidth >= comfortableWidth
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val headingItem = heading.measure(loose.copy(maxWidth = if (inline) inlineWidth else width))
    val actionMaxHeight =
      if (!inline && constraints.hasBoundedHeight) {
        (constraints.maxHeight - headingItem.height).coerceAtLeast(0)
      } else {
        loose.maxHeight
      }
    val actionItem = actions.measure(loose.copy(maxHeight = actionMaxHeight))
    val contentHeight =
      if (inline) maxOf(headingItem.height, actionItem.height) else headingItem.height + actionItem.height
    val height =
      maxOf(constraints.minHeight, contentHeight).let { measured ->
        if (constraints.hasBoundedHeight) measured.coerceAtMost(constraints.maxHeight) else measured
      }
    layout(width, height) {
      headingItem.placeRelative(0, if (inline) (height - headingItem.height) / 2 else 0)
      actionItem.placeRelative(
        width - actionItem.width,
        if (inline) (height - actionItem.height) / 2 else headingItem.height,
      )
    }
  }
}

@Composable
private fun SheetHeaderPill(
  label: String,
  enabled: Boolean,
  accented: Boolean = false,
  onClick: () -> Unit,
) {
  val colors = ClawTheme.colors
  val interactionSource = remember { MutableInteractionSource() }
  ClawPillFrame(
    interactionSource = interactionSource,
    modifier =
      Modifier.clickable(
        interactionSource = interactionSource,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
      ),
    enabled = enabled,
    color = if (accented) colors.sheetSelection else colors.fill,
    contentColor = if (accented) colors.accentInkOn(colors.sheetSelection) else colors.text,
  ) {
    Text(text = label, style = ClawTheme.type.label)
  }
}

@Immutable
internal data class ClawFilterChoice(
  val label: String,
  val selected: Boolean,
  val onSelect: () -> Unit,
)

@Immutable
internal data class ClawFilterGroup(
  val label: String,
  val choices: List<ClawFilterChoice>,
  val singleChoice: Boolean = true,
)

@Composable
internal fun ClawFilterSheet(
  controller: ClawSheetController,
  title: String,
  groups: List<ClawFilterGroup>,
  modifier: Modifier = Modifier,
  reset: ClawSheetReset? = null,
  doneLabel: String? = null,
) {
  ClawSheetContainer(
    controller = controller,
    modifier = modifier,
    title = title,
    reset = reset,
    doneLabel = doneLabel,
  ) { sheet ->
    groups.forEach { group ->
      Text(
        text = group.label,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = ClawTheme.spacing.xs, bottom = 2.dp).semantics { heading() },
        style = ClawTheme.type.sectionQuiet,
        color = ClawTheme.colors.captionColor,
      )
      FlowRow(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .then(if (group.singleChoice) Modifier.selectableGroup() else Modifier),
        horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
      ) {
        group.choices.forEach { choice ->
          key(choice.label) {
            FilterChip(choice = choice, singleChoice = group.singleChoice, onSelect = { sheet.update(choice.onSelect) })
          }
        }
      }
    }
  }
}

@Composable
private fun FilterChip(
  choice: ClawFilterChoice,
  singleChoice: Boolean,
  onSelect: () -> Unit,
) {
  val colors = ClawTheme.colors
  val haptics = rememberClawHaptics()
  val interactionSource = remember { MutableInteractionSource() }
  val interaction =
    if (singleChoice) {
      Modifier.selectable(
        selected = choice.selected,
        interactionSource = interactionSource,
        indication = null,
        role = Role.RadioButton,
        onClick = {
          if (!choice.selected) haptics.select()
          onSelect()
        },
      )
    } else {
      Modifier.toggleable(
        value = choice.selected,
        interactionSource = interactionSource,
        indication = null,
        role = Role.Checkbox,
        onValueChange = {
          haptics.select()
          onSelect()
        },
      )
    }
  ClawPillFrame(
    interactionSource = interactionSource,
    modifier = interaction,
    color = if (choice.selected) colors.sheetSelection else Color.Transparent,
    contentColor = if (choice.selected) colors.text else colors.textMuted,
    borderColor = if (choice.selected) colors.selectionBorder else colors.hairlineStrongOn(colors.surfaceRaised),
  ) {
    if (choice.selected) {
      ClawIcon(ClawIcons.Check, contentDescription = null, size = 16.dp, tint = colors.accentInkOn(colors.sheetSelection))
    }
    Text(text = choice.label, style = ClawTheme.type.label)
  }
}

@Immutable
internal data class ClawSheetAction(
  val label: String,
  val icon: ImageVector? = null,
  val detail: String? = null,
  val enabled: Boolean = true,
  /** Red. Only for what cannot be undone, which asks for confirmation before it happens. */
  val destructive: Boolean = false,
  /** Null for an action; otherwise this row is one choice of a set. */
  val selected: Boolean? = null,
  /** Drawn instead of [icon], for an avatar or a colour. */
  val leading: (@Composable () -> Unit)? = null,
  val onAction: () -> Unit,
)

@Composable
internal fun ClawActionSheet(
  controller: ClawSheetController,
  groups: List<List<ClawSheetAction>>,
  modifier: Modifier = Modifier,
  title: String? = null,
  subtitle: String? = null,
) {
  ClawSheetContainer(controller = controller, modifier = modifier, title = title, subtitle = subtitle) { sheet ->
    ClawSheetActions(sheet, groups)
  }
}

@Composable
internal fun ClawSheetActions(
  sheet: ClawSheetScope,
  groups: List<List<ClawSheetAction>>,
) {
  // The chosen action can change these rows, so they hold still while the sheet slides away.
  var chosenFrom by remember { mutableStateOf<List<List<ClawSheetAction>>?>(null) }
  (chosenFrom ?: groups).filter { it.isNotEmpty() }.forEachIndexed { index, actions ->
    if (index > 0) {
      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        thickness = 1.dp,
        color = ClawTheme.colors.hairlineOn(ClawTheme.colors.surfaceRaised),
      )
    }
    actions.forEach { action ->
      key(action.label) {
        ActionRow(
          action = action,
          onClick = {
            sheet.finish {
              chosenFrom = groups
              action.onAction()
            }
          },
        )
      }
    }
  }
}

@Composable
private fun ActionRow(
  action: ClawSheetAction,
  onClick: () -> Unit,
) {
  val colors = ClawTheme.colors
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = ClawTheme.spacing.xxs)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .then(
          if (action.selected == null) {
            Modifier.clickable(enabled = action.enabled, role = Role.Button, onClick = onClick)
          } else {
            Modifier.selectable(selected = action.selected, enabled = action.enabled, role = Role.RadioButton, onClick = onClick)
          },
        ).heightIn(min = ClawTheme.spacing.row)
        .alpha(if (action.enabled) 1f else ClawDisabledAlpha)
        .padding(horizontal = ClawTheme.spacing.xs, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
  ) {
    if (action.leading != null) {
      action.leading.invoke()
    } else if (action.icon != null) {
      ClawIcon(
        icon = action.icon,
        contentDescription = null,
        tint = if (action.destructive) colors.danger else colors.textMuted,
      )
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = action.label,
        style = ClawTheme.type.row,
        color = if (action.destructive) colors.danger else colors.text,
      )
      if (action.detail != null) {
        Text(text = action.detail, style = ClawTheme.type.rowCaption, color = colors.captionColor)
      }
    }
    if (action.selected == true) ClawIcon(ClawIcons.Check, contentDescription = null, tint = colors.accentInkOn(colors.sheetBackground))
  }
}
