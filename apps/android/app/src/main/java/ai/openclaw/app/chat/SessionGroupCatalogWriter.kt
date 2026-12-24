package ai.openclaw.app.chat

import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.operatorScopesAllowRead
import ai.openclaw.app.operatorScopesAllowWrite
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal sealed interface FolderEdit {
  data class Create(
    val name: String,
  ) : FolderEdit

  data class Rename(
    val name: String,
    val to: String,
  ) : FolderEdit

  data class Delete(
    val name: String,
  ) : FolderEdit

  data class Move(
    val name: String,
    val up: Boolean,
  ) : FolderEdit

  data class Assign(
    val key: String,
    val folder: String?,
    val create: Boolean = false,
    /** The session the move was opened for; another session can reuse [key] before it is sent. */
    val expectedSessionId: String? = null,
  ) : FolderEdit

  data class NewChat(
    val name: String,
  ) : FolderEdit
}

internal data class FolderOwner(
  val gatewayId: String?,
  val epoch: Long,
  val agentId: String?,
)

private const val LIST = "sessions.groups.list"
private const val CREATE = "sessions.groups.create"
private const val RENAME = "sessions.groups.rename"
private const val DELETE = "sessions.groups.delete"
private const val PUT = "sessions.groups.put"

internal fun GatewaySession.RequestLease.legacyFolders(): Boolean = methodsKnown && listOf(LIST, CREATE, RENAME, DELETE, PUT, "sessions.groups.update", "sessions.groups.defaults").none(::supportsMethod)

internal class SessionGroupCatalogWriter(
  private val lease: GatewaySession.RequestLease,
  private val agentId: String,
  private val withOwner: (() -> Unit) -> Unit,
  private val publish: (SessionGroupCatalogSnapshot) -> Unit,
) {
  var membershipAttempted = false
    private set

  private fun requireSupport(method: String) {
    check(lease.supportsMethod(method)) { nativeString("Update the Gateway to use this folder action.") }
  }

  private suspend fun request(
    method: String,
    params: String,
  ): String {
    requireSupport(method)
    check(lease.isCurrent()) { nativeString("Gateway unavailable") }
    return lease.request(method, params, withEnqueue = withOwner)
  }

  suspend fun read(): SessionGroupCatalogSnapshot {
    check(operatorScopesAllowRead(lease.operatorScopes)) { nativeString("Folder access denied.") }
    return checkNotNull(parseSessionGroupCatalog(request(LIST, "{}"))) { nativeString("Could not load folders.") }
  }

  suspend fun refresh() = publish(read())

  suspend fun assign(edit: FolderEdit.Assign) {
    check(operatorScopesAllowWrite(lease.operatorScopes)) { nativeString("Folders are read-only.") }
    requireSupport("sessions.patch")
    membershipAttempted = true
    request(
      "sessions.patch",
      buildJsonObject {
        put("key", edit.key)
        put("agentId", agentId)
        edit.expectedSessionId
          ?.trim()
          ?.takeIf { it.isNotEmpty() }
          ?.let { put("expectedSessionId", it) }
        put("category", edit.folder?.let(::JsonPrimitive) ?: JsonNull)
      }.toString(),
    )
  }

  suspend fun write(edit: FolderEdit) {
    check(operatorScopesAllowWrite(lease.operatorScopes)) { nativeString("Folders are read-only.") }
    requireSupport(LIST)
    var attempted = false
    var moved: Pair<String, String>? = null

    suspend fun mutate(
      method: String,
      params: String,
    ) {
      requireSupport(method)
      attempted = true
      if (method == RENAME || method == DELETE) membershipAttempted = true
      request(method, params)
    }

    suspend fun put(
      names: List<String>,
      order: List<String>,
    ) {
      val params =
        buildJsonObject {
          putJsonArray("names") { names.forEach { add(JsonPrimitive(it)) } }
          putJsonArray("sectionOrder") { order.forEach { add(JsonPrimitive(it)) } }
        }
      mutate(PUT, params.toString())
    }
    val result =
      runCatchingCancellable {
        when (edit) {
          is FolderEdit.Create -> {
            if (lease.supportsMethod(CREATE)) {
              mutate(CREATE, buildJsonObject { put("name", edit.name) }.toString())
            } else {
              requireSupport(PUT)
              val fresh = read()
              if (edit.name !in fresh.names) put(fresh.names + edit.name, fresh.sectionOrder) else publish(fresh)
            }
          }

          is FolderEdit.Rename -> {
            mutate(
              RENAME,
              buildJsonObject {
                put("name", edit.name)
                put("to", edit.to)
              }.toString(),
            )
          }

          is FolderEdit.Delete -> {
            mutate(DELETE, buildJsonObject { put("name", edit.name) }.toString())
          }

          is FolderEdit.Move -> {
            requireSupport(PUT)
            val fresh = read()
            val names = fresh.orderedNames.toMutableList()
            val index = names.indexOf(edit.name)
            val next = index + if (edit.up) -1 else 1
            if (index < 0 || next !in names.indices) {
              publish(fresh)
              error(nativeString("Folders changed. Check the new order."))
            }
            val other = names[next]
            val order = folderOrder(fresh.sectionOrder, fresh.names).toMutableList()
            java.util.Collections.swap(order, order.indexOf("category:${edit.name}"), order.indexOf("category:$other"))
            java.util.Collections.swap(names, index, next)
            moved = names[minOf(index, next)] to names[maxOf(index, next)]
            put(names, order)
          }

          is FolderEdit.Assign -> {
            requireSupport("sessions.patch")
            if (edit.create && edit.folder != null) write(FolderEdit.Create(edit.folder))
            attempted = true
            assign(edit)
          }

          is FolderEdit.NewChat -> {
            error("sessions.create")
          }
        }
      }
    if (attempted) {
      val refreshed = runCatchingCancellable { read().also(publish) }
      result.getOrThrow()
      val catalog = refreshed.getOrNull() ?: error(nativeString("Folder change could not be verified. Refresh to check."))
      val confirmed =
        when (edit) {
          is FolderEdit.Create -> edit.name in catalog.names
          is FolderEdit.Rename -> edit.to in catalog.names && edit.name !in catalog.names
          is FolderEdit.Delete -> edit.name !in catalog.names
          is FolderEdit.Move -> moved?.let { (a, b) -> a in catalog.names && catalog.orderedNames.indexOf(a) < catalog.orderedNames.indexOf(b) } == true
          else -> true
        }
      check(confirmed) { nativeString("Folder change could not be verified. Refresh to check.") }
    }
    result.getOrThrow()
  }
}
