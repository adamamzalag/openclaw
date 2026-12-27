package ai.openclaw.app.ui.chat

import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.GatewayModelUnavailableReason
import ai.openclaw.app.brandDisplayName
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.providerDisplayName
import ai.openclaw.app.providerQualifiedRef
import java.util.Locale

private val modelVersion = Regex("""(?<![0-9])([0-9]{1,2})[-_]([0-9]{1,2})(?![0-9A-Za-z])""")

/** Presentation only. Keep provider-qualified references intact for search, selection and writes. */
internal fun chatModelDisplayName(
  ref: String,
  catalogName: String?,
): String {
  val id = ref.substringAfterLast('/')
  val name = catalogName?.trim().orEmpty()
  if (name.isNotEmpty() && name != ref && name != id) return name
  if ('-' !in id && '_' !in id) return brandDisplayName(id) ?: id
  return modelVersion
    .replace(id, "$1.$2")
    .split('-', '_')
    .filter(String::isNotBlank)
    .joinToString(" ") { part ->
      brandDisplayName(part) ?: part.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }.ifEmpty { id }
}

/**
 * What the model chip says. It keeps the last known name while a chat's model is still loading, and stays blank rather
 * than calling an unknown model "Model" and correcting itself a moment later.
 */
internal class ChatModelLabels {
  // Each agent has its own catalog, so one agent's alias says nothing about the same reference elsewhere.
  private val names = mutableMapOf<Triple<String?, String, String>, String>()
  private val shown = mutableMapOf<ChatComposerOwner, String>()

  fun resolve(
    owner: ChatComposerOwner,
    modelRef: String?,
    catalogName: String?,
    settled: Boolean,
    unknown: String,
  ): String {
    if (modelRef == null) {
      if (!settled) return shown[owner].orEmpty()
      shown.remove(owner)
      return unknown
    }
    val key = Triple(owner.gatewayStableId, owner.agentId, modelRef)
    if (!catalogName.isNullOrBlank()) names[key] = catalogName
    return chatModelDisplayName(modelRef, catalogName ?: names[key]).also { shown[owner] = it }
  }
}

internal class ChatModelSearch(
  private val models: List<GatewayModelSummary>,
) {
  private class Entry(
    val model: GatewayModelSummary,
  ) {
    val ref = model.providerQualifiedRef()

    // Keep the previous Ollama Local search alias even when its label is just Ollama.
    private val localAlias = "ollama-local".takeIf { model.provider.equals("ollama", ignoreCase = true) }
    val fields = listOfNotNull(model.name, model.id, ref, model.provider, providerDisplayName(model.provider), localAlias).map(::normalizeModelSearch)
    val words = fields.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.distinct()
  }

  private data class Match(
    val entry: Entry,
    val tier: Int,
    val cost: Int,
  )

  private val entries = models.map(::Entry)

  fun search(query: String): List<GatewayModelSummary> {
    if (query.isBlank()) return models
    val normalized = normalizeModelSearch(query)
    if (normalized.isEmpty()) return emptyList()
    val terms = normalized.split(' ').distinct()
    return entries
      .mapNotNull { entry ->
        if (normalized in entry.fields) return@mapNotNull Match(entry, 0, 0)
        var fuzzyTerms = 0
        var cost = 0
        for (term in terms) {
          when {
            term in entry.words -> Unit
            entry.words.any { it.startsWith(term) } -> cost += 1
            entry.words.any { it.contains(term) } -> cost += 2
            term.length >= 4 && term.all(Char::isLetter) && entry.words.any { oneModelSearchTypo(term, it) } -> fuzzyTerms += 1
            else -> return@mapNotNull null
          }
        }
        Match(entry, if (fuzzyTerms == 0) 1 else 2, fuzzyTerms * terms.size * 2 + cost)
      }.sortedWith(compareBy<Match>({ it.tier }, { it.cost }, { it.entry.fields.first() }, { it.entry.ref }))
      .map { it.entry.model }
  }
}

private val modelSearchSeparators = Regex("[^\\p{L}\\p{N}.]+")

private fun normalizeModelSearch(value: String): String = value.lowercase(Locale.ROOT).replace(modelSearchSeparators, " ").trim()

// One edit or adjacent transposition; short terms and version numbers stay literal.
private fun oneModelSearchTypo(
  query: String,
  word: String,
): Boolean {
  if (kotlin.math.abs(query.length - word.length) > 1 || !word.all(Char::isLetter)) return false
  val commonLength = minOf(query.length, word.length)
  var index = 0
  while (index < commonLength && query[index] == word[index]) index++
  if (index == commonLength) return true
  return when {
    query.length > word.length -> {
      query.regionMatches(index + 1, word, index, word.length - index)
    }

    query.length < word.length -> {
      query.regionMatches(index, word, index + 1, query.length - index)
    }

    query.regionMatches(index + 1, word, index + 1, query.length - index - 1) -> {
      true
    }

    else -> {
      index + 1 < commonLength && query[index] == word[index + 1] && query[index + 1] == word[index] &&
        query.regionMatches(index + 2, word, index + 2, query.length - index - 2)
    }
  }
}

internal enum class ChatModelPickerAction {
  Select,
  OpenProviders,
  Disabled,
}

internal fun thinkingSupportedForSelection(
  selectedModelRef: String?,
  catalog: List<GatewayModelSummary>,
): Boolean {
  val selected = selectedModelRef ?: return false
  return catalog.firstOrNull { it.providerQualifiedRef() == selected }?.thinkingLevels?.any { it.id != "off" } == true
}

/** Only unanimous published capability authorizes a request. Missing or conflicting data is unknown. */
internal fun fastModeCapabilityForSelection(
  selectedModelRef: String?,
  sessionModelProvider: String?,
  catalog: List<GatewayModelSummary>,
): Boolean? {
  val selected = selectedModelRef?.trim()?.takeIf(String::isNotEmpty) ?: return null
  val qualified = catalog.filter { it.providerQualifiedRef().equals(selected, ignoreCase = true) }
  val matches =
    qualified.ifEmpty {
      catalog.filter { it.id == selected && it.provider == sessionModelProvider }
    }
  return matches.map { it.supportsFastMode }.distinct().singleOrNull()
}

internal fun chatModelPickerAction(model: GatewayModelSummary): ChatModelPickerAction =
  when {
    model.manualSelectionAllowed == false -> ChatModelPickerAction.Disabled

    model.available != false -> ChatModelPickerAction.Select

    model.unavailableReason == GatewayModelUnavailableReason.MissingAuth ||
      model.unavailableReason == GatewayModelUnavailableReason.AuthFailed -> ChatModelPickerAction.OpenProviders

    else -> ChatModelPickerAction.Disabled
  }

internal fun chatModelUnavailableText(reason: GatewayModelUnavailableReason?): NativeText? =
  when (reason) {
    GatewayModelUnavailableReason.MissingAuth,
    GatewayModelUnavailableReason.AuthFailed,
    -> nativeText("Authentication needed")

    else -> null
  }

internal fun chatModelPickerChoices(
  catalog: List<GatewayModelSummary>,
  favorites: List<String>,
  recents: List<String>,
): List<GatewayModelSummary> {
  val choices = catalog.filter { it.manualSelectionAllowed != false }
  val modelsByRef = choices.associateBy { it.providerQualifiedRef() }
  return ((favorites + recents).mapNotNull(modelsByRef::get) + choices).distinctBy { it.providerQualifiedRef() }
}
