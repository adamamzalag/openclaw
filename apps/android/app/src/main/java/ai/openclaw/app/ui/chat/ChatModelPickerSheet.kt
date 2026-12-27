package ai.openclaw.app.ui.chat

import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.GatewayModelUnavailableReason
import ai.openclaw.app.R
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.providerDisplayName
import ai.openclaw.app.providerQualifiedRef
import ai.openclaw.app.ui.design.ClawIcon
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.ProviderBrandIcon
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.sheetBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class ChatModelQuickPicks(
  val current: GatewayModelSummary?,
  val favorites: List<GatewayModelSummary>,
) {
  val refs: Set<String> = (listOfNotNull(current) + favorites).mapTo(mutableSetOf()) { it.providerQualifiedRef() }
}

/** The current model stays out of the favorites below it; its own star says it is one. Favorites keep their pinned order. */
internal fun chatModelQuickPicks(
  models: List<GatewayModelSummary>,
  favorites: Collection<String>,
  selectedModelRef: String?,
): ChatModelQuickPicks {
  val byRef = models.associateBy { it.providerQualifiedRef() }
  return ChatModelQuickPicks(
    current = selectedModelRef?.let(byRef::get),
    favorites = (favorites.distinct() - setOfNotNull(selectedModelRef)).mapNotNull(byRef::get),
  )
}

@Composable
internal fun ChatModelPickerContent(
  models: List<GatewayModelSummary>,
  favorites: Set<String>,
  selectedModelLabel: String,
  selectedModelRef: String?,
  defaultModelRef: String?,
  modelSelectionLocked: Boolean,
  admit: () -> Boolean,
  onSelect: (String?) -> Unit,
  onOpenProviders: (String) -> Unit,
  onToggleFavorite: (String) -> Unit,
) {
  var query by remember { mutableStateOf("") }
  val catalog = remember(models) { models.distinctBy { it.providerQualifiedRef() } }
  val defaultModel = catalog.firstOrNull { it.providerQualifiedRef() == defaultModelRef }
  val providers =
    remember(catalog, defaultModelRef) {
      catalog.map { it.provider }.distinct().sortedWith(
        compareByDescending<String> { it == defaultModel?.provider }.thenBy { providerDisplayName(it).lowercase() }.thenBy { it },
      )
    }
  var providerFilter by remember(providers) { mutableStateOf<String?>(null) }
  var starred by remember { mutableStateOf(false) }
  val filtering = query.isNotBlank() || providerFilter != null || starred
  var toggledProviders by remember(query, providerFilter, starred) { mutableStateOf(emptySet<String>()) }
  val search = remember(catalog) { ChatModelSearch(catalog) }
  val matchingModels =
    remember(search, query, providerFilter, starred, favorites) {
      search.search(query).filter {
        (providerFilter == null || it.provider == providerFilter) && (!starred || it.providerQualifiedRef() in favorites)
      }
    }
  val quickPicks = remember(catalog, favorites, selectedModelRef) { chatModelQuickPicks(catalog, favorites, selectedModelRef) }
  LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp)) {
    item {
      if (modelSelectionLocked) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(selectedModelLabel, style = ClawTheme.type.label)
          Text(nativeString("Model selection is locked for this session."), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
        }
      } else {
        BasicTextField(
          value = query,
          onValueChange = { if (admit()) query = it },
          modifier =
            Modifier
              .padding(8.dp)
              .fillMaxWidth()
              .heightIn(min = 44.dp)
              .background(ClawTheme.colors.surface, RoundedCornerShape(6.dp))
              .border(1.dp, ClawTheme.colors.border, RoundedCornerShape(6.dp))
              .semantics { contentDescription = nativeString("Search models") },
          textStyle = ClawTheme.type.body.copy(color = ClawTheme.colors.text),
          cursorBrush = SolidColor(ClawTheme.colors.text),
          singleLine = true,
          decorationBox = { editor ->
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              ClawIcon(ClawIcons.Search, contentDescription = null, tint = ClawTheme.colors.textSubtle, size = 18.dp)
              Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(nativeString("Search models"), color = ClawTheme.colors.textSubtle, style = ClawTheme.type.body)
                editor()
              }
            }
          },
        )
      }
    }
    if (modelSelectionLocked) return@LazyColumn

    item(key = "filters") {
      Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        ClawPill(nativeString("All"), selected = providerFilter == null && !starred) {
          if (admit()) {
            providerFilter = null
            starred = false
          }
        }
        if (favorites.isNotEmpty() || starred) {
          ClawPill(nativeString("Starred"), selected = starred) { if (admit()) starred = !starred }
        }
        providers.forEach { provider ->
          ClawPill(providerDisplayName(provider), selected = providerFilter == provider) {
            if (admit()) providerFilter = provider.takeUnless { providerFilter == it }
          }
        }
      }
      TextButton(onClick = { if (admit()) onSelect(null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Text(nativeString("Default model"))
        defaultModelRef?.let { ref ->
          Text(
            nativeString("Uses \$model", chatModelDisplayName(ref, defaultModel?.name)),
            modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false),
            style = ClawTheme.type.caption,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
    if (!filtering) {
      if (selectedModelRef != null) {
        item(key = "current-heading") { ChatModelPickerHeading(nativeString("Current")) }
        item(key = "current") {
          val current = quickPicks.current
          if (current == null) {
            // Still selected, but not offered by the catalog right now.
            Text(
              text = selectedModelLabel,
              modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
              style = ClawTheme.type.body.copy(fontWeight = FontWeight.Medium),
              color = ClawTheme.colors.text,
            )
            Text(nativeString("Not in the current catalog"), Modifier.padding(horizontal = 20.dp), style = ClawTheme.type.caption, color = ClawTheme.colors.warning)
          } else {
            ChatModelPickerRow(
              model = current,
              pinned = selectedModelRef in favorites,
              selected = true,
              isDefault = selectedModelRef == defaultModelRef,
              // A session can run the default without pinning it, and this is that model's only row.
              onSelect = if (selectedModelRef == defaultModelRef) ({ if (admit()) onSelect(selectedModelRef) }) else null,
              onOpenProviders = { if (admit()) onOpenProviders(selectedModelRef) },
              onToggleFavorite = { if (admit()) onToggleFavorite(selectedModelRef) },
            )
          }
        }
      }
      if (quickPicks.favorites.isNotEmpty()) {
        item(key = "favorites-heading") { ChatModelPickerHeading(stringResource(R.string.chat_model_favorites)) }
        items(quickPicks.favorites, key = { "favorite-${it.providerQualifiedRef()}" }) { model ->
          val ref = model.providerQualifiedRef()
          ChatModelPickerRow(
            model = model,
            pinned = true,
            selected = false,
            isDefault = ref == defaultModelRef,
            onSelect = { if (admit()) onSelect(ref) },
            onOpenProviders = { if (admit()) onOpenProviders(ref) },
            onToggleFavorite = { if (admit()) onToggleFavorite(ref) },
          )
        }
      }
      if (selectedModelRef != null || quickPicks.favorites.isNotEmpty()) {
        item(key = "quick-picks-divider") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = ClawTheme.colors.border) }
      }
    }

    // A provider whose every model is already above has nothing left to expand, so it drops out.
    val providerModels = if (!filtering) matchingModels.filterNot { it.providerQualifiedRef() in quickPicks.refs } else matchingModels
    val grouped = providerModels.groupBy { it.provider }
    val order = if (query.isNotBlank()) grouped.keys else providers
    order.forEach { provider ->
      val entries = grouped[provider] ?: return@forEach
      val expanded = filtering != (provider in toggledProviders)
      item(key = "provider-$provider") {
        Surface(
          onClick = { if (admit()) toggledProviders = if (provider in toggledProviders) toggledProviders - provider else toggledProviders + provider },
          modifier =
            Modifier
              .fillMaxWidth()
              .padding(horizontal = 8.dp)
              .heightIn(min = ClawTheme.spacing.touchTarget)
              .semantics { stateDescription = if (expanded) nativeString("Expanded") else nativeString("Collapsed") },
          color = Color.Transparent,
          contentColor = ClawTheme.colors.textMuted,
        ) {
          Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProviderBrandIcon(provider, size = 18.dp)
            Text(providerDisplayName(provider), style = ClawTheme.type.label, modifier = Modifier.weight(1f, fill = false))
            Text(entries.size.toString(), style = ClawTheme.type.caption)
            ClawIcon(if (expanded) ChatIcons.ChevronUp else ClawIcons.ChevronDown, contentDescription = null, size = 14.dp)
          }
        }
      }
      if (expanded) {
        val sorted =
          if (query.isNotBlank()) {
            entries
          } else {
            entries.sortedWith(
              compareByDescending<GatewayModelSummary> { it.providerQualifiedRef() == defaultModelRef }
                .thenBy { chatModelPickerAction(it) != ChatModelPickerAction.Select }
                .thenBy { chatModelDisplayName(it.providerQualifiedRef(), it.name).lowercase() }
                .thenBy { it.id },
            )
          }
        itemsIndexed(sorted, key = { _, model -> model.providerQualifiedRef() }) { _, model ->
          val ref = model.providerQualifiedRef()
          val isDefault = ref == defaultModelRef
          ChatModelPickerRow(
            model = model,
            pinned = ref in favorites,
            selected = ref == selectedModelRef,
            isDefault = isDefault,
            onSelect = { if (admit()) onSelect(ref) },
            onOpenProviders = { if (admit()) onOpenProviders(ref) },
            onToggleFavorite = { if (admit()) onToggleFavorite(ref) },
          )
        }
      }
    }
    if (filtering && matchingModels.isEmpty()) {
      item { Text(nativeString("No matching models"), modifier = Modifier.padding(12.dp), style = ClawTheme.type.body, color = ClawTheme.colors.textMuted) }
    }
  }
}

@Composable
private fun ChatModelPickerHeading(label: String) {
  Text(
    text = label,
    modifier = Modifier.semantics { heading() }.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 2.dp),
    style = ClawTheme.type.sectionQuiet,
    color = ClawTheme.colors.captionColorOn(ClawTheme.colors.sheetBackground),
  )
}

/** A null [onSelect] states a current model that is already chosen: only its star or a sign-in is left to act on. */
@Composable
private fun ChatModelPickerRow(
  model: GatewayModelSummary,
  pinned: Boolean,
  selected: Boolean,
  isDefault: Boolean,
  onSelect: (() -> Unit)?,
  onOpenProviders: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  val action = chatModelPickerAction(model)
  val unavailable = model.available == false
  val availabilityLabel =
    when {
      model.manualSelectionAllowed == false -> nativeString("Manual selection is disabled for this model.")
      action == ChatModelPickerAction.OpenProviders -> nativeString("Authentication needed. Tap to set up this provider.")
      model.unavailableReason == GatewayModelUnavailableReason.Cooldown && unavailable -> nativeString("Temporarily unavailable. Try again later.")
      unavailable -> nativeString("Unavailable from this provider.")
      else -> null
    }
  val rowModifier =
    Modifier
      .padding(horizontal = 8.dp)
      .fillMaxWidth()
      .heightIn(min = ClawTheme.spacing.touchTarget)
  val shape = RoundedCornerShape(8.dp)
  val color = if (selected) ClawTheme.colors.surfacePressed else Color.Transparent
  val contentColor = if (unavailable) ClawTheme.colors.textMuted else ClawTheme.colors.text
  val content: @Composable () -> Unit = {
    Row(
      modifier = Modifier.padding(start = 12.dp, end = 0.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = chatModelDisplayName(model.providerQualifiedRef(), model.name),
            style = ClawTheme.type.body.copy(fontWeight = FontWeight.Medium),
            color = if (unavailable) ClawTheme.colors.textMuted else ClawTheme.colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (isDefault) Text(nativeString("Default"), style = ClawTheme.type.captionSmall, color = ClawTheme.colors.textSubtle)
        }
        Text(
          text = listOfNotNull(providerDisplayName(model.provider), model.runtimeName?.takeIf { it.isNotBlank() }?.let { nativeString("Runtime: \$runtime", it) }).joinToString(" · "),
          style = ClawTheme.type.caption.copy(fontWeight = FontWeight.Normal),
          color = ClawTheme.colors.textMuted,
        )
        if (availabilityLabel != null) {
          Text(availabilityLabel, style = ClawTheme.type.caption, color = ClawTheme.colors.warning)
        }
        if (model.supportsTools == false) {
          Text(nativeString("Chat only. This model cannot use tools."), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
        }
        val capabilities =
          listOfNotNull(
            nativeString("Images").takeIf { model.supportsVision },
            nativeString("Audio").takeIf { model.supportsAudio },
            nativeString("Video").takeIf { model.supportsVideo },
            nativeString("Documents").takeIf { model.supportsDocuments },
          )
        if (capabilities.isNotEmpty()) {
          Text(capabilities.joinToString(" · "), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
        }
      }
      if (selected) ClawIcon(ClawIcons.Check, contentDescription = nativeString("Selected"), tint = ClawTheme.colors.textMuted, size = 18.dp)
      IconButton(onClick = onToggleFavorite, enabled = !unavailable) {
        ClawIcon(
          if (pinned) ChatIcons.StarFilled else ChatIcons.Star,
          contentDescription = if (pinned) nativeString("Unpin model") else nativeString("Pin model"),
          tint = if (pinned) ClawTheme.colors.text else ClawTheme.colors.textMuted,
        )
      }
    }
  }
  if (onSelect == null && action == ChatModelPickerAction.Select) {
    Surface(
      modifier = rowModifier.semantics(mergeDescendants = true) { this.selected = selected },
      shape = shape,
      color = color,
      contentColor = contentColor,
      content = content,
    )
  } else {
    Surface(
      onClick = {
        when (action) {
          ChatModelPickerAction.Select -> onSelect?.invoke()
          ChatModelPickerAction.OpenProviders -> onOpenProviders()
          ChatModelPickerAction.Disabled -> Unit
        }
      },
      enabled = action != ChatModelPickerAction.Disabled,
      modifier = rowModifier.semantics { this.selected = selected },
      shape = shape,
      color = color,
      contentColor = contentColor,
      content = content,
    )
  }
}
