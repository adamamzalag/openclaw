package ai.openclaw.app.chat

import ai.openclaw.app.asArrayOrNull
import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.asStringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

internal data class SessionGroupCatalogSnapshot(
  val names: List<String> = emptyList(),
  val sectionOrder: List<String> = emptyList(),
  val localOnly: Boolean = false,
) {
  val orderedNames: List<String>
    get() = folderOrder(sectionOrder, names).mapNotNull { id -> id.removePrefix("category:").takeIf { id.startsWith("category:") && it in names } }
}

private val sidebarBuiltInSections = listOf("ungrouped", "groups", "work")

internal fun folderOrder(
  stored: List<String>,
  names: List<String>,
): List<String> {
  val missing = names.map { "category:$it" }.filterNot(stored::contains)
  val index = stored.indexOfFirst { it in sidebarBuiltInSections }.takeIf { it >= 0 } ?: stored.size
  return stored.take(index) + missing + stored.drop(index)
}

internal fun parseSessionGroupCatalog(payload: String): SessionGroupCatalogSnapshot? {
  val root = Json.parseToJsonElement(payload).asObjectOrNull() ?: return null
  val groups = root["groups"].asArrayOrNull() ?: return null
  val names =
    groups
      .map { it.asObjectOrNull() ?: return null }
      .sortedBy { it["position"]?.asStringOrNull()?.toIntOrNull() ?: Int.MAX_VALUE }
      .map { group ->
        val name = group["name"] as? JsonPrimitive ?: return null
        if (!name.isString || name.content.isBlank()) return null
        name.content.trim()
      }
  val order =
    root["sectionOrder"]
      ?.let { value ->
        val ids = value.asArrayOrNull() ?: return null
        ids.map {
          if (it !is JsonPrimitive || !it.isString || it.content.isBlank()) return null
          it.content
        }
      }.orEmpty()
  if (names.distinct().size != names.size || order.distinct().size != order.size) return null
  return SessionGroupCatalogSnapshot(names, order)
}

/**
 * Same section order as web `normalizeSessionSectionOrder` / Mac `orderedSections`.
 * Custom folders keep gateway order. Missing folders are inserted before the first
 * built-in. Unseen provider catalogs are inserted after `work`. Empty `work` is a
 * token only; the sidebar hides it when there are no coding rows.
 */
internal fun normalizeSidebarSectionOrder(
  stored: List<String>,
  knownGroups: List<String>,
  catalogIds: List<String>,
): List<String> {
  val groups = knownGroups.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
  val groupSet = groups.toSet()
  val catalogs = catalogIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
  val catalogSet = catalogs.toSet()
  val filtered = mutableListOf<String>()
  for (entry in stored) {
    val token = sidebarSectionToken(entry) ?: continue
    if (token.startsWith("category:") && token.removePrefix("category:") !in groupSet) continue
    if (token.startsWith("catalog:") && token.removePrefix("catalog:") !in catalogSet) continue
    if (token !in filtered) filtered.add(token)
  }
  val order = folderOrder(filtered, groups).toMutableList()
  sidebarBuiltInSections.forEachIndexed { index, sectionId ->
    if (sectionId in order) return@forEachIndexed
    if (index == 0) {
      order.add(sectionId)
    } else {
      order.add(order.indexOf(sidebarBuiltInSections[index - 1]) + 1, sectionId)
    }
  }
  val unseen = catalogs.map { "catalog:$it" }.filter { it !in order }
  val workIndex = order.indexOf("work")
  order.addAll(if (workIndex < 0) order.size else workIndex + 1, unseen)
  return order
}

private fun sidebarSectionToken(raw: String): String? {
  val trimmed = raw.trim()
  if (trimmed.isEmpty()) return null
  for (prefix in listOf("catalog:", "category:")) {
    if (!trimmed.startsWith(prefix)) continue
    val name = trimmed.removePrefix(prefix).trim()
    return if (name.isEmpty()) null else prefix + name
  }
  return trimmed.takeIf { it in sidebarBuiltInSections }
}
