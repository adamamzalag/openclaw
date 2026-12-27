package ai.openclaw.app.ui.ops

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.gateway.GatewayUpdateAvailableSummary
import ai.openclaw.app.operatorScopesAllowAdmin
import ai.openclaw.app.operatorScopesAllowRead
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal class OpsConnection(
  private val lease: GatewaySession.RequestLease,
  val revision: Long,
  val version: String?,
  roleAllowsAdmin: Boolean?,
  val availability: () -> GatewayUpdateAvailableSummary?,
  private val selected: () -> Boolean,
) {
  val gatewayId = lease.endpointStableId
  val current get() = lease.isCurrent() && selected()
  val admin = operatorScopesAllowAdmin(lease.operatorScopes) && roleAllowsAdmin != false
  val read = operatorScopesAllowRead(lease.operatorScopes)

  fun supports(method: String): Boolean = lease.supportsMethod(method)

  suspend fun request(
    method: String,
    params: String = "{}",
  ): JsonObject {
    fun authorized() =
      current && supports(method) &&
        when (method) {
          "update.status", "update.run" -> admin
          "system.info", "diagnostics.lanes", "sessions.list" -> read
          else -> false
        }
    check(authorized())
    val context = currentCoroutineContext()
    val result =
      lease.request(method, params, if (method.startsWith("update.")) 30_000 else 5_000) { enqueue ->
        context.ensureActive()
        check(authorized())
        enqueue()
      }
    context.ensureActive()
    check(current)
    return Json.parseToJsonElement(result).jsonObject
  }
}

@Composable
internal fun rememberOpsConnection(
  viewModel: MainViewModel,
  gatewayId: String?,
): OpsConnection? {
  val connected by viewModel.isConnected.collectAsState()
  val revision by viewModel.gatewayCatalogRevision.collectAsState()
  return remember(gatewayId, connected, revision) {
    if (connected && gatewayId != null) viewModel.gatewayOps(gatewayId, revision) else null
  }
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.field(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
