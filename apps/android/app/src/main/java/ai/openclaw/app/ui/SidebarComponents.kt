package ai.openclaw.app.ui

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.isSessionRunActive
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawRowAction
import ai.openclaw.app.ui.design.ClawSessionRowState
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.ClawTwoLineRowHeight
import ai.openclaw.app.ui.design.accentInkOn
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.fill
import ai.openclaw.app.ui.design.hairlineStrong
import ai.openclaw.app.ui.design.rememberClawMotionSpec
import ai.openclaw.app.ui.design.rowBackground
import ai.openclaw.app.ui.design.selectionMarker
import ai.openclaw.app.ui.design.sessionColor
import ai.openclaw.app.ui.design.sessionColorStripe
import ai.openclaw.app.ui.design.sessionRowDivider
import ai.openclaw.app.ui.design.statusColorOn
import ai.openclaw.app.ui.design.surfaceElevation
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

@Composable
internal fun SidebarSearchField(
  query: String,
  onQueryChange: (String) -> Unit,
  palette: SidebarPalette,
  modifier: Modifier = Modifier,
) {
  OutlinedTextField(
    value = query,
    onValueChange = onQueryChange,
    modifier = modifier.fillMaxWidth().testTag("sidebar-search"),
    singleLine = true,
    label = { Text(nativeString("Search sessions")) },
    leadingIcon = {
      ClawIcon(
        icon = ClawIcons.Search,
        contentDescription = null,
      )
    },
    trailingIcon = {
      if (query.isNotEmpty()) {
        ClawCircleIconButton(ClawIcons.Close, nativeString("Clear session search"), { onQueryChange("") })
      }
    },
    colors =
      OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.text,
        unfocusedTextColor = palette.text,
        focusedContainerColor = palette.elevated,
        unfocusedContainerColor = palette.elevated,
        cursorColor = palette.text,
        focusedBorderColor = palette.text,
        unfocusedBorderColor = palette.hairline,
        focusedLabelColor = palette.text,
        unfocusedLabelColor = palette.muted,
        focusedLeadingIconColor = palette.text,
        unfocusedLeadingIconColor = palette.muted,
        focusedTrailingIconColor = palette.text,
        unfocusedTrailingIconColor = palette.muted,
      ),
  )
}

@Composable
internal fun SidebarSectionTitle(
  label: String,
  palette: SidebarPalette,
  modifier: Modifier = Modifier,
) {
  Text(
    text = label,
    style = ClawTheme.type.sectionQuiet,
    color = palette.muted,
    modifier = modifier.semantics { heading() }.padding(horizontal = 12.dp, vertical = 6.dp),
    maxLines = 1,
  )
}

@Composable
internal fun SidebarDisclosureIcon(
  expanded: Boolean,
  palette: SidebarPalette,
  description: String? = null,
  /** Points down while closed and up while open, for a disclosure that trails its label. */
  trailing: Boolean = false,
) {
  val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
  val rotation by animateFloatAsState(
    targetValue =
      when {
        !expanded -> 0f
        trailing -> 180f
        else -> sign * 90f
      },
    animationSpec = rememberClawMotionSpec(ClawMotion.ExpandDurationMs),
  )
  ClawIcon(
    icon = if (trailing) ClawIcons.ChevronDown else ClawIcons.ChevronRight,
    contentDescription = description,
    tint = palette.muted,
    size = ClawTheme.spacing.iconChevron,
    modifier = Modifier.graphicsLayer { rotationZ = rotation },
  )
}

@Composable
internal fun SidebarCollapsibleHeader(
  label: String,
  expanded: Boolean,
  palette: SidebarPalette,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  selected: Boolean = false,
  iconContent: (@Composable () -> Unit)? = null,
  trailingContent: (@Composable () -> Unit)? = null,
  attention: SidebarAttention? = null,
  /** Work in children this collapsed section hides; announced with the expansion state. */
  hiddenActivity: SidebarSessionActivity? = null,
  countLabel: String? = null,
) {
  val expansionState = if (expanded) nativeString("Expanded") else nativeString("Collapsed")
  val activityState = hiddenActivity?.let { sidebarSessionActivityLabel(it) }
  Row(
    modifier =
      modifier
        .sidebarSelection(selected, palette)
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { stateDescription = listOfNotNull(expansionState, activityState).joinToString(", ") }
        .padding(start = 12.dp, end = if (trailingContent == null) 12.dp else 0.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
  ) {
    // The same icon box and gap as a page row, so section labels start where page labels do.
    Box(Modifier.size(ClawTheme.spacing.iconV3), contentAlignment = Alignment.Center) { SidebarDisclosureIcon(expanded, palette) }
    iconContent?.invoke()
    Text(
      text = label,
      style = if (countLabel == null) ClawTheme.type.sectionQuiet else ClawTheme.type.row,
      color = if (countLabel == null) palette.caption(selected) else palette.text,
      modifier = Modifier.weight(1f).semantics { heading() },
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    attention?.let { SidebarAttentionIndicator(it, palette) }
    hiddenActivity?.let { SidebarSessionActivityIndicator(activity = it, palette = palette) }
    countLabel?.let { Text(text = it, style = ClawTheme.type.rowCaption.tabularNumerals(), color = palette.caption(selected), maxLines = 1) }
    trailingContent?.invoke()
  }
}

@Composable
internal fun SidebarActionRow(
  label: String,
  icon: ImageVector,
  palette: SidebarPalette,
  onClick: () -> Unit,
) {
  SidebarRowSurface(selected = null, palette = palette, onClick = onClick) {
    // With the row's own padding and gap, this starts the label where section and page labels start.
    Spacer(modifier = Modifier.size(22.dp))
    Text(
      text = label,
      style = ClawTheme.type.body,
      color = palette.muted,
      modifier = Modifier.weight(1f),
      maxLines = 1,
    )
    ClawIcon(icon, contentDescription = null, tint = palette.muted, size = ClawTheme.spacing.iconChevron)
  }
}

@Composable
internal fun SidebarNavigationRow(
  destination: SidebarDestination,
  selected: Boolean,
  pinned: Boolean? = null,
  palette: SidebarPalette,
  onClick: () -> Unit,
  canMoveUp: Boolean = false,
  canMoveDown: Boolean = false,
  /** Null for a row whose position the user does not manage here. */
  onMove: ((Int) -> Boolean)? = null,
  onDragActiveChange: (Boolean) -> Unit = {},
  badge: (@Composable () -> Unit)? = null,
) {
  val currentOnMove by rememberUpdatedState(onMove)
  val pinStateDescription =
    pinned?.let { nativeString(if (it) "Pinned" else "Not pinned") }
  val moveUpLabel = nativeString("Move up")
  val moveDownLabel = nativeString("Move down")

  SidebarRowDrag(
    dragKey = destination,
    onDragCommit = onMove?.let { move -> { direction -> move(direction) } },
    onDragActiveChange = onDragActiveChange,
    commitOnRelease = false,
  ) { visualDragging, dragModifier ->
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
          .background(
            when {
              selected -> palette.selection
              visualDragging -> palette.elevated
              else -> Color.Transparent
            },
          ).sessionColorStripe(palette.selectionMarker.takeIf { selected })
          .selectable(
            selected = selected,
            interactionSource = null,
            indication = ripple(color = palette.selectionMarker),
            role = Role.Button,
            onClick = onClick,
          ).semantics {
            if (pinStateDescription != null) stateDescription = pinStateDescription
            customActions =
              buildList {
                if (canMoveUp) add(CustomAccessibilityAction(moveUpLabel) { currentOnMove?.invoke(-1) == true })
                if (canMoveDown) add(CustomAccessibilityAction(moveDownLabel) { currentOnMove?.invoke(1) == true })
              }
          }.then(dragModifier)
          .heightIn(min = ClawTheme.spacing.row)
          .padding(horizontal = ClawTheme.spacing.xs),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    ) {
      ClawIcon(destination.icon, contentDescription = null, tint = palette.icon(selected))
      Text(
        text = destination.localizedLabel(),
        style = ClawTheme.type.row,
        color = palette.text,
        fontWeight = if (selected) FontWeight.SemiBold else null,
        modifier = Modifier.weight(1f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (pinned == true) ClawIcon(ClawIcons.Check, nativeString("Pinned"), tint = palette.selectionMarker)
      badge?.invoke()
    }
  }
}

internal fun needsYouLabel(count: Int): String = nativeString("Needs you: \${count}", count)

/** Threads waiting on the user, spoken with its meaning rather than as a bare number. */
@Composable
internal fun SidebarAttentionCount(count: Int) {
  val description = needsYouLabel(count)
  Text(
    text = count.toString(),
    style = ClawTheme.type.sectionQuiet.tabularNumerals(),
    color = ClawTheme.colors.text,
    textAlign = TextAlign.Center,
    maxLines = 1,
    modifier =
      Modifier
        .clip(CircleShape)
        .background(ClawTheme.colors.fill)
        .widthIn(min = 20.dp)
        .padding(horizontal = 6.dp, vertical = 2.dp)
        .testTag("sidebar-attention-count")
        .clearAndSetSemantics { contentDescription = description },
  )
}

internal enum class SidebarSessionActivity {
  Queued,
  Running,
  Unread,
  Failed,
}

private val sidebarFailureStatuses = setOf("failed", "timeout", "killed", "error")

internal fun sidebarSessionActivity(
  status: String?,
  lastRunError: String?,
  hasActiveRun: Boolean?,
  unread: Boolean,
  continuing: Boolean = false,
): SidebarSessionActivity? {
  val normalizedStatus = status?.trim()?.lowercase()
  val active = isSessionRunActive(hasActiveRun, normalizedStatus)
  return when {
    !lastRunError.isNullOrBlank() || normalizedStatus in sidebarFailureStatuses -> SidebarSessionActivity.Failed
    normalizedStatus == "queued" && active -> SidebarSessionActivity.Queued
    continuing || active -> SidebarSessionActivity.Running
    unread -> SidebarSessionActivity.Unread
    else -> null
  }
}

internal fun sidebarSessionActivityLabel(activity: SidebarSessionActivity): String =
  when (activity) {
    SidebarSessionActivity.Failed -> nativeString("Run failed")
    SidebarSessionActivity.Queued -> nativeString("Queued")
    SidebarSessionActivity.Running -> nativeString("Working")
    SidebarSessionActivity.Unread -> nativeString("Needs attention")
  }

@Composable
internal fun SidebarSessionActivityIndicator(
  activity: SidebarSessionActivity,
  palette: SidebarPalette,
) {
  when (activity) {
    SidebarSessionActivity.Queued,
    SidebarSessionActivity.Failed,
    -> {
      val failed = activity == SidebarSessionActivity.Failed
      ClawIcon(
        icon = if (failed) ClawIcons.AlertCircle else ClawIcons.Clock,
        contentDescription = if (failed) nativeString("Run failed") else nativeString("Queued"),
        size = 16.dp,
        tint = if (failed) ClawTheme.colors.danger else palette.muted,
      )
    }

    SidebarSessionActivity.Running -> {
      CircularProgressIndicator(
        modifier = Modifier.size(15.dp).clearAndSetSemantics { stateDescription = nativeString("Working") },
        color = palette.selectionMarker,
        strokeWidth = 1.67.dp,
        trackColor = Color.Transparent,
      )
    }

    SidebarSessionActivity.Unread -> {
      Box(
        modifier =
          Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(palette.selectionMarker)
            .clearAndSetSemantics { stateDescription = nativeString("Needs attention") },
      )
    }
  }
}

/** Disclosure for a session row that owns nested child sessions. */
internal data class SidebarSessionChildren(
  val count: Int,
  val expanded: Boolean,
  /** Work hidden inside a collapsed parent, so it stays visible without expanding. */
  val collapsedActivity: SidebarSessionActivity?,
  val onToggle: () -> Unit,
)

private val sidebarChildIndent = 16.dp

/** Movement that turns a held row into a drag; less than this and the hold opens the row's actions. */
private val sidebarDragSlop = 8.dp

/** Every way into one row's actions: a long-press, and TalkBack's own menu. */
@Immutable
internal class SidebarRowActions(
  /** Null while the row's actions are unavailable. */
  val onOpen: (() -> Unit)?,
  val accessibility: List<ClawRowAction>,
  /** Draws the row's action sheet while it is open, so the sheet goes when the row does. */
  val sheet: @Composable () -> Unit,
)

internal fun sidebarSessionRowPadding(start: Dp): PaddingValues = PaddingValues(start = start, end = 12.dp)

@Composable
internal fun SidebarSessionRow(
  session: ChatSessionEntry,
  selected: Boolean,
  palette: SidebarPalette,
  nowMs: Long,
  /** Marks a pinned chat listed outside the Pinned section, whose heading already says so. */
  showPin: Boolean,
  onClick: () -> Unit,
  onDragCommit: ((Int) -> Unit)? = null,
  onDragActiveChange: (Boolean) -> Unit = {},
  attention: SidebarAttention? = null,
  depth: Int = 0,
  children: SidebarSessionChildren? = null,
  actions: SidebarRowActions? = null,
  showDivider: Boolean = false,
  showPreview: Boolean = false,
) {
  val activity =
    sidebarSessionActivity(
      status = session.status,
      lastRunError = session.lastRunError,
      hasActiveRun = session.hasActiveRun,
      unread = session.unread == true,
    )
  val base = sidebarRowState(sessionPresentationTitle(session) { session.key }, session, activity, attention, selected, nowMs)
  val row = if (showPreview && session.lastMessagePreview != null) base.copy(channel = session.lastMessagePreview) else base
  SidebarRowSurface(
    selected = selected,
    stateDescription = row.unseenStatus,
    palette = palette,
    stripeColor = ClawTheme.colors.sessionColor(session.color),
    onClick = onClick,
    dragKey = session.key,
    onDragCommit = onDragCommit,
    onDragActiveChange = onDragActiveChange,
    contentPadding = sidebarSessionRowPadding(start = 12.dp + sidebarChildIndent * depth),
    actions = actions,
    showDivider = showDivider,
  ) {
    SidebarSessionContent(row, palette, activity, attention, showPin, children = children)
  }
}

internal fun sidebarRowState(
  title: String,
  session: ChatSessionEntry?,
  activity: SidebarSessionActivity?,
  attention: SidebarAttention?,
  selected: Boolean,
  nowMs: Long,
): ClawSessionRowState {
  val declared = session?.agentStatus?.takeIf { it.attention != null && it.expiresAt > System.currentTimeMillis() && it.note.isNotBlank() }
  val workingLabel =
    activity
      ?.takeIf { it == SidebarSessionActivity.Queued || it == SidebarSessionActivity.Running }
      ?.let { sidebarSessionActivityLabel(it) }
  val working = workingLabel?.let { label -> session?.let { sessionListSubtitle(it, fallback = label, activeRunLabel = label) } ?: label }
  return ClawSessionRowState(
    title = title,
    time = session?.let { it.lastActivityAt ?: it.updatedAtMs }?.let { relativeSessionTime(it, nowMs) },
    selected = selected,
    working = working,
    plainWorking = working == workingLabel,
    failure = if (activity == SidebarSessionActivity.Failed) sidebarSessionActivityLabel(activity) else null,
    attention = attention?.status ?: declared?.note,
    channel = session?.let { sessionSourceLabel(it.key) }?.takeUnless { it == nativeString("Cron") },
    unread = if (session?.unread == true) nativeString("Unread") else null,
  )
}

/** The title shares its line only with the time and status; everything else sits beneath it. */
@Composable
internal fun RowScope.SidebarSessionContent(
  state: ClawSessionRowState,
  palette: SidebarPalette,
  activity: SidebarSessionActivity?,
  attention: SidebarAttention?,
  pinned: Boolean,
  enabled: Boolean = true,
  children: SidebarSessionChildren? = null,
) {
  val colors = ClawTheme.colors
  val background = colors.rowBackground(palette.background, state.selected)
  val caption = colors.captionColorOn(background)
  val detail = state.detail
  Column(
    modifier =
      Modifier
        .weight(1f)
        .heightIn(min = if (detail == null) ClawTheme.spacing.row else ClawTwoLineRowHeight)
        .padding(vertical = 6.dp),
    verticalArrangement = Arrangement.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = state.title,
        style = ClawTheme.type.row,
        fontWeight = if (state.selected || state.unread != null) FontWeight.SemiBold else null,
        color = if (enabled) palette.text else caption,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      // Without a second line the count joins the title, so the row keeps its single-line height.
      if (detail == null) children?.let { SidebarSessionChildrenToggle(it, palette, Modifier.padding(start = 8.dp), compact = true) }
      if (pinned) ClawIcon(ClawIcons.Pin, nativeString("Pinned"), size = 16.dp, tint = caption, modifier = Modifier.padding(start = 6.dp))
      if (attention != null || activity != null || state.attention != null) {
        Box(
          Modifier
            .padding(start = if (attention == null) 4.dp else 8.dp)
            .size(16.dp)
            .testTag("sidebar-session-slot")
            .wrapContentSize(unbounded = true),
          contentAlignment = Alignment.Center,
        ) {
          when {
            attention != null -> SidebarAttentionIndicator(attention, palette)
            activity != null -> SidebarSessionActivityIndicator(activity, palette)
            state.attention != null -> ClawIcon(ClawIcons.AlertCircle, null, size = 16.dp, tint = colors.warning)
          }
        }
      }
      state.time?.let { time ->
        Text(
          text = time,
          style = ClawTheme.type.rowCaption.tabularNumerals(),
          color = if (state.unread != null) colors.accentInkOn(background) else caption,
          maxLines = 1,
          modifier = Modifier.padding(start = 8.dp).testTag("sidebar-session-time"),
        )
      }
    }
    if (detail != null) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = detail,
          style = ClawTheme.type.rowCaption,
          fontWeight = if (state.attention != null || state.failure != null) FontWeight.SemiBold else null,
          color =
            when {
              state.attention != null -> colors.statusColorOn(colors.warning, background)
              state.failure != null -> colors.statusColorOn(colors.danger, background)
              else -> caption
            },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        children?.let { SidebarSessionChildrenToggle(it, palette) }
      }
    }
  }
}

@Composable
private fun SidebarSessionChildrenToggle(
  children: SidebarSessionChildren,
  palette: SidebarPalette,
  modifier: Modifier = Modifier,
  /** Beside the title, where the chip leaves the title as much room as it can. */
  compact: Boolean = false,
) {
  // The toggle merges the count and chevron into one control, read as "3, Expand child sessions".
  // It paints a small chip; Compose extends its touch area to the full target around it.
  Row(
    modifier =
      modifier
        .heightIn(min = 28.dp)
        .clip(CircleShape)
        .background(ClawTheme.colors.fill)
        .clickable(role = Role.Button, onClick = children.onToggle)
        .widthIn(min = if (compact) 0.dp else ClawTheme.spacing.touchTarget)
        .testTag("sidebar-session-children-toggle")
        .padding(horizontal = if (compact) 8.dp else 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp, Alignment.CenterHorizontally),
  ) {
    if (!children.expanded) {
      children.collapsedActivity?.let { SidebarSessionActivityIndicator(activity = it, palette = palette) }
    }
    Text(text = children.count.toString(), style = ClawTheme.type.rowCaption.tabularNumerals(), color = palette.text)
    SidebarDisclosureIcon(
      children.expanded,
      palette,
      if (children.expanded) nativeString("Collapse child sessions") else nativeString("Expand child sessions"),
      trailing = true,
    )
  }
}

@Composable
internal fun SidebarRowSurface(
  selected: Boolean?,
  stateDescription: String? = null,
  palette: SidebarPalette,
  enabled: Boolean = true,
  stripeColor: Color? = null,
  onClick: () -> Unit,
  dragKey: Any? = null,
  onDragCommit: ((Int) -> Unit)? = null,
  onDragActiveChange: (Boolean) -> Unit = {},
  contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
  actions: SidebarRowActions? = null,
  showDivider: Boolean = false,
  content: @Composable RowScope.() -> Unit,
) {
  val actionsLabel = nativeString("Chat actions")
  val contentStart = contentPadding.calculateStartPadding(LocalLayoutDirection.current)
  val pressed = ripple(color = palette.selectionMarker)
  SidebarRowDrag(
    dragKey = dragKey,
    enabled = enabled,
    onDragCommit = onDragCommit,
    onDragActiveChange = onDragActiveChange,
    onLongPress = actions?.onOpen,
  ) { visualDragging, dragModifier ->
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .sessionRowDivider(palette.hairline.takeIf { showDivider && !visualDragging }, start = contentStart)
          .clip(RoundedCornerShape(ClawTheme.radii.rowHighlight))
          .background(
            if (selected == true) {
              palette.selection
            } else if (visualDragging) {
              palette.elevated
            } else {
              Color.Transparent
            },
          ).sessionColorStripe(stripeColor ?: palette.selectionMarker.takeIf { selected == true })
          .then(
            if (selected == null) {
              Modifier.clickable(interactionSource = null, indication = pressed, enabled = enabled, role = Role.Button, onClick = onClick)
            } else {
              Modifier.selectable(selected = selected, interactionSource = null, indication = pressed, enabled = enabled, role = Role.Button, onClick = onClick)
            },
          ).semantics {
            if (stateDescription != null) this.stateDescription = stateDescription
            actions?.onOpen?.let { open ->
              onLongClick(actionsLabel) {
                open()
                true
              }
              // The same sheet by name, then each of its choices without opening it.
              customActions =
                (listOf(ClawRowAction(actionsLabel, open)) + actions.accessibility).map { action ->
                  CustomAccessibilityAction(action.label) {
                    action.onAction()
                    true
                  }
                }
            }
          }.then(dragModifier)
          .padding(contentPadding),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      content = content,
    )
    actions?.sheet?.invoke()
  }
}

/** The one New chat control: the drawer's footer and the Threads list draw the same capsule. */
@Composable
internal fun NewChatButton(
  label: String,
  creating: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  elevation: Dp = ClawTheme.colors.surfaceElevation,
) {
  val colors = ClawTheme.colors
  val interactions = remember { MutableInteractionSource() }
  Box(
    modifier =
      modifier
        .heightIn(min = ClawTheme.spacing.touchTarget)
        .clickable(interactionSource = interactions, indication = null, enabled = !creating, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      modifier =
        Modifier
          .heightIn(min = ClawTheme.spacing.dock)
          .shadow(elevation = elevation, shape = CircleShape, clip = false)
          .clip(CircleShape)
          .background(colors.surfaceRaised)
          .border(1.dp, colors.hairlineStrong, CircleShape)
          .indication(interactions, LocalIndication.current)
          .padding(start = 14.dp, end = 18.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val ink = colors.accentInkOn(colors.surfaceRaised)
      if (creating) {
        CircularProgressIndicator(modifier = Modifier.size(ClawTheme.spacing.iconV3), color = ink, strokeWidth = 1.67.dp, trackColor = Color.Transparent)
      } else {
        ClawIcon(ClawIcons.Plus, contentDescription = null, tint = ink)
      }
      Text(label, style = ClawTheme.type.label, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
  }
}

/** Holding a row opens its actions on release. Moving it past [sidebarDragSlop] first drags it instead. */
@Composable
private fun SidebarRowDrag(
  dragKey: Any?,
  enabled: Boolean = true,
  onDragCommit: ((Int) -> Unit)?,
  onDragActiveChange: (Boolean) -> Unit,
  commitOnRelease: Boolean = true,
  onLongPress: (() -> Unit)? = null,
  content: @Composable (visualDragging: Boolean, dragModifier: Modifier) -> Unit,
) {
  val dragThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
  val dragSlopPx = with(LocalDensity.current) { sidebarDragSlop.toPx() }
  val haptic = LocalHapticFeedback.current
  val currentOnLongPress by rememberUpdatedState(onLongPress)
  val currentOnDragCommit by rememberUpdatedState(onDragCommit)
  val currentOnDragActiveChange by rememberUpdatedState(onDragActiveChange)
  var dragOffset by remember(dragKey) { mutableFloatStateOf(0f) }
  var dragging by remember(dragKey) { mutableStateOf(false) }
  val cancelDrag = {
    dragOffset = 0f
    if (dragging) {
      dragging = false
      currentOnDragActiveChange(false)
    }
  }
  val finishDrag = {
    val commit = currentOnDragCommit
    if (commitOnRelease && commit != null && abs(dragOffset) >= dragThresholdPx) {
      commit(if (dragOffset < 0f) -1 else 1)
    }
    cancelDrag()
  }
  val dragBy = { distance: Float ->
    dragOffset += distance
    if (!commitOnRelease && abs(dragOffset) >= dragThresholdPx) {
      val direction = if (dragOffset < 0f) -1 else 1
      currentOnDragCommit?.invoke(direction)
      dragOffset -= direction * dragThresholdPx
    }
  }
  val dragModifier =
    if (!enabled || (onDragCommit == null && onLongPress == null)) {
      Modifier
    } else {
      Modifier.pointerInput(dragKey, dragThresholdPx, dragSlopPx) {
        awaitEachGesture {
          // A control inside the row, such as its disclosure, consumes its own press.
          val down = awaitFirstDown()
          val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
          // A row that cannot move has nothing to wait for.
          val opened = currentOnDragCommit == null
          if (opened) currentOnLongPress?.invoke()
          var travelled = Offset.Zero
          // Compose owns pointer cancellation; a fold during a held drag is best effort.
          try {
            val released =
              drag(held.id) { change ->
                val moved = change.positionChange()
                change.consume()
                travelled += moved
                if (dragging) {
                  dragBy(moved.y)
                } else if (!opened && travelled.getDistance() > dragSlopPx) {
                  dragOffset = 0f
                  dragging = true
                  currentOnDragActiveChange(true)
                  dragBy(travelled.y)
                }
              }
            if (!released) {
              cancelDrag()
            } else {
              currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
              if (dragging) {
                finishDrag()
              } else if (!opened) {
                currentOnLongPress?.invoke()
              }
            }
          } catch (cancelled: CancellationException) {
            cancelDrag()
            throw cancelled
          }
        }
      }
    }

  val visualDragging = dragging
  Box(
    modifier =
      Modifier
        .fillMaxWidth()
        .zIndex(if (visualDragging) 1f else 0f)
        .graphicsLayer {
          translationY = if (visualDragging) dragOffset else 0f
          scaleX = if (visualDragging) 1.015f else 1f
          scaleY = if (visualDragging) 1.015f else 1f
          shadowElevation = if (visualDragging) 10.dp.toPx() else 0f
        },
  ) {
    content(visualDragging, dragModifier)
    if (visualDragging) {
      HorizontalDivider(
        color = ClawTheme.colors.textMuted,
        thickness = 2.dp,
        modifier = Modifier.align(if (dragOffset < 0f) Alignment.TopCenter else Alignment.BottomCenter),
      )
    }
  }
}
