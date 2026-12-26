package ai.openclaw.app.push

import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

private typealias Lease = GatewaySession.RequestLease

private class PushConnection(
  val lease: Lease,
  val liveAlerts: () -> Boolean,
)

private val webKey = Regex("[A-Za-z0-9_-]{1,512}")

internal fun validSubscription(
  endpoint: String,
  p256dh: String,
  auth: String,
): Boolean {
  if (endpoint.length !in 1..2048 || !endpoint.startsWith("https://") || !webKey.matches(p256dh) || !webKey.matches(auth)) return false
  val uri = runCatching { URI(endpoint) }.getOrNull() ?: return false
  return !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawFragment == null
}

/** UnifiedPush chooses one distributor per application, but each Gateway owns its own instance and keys. */
internal class GatewayPushRegistrar(
  private val store: PushStore,
  private val distributor: PushDistributor,
  private val clearNotices: (String) -> Unit = {},
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
  private val connections = ConcurrentHashMap<String, PushConnection>()
  private val lock = Mutex()
  private val attempts = mutableMapOf<String, Any>()
  private val statuses = mutableMapOf<String, PushStatus>()
  val settings = MutableStateFlow<Map<String, PushSettings>>(emptyMap())

  private fun lease(id: String) = connections[id]?.lease?.takeIf { it.isCurrent() }

  private fun save(
    id: String,
    registration: PushRegistration?,
  ) {
    val prefs = store.read()
    val gateways = if (registration == null) prefs.gateways - id else prefs.gateways + (id to registration)
    store.write(prefs.copy(gateways = gateways))
  }

  private fun publish(id: String) {
    val prefs = store.read()
    val registration = prefs.gateways[id] ?: PushRegistration()
    val services = distributor.available()
    val selected = selectDistributor(services, distributor.builtin, prefs.distributor)
    val status =
      when {
        !registration.enabled -> PushStatus.Off
        selected == null -> PushStatus.Unavailable
        else -> statuses[id] ?: if (registration.subscription != null) PushStatus.Connected else PushStatus.Idle
      }
    val state = PushSettings(registration.enabled, services, selected, status, status == PushStatus.Connected && lease(id) != null)
    settings.update { it + (id to state) }
  }

  private fun update(
    id: String,
    action: suspend () -> Unit,
  ) = scope.launch {
    lock.withLock {
      runCatching {
        action()
        publish(id)
      }.onFailure {
        statuses[id] = PushStatus.Failed
        runCatching { publish(id) }.onFailure {
          settings.update { states -> states + (id to (states[id] ?: PushSettings()).copy(status = PushStatus.Failed, canTest = false)) }
        }
      }
    }
  }

  fun refresh(id: String) = update(id) {}

  fun ready(
    lease: Lease,
    liveAlerts: () -> Boolean,
  ) = update(lease.endpointStableId) {
    if (!lease.isCurrent()) return@update
    val id = lease.endpointStableId
    connections[id] = PushConnection(lease, liveAlerts)
    register(id)
  }

  private suspend fun register(id: String) {
    val connection = lease(id) ?: return
    val registration = cleanRetired(id, store.read().gateways[id] ?: PushRegistration())
    if (!registration.enabled) return
    val service = selectDistributor(distributor.available(), distributor.builtin, store.read().distributor) ?: return
    val response = checkNotNull(withTimeoutOrNull(6_000) { connection.requestAwaitingStartup("push.web.vapidPublicKey", "{}", 5_000) })
    val key =
      Json
        .parseToJsonElement(response)
        .jsonObject
        .getValue("vapidPublicKey")
        .jsonPrimitive.content
    require(key.length == 87 && webKey.matches(key))
    if (!connection.isCurrent()) return
    distributor.register(id, service, key)
    val attempt = Any()
    attempts[id] = attempt
    statuses[id] = PushStatus.Registering
    scope.launch {
      kotlinx.coroutines.delay(30_000)
      lock.withLock {
        if (attempts[id] === attempt && statuses[id] == PushStatus.Registering) {
          statuses[id] = PushStatus.Failed
          settings.update { states -> states[id]?.let { states + (id to it.copy(status = PushStatus.Failed)) } ?: states }
        }
      }
    }
  }

  fun endpoint(
    id: String,
    url: String,
    publicKey: String,
    auth: String,
  ) = update(id) {
    val old = store.read().gateways[id]?.takeIf { it.enabled } ?: return@update
    require(validSubscription(url, publicKey, auth))
    val connection = lease(id) ?: return@update
    // Track a possible orphan for cleanup without replacing the confirmed delivery binding.
    if (url != old.endpoint) save(id, old.copy(retired = (old.retired - url + url).takeLast(8)))
    val params =
      buildJsonObject {
        put("endpoint", url)
        putJsonObject("keys") {
          put("p256dh", publicKey)
          put("auth", auth)
        }
      }
    val response = connection.request("push.web.subscribe", params.toString(), 5_000)
    val subscription =
      Json
        .parseToJsonElement(response)
        .jsonObject
        .getValue("subscriptionId")
        .jsonPrimitive.content
    val preferences =
      buildJsonObject {
        put("endpoint", url)
        put("scope", "device")
        putJsonObject("preferences") {
          put("enabled", true)
          put("label", "")
          put("detailLevel", "private")
          putJsonObject("categories") {
            put("agentFinished", true)
            put("agentQuestion", true)
          }
        }
      }
    connection.request("push.web.preferences.set", preferences.toString(), 5_000)
    val viewer =
      runCatching {
        Json
          .parseToJsonElement(connection.request("users.self", "{}", 3_000))
          .jsonObject["profile"]
          ?.jsonObject
          ?.get("id")
          ?.jsonPrimitive
          ?.content
      }.getOrElse { old.viewer }?.takeIf { it.isNotBlank() }
    check(connection.isCurrent())
    val retired = (old.retired + listOfNotNull(old.endpoint)).distinct().filterNot { it == url }.takeLast(8)
    val confirmed = old.copy(endpoint = url, subscription = subscription, viewer = viewer, retired = retired)
    save(id, confirmed)
    if (retired.isNotEmpty()) cleanRetired(id, confirmed)
    attempts.remove(id)
    statuses[id] = PushStatus.Connected
  }

  private suspend fun cleanRetired(
    id: String,
    registration: PushRegistration,
  ): PushRegistration {
    val connection = lease(id)
    val remaining =
      registration.retired.filter { url ->
        connection == null ||
          runCatching {
            connection.request("push.web.unsubscribe", buildJsonObject { put("endpoint", url) }.toString(), 2_000)
          }.isFailure
      }
    return registration.copy(retired = remaining).also { save(id, it) }
  }

  private suspend fun retire(
    id: String,
    enabled: Boolean,
    unregister: Boolean = true,
  ) {
    val old = store.read().gateways[id] ?: PushRegistration()
    val inactive = PushRegistration(enabled, retired = (old.retired + listOfNotNull(old.endpoint)).distinct().takeLast(8))
    save(id, inactive)
    runCatching { clearNotices(id) }
    if (unregister) runCatching { distributor.unregister(id) }
    attempts.remove(id)
    statuses.remove(id)
    cleanRetired(id, inactive)
  }

  fun setEnabled(
    id: String,
    enabled: Boolean,
  ) = update(id) {
    if (!enabled) {
      retire(id, false)
    } else {
      save(id, (store.read().gateways[id] ?: PushRegistration()).copy(enabled = true))
      register(id)
    }
  }

  fun select(
    id: String,
    service: String,
  ) = update(id) {
    require(service in distributor.available())
    val prefs = store.read()
    val ids = prefs.gateways.filterValues { it.enabled }.keys + id
    if (prefs.distributor != service) {
      for (gateway in ids) {
        if (prefs.gateways[gateway]?.enabled == true) retire(gateway, true)
      }
      store.write(store.read().copy(distributor = service))
    }
    for (gateway in ids) {
      runCatching { register(gateway) }.onFailure { statuses[gateway] = PushStatus.Failed }
      publish(gateway)
    }
  }

  fun revoked(id: String) =
    update(id) {
      if (store.read().gateways[id]?.enabled == true) retire(id, true, unregister = false)
    }

  fun failed(id: String) = update(id) { statuses[id] = PushStatus.Failed }

  suspend fun forget(id: String) =
    withContext(Dispatchers.IO) {
      lock.withLock {
        if (id in store.read().gateways) retire(id, false)
        connections.remove(id)
        save(id, null)
        settings.update { it - id }
      }
    }

  // Cleanup bookkeeping must not invalidate an in-flight push for the same subscription.
  fun registration(id: String): PushRegistration? {
    val current = store.read().gateways[id] ?: return null
    if (!current.enabled || current.subscription == null) return null
    return current.copy(retired = emptyList())
  }

  suspend fun liveReady(id: String): Boolean {
    val connection = connections[id] ?: return false
    if (!connection.lease.isCurrent() || !connection.liveAlerts()) return false
    // Doze can leave a locally READY connection half-open. Require a round trip on this exact socket.
    return withTimeoutOrNull(1_500) {
      runCatching {
        connection.lease.request("health", "{}", 1_400)
        connection.lease.isCurrent() && connection.liveAlerts()
      }.getOrDefault(false)
    } == true
  }

  suspend fun test(id: String): Boolean =
    withContext(Dispatchers.IO) {
      runCatching {
        val expected = registration(id)?.subscription ?: return@runCatching false
        val response = lease(id)?.request("push.web.test", "{}", 15_000) ?: return@runCatching false
        Json.parseToJsonElement(response).jsonObject.getValue("results").jsonArray.any {
          val result = it as? JsonObject ?: return@any false
          result["subscriptionId"]?.jsonPrimitive?.content == expected && result["ok"]?.jsonPrimitive?.content == "true"
        }
      }.getOrDefault(false)
    }
}
