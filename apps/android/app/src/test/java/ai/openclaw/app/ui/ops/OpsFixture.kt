package ai.openclaw.app.ui.ops

import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.gateway.GatewayUpdateAvailableSummary

internal fun opsConnection(
  scopes: List<String> = listOf("operator.admin"),
  methods: Set<String> = setOf("update.status", "update.run", "system.info", "diagnostics.lanes", "sessions.list"),
  id: String = "gateway",
  revision: Long = 1,
  version: String = "1.0",
  roleAllowsAdmin: Boolean? = null,
  selected: () -> Boolean = { true },
  request: suspend (String, String?) -> String,
): OpsConnection =
  OpsConnection(
    GatewaySession.RequestLease(
      endpointStableId = id,
      operatorScopes = scopes,
      advertisedMethods = methods,
    ) { method, params, _, enqueue ->
      var sent = false
      enqueue { sent = true }
      check(sent)
      request(method, params)
    },
    revision,
    version,
    roleAllowsAdmin,
    { GatewayUpdateAvailableSummary(version, "2.0", "beta") },
    selected,
  )
