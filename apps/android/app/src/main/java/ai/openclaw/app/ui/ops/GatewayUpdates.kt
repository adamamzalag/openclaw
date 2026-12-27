package ai.openclaw.app.ui.ops

import ai.openclaw.app.gateway.GatewayRequestDefinitiveFailure
import ai.openclaw.app.i18n.nativeString
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class UpdateOffer(
  val current: String?,
  val target: String?,
  val channel: String?,
  val branch: String? = null,
  val sha: String? = null,
  val summary: String? = null,
  val managed: Boolean = false,
) {
  val targetLabel get() = sha?.let { nativeString("\$version · \$commit", target ?: branch.orEmpty(), it.take(12)) } ?: target
}

private fun OpsConnection.offer(status: JsonObject?): UpdateOffer {
  val available = status?.obj("updateAvailable")
  val hello = if (status == null) availability() else null
  val schedule = status?.obj("schedule")
  val target = schedule?.obj("target")
  val install = schedule?.obj("install")
  val commits = available?.get("commits") as? JsonArray
  return UpdateOffer(
    current = version ?: available?.field("currentVersion") ?: hello?.currentVersion,
    target = available?.field("latestVersion") ?: target?.field("version") ?: hello?.latestVersion,
    channel = status?.field("effectiveChannel") ?: schedule?.field("channel") ?: available?.field("channel") ?: hello?.channel,
    branch = available?.field("upstreamRef") ?: target?.field("upstreamRef"),
    sha = available?.field("upstreamSha") ?: target?.field("upstreamSha"),
    summary = (commits?.firstOrNull() as? JsonObject)?.field("subject") ?: install?.obj("owner")?.field("updateHint"),
    managed = install?.field("kind") in setOf("host", "immutable", "unknown"),
  )
}

internal data class UpdateAttempt(
  val gatewayId: String,
  val revision: Long,
  val offer: UpdateOffer,
  val runId: String? = null,
)

internal class UpdateWatch {
  val pending = mutableStateOf<UpdateAttempt?>(null)

  fun retain(gatewayId: String?) {
    if (pending.value?.gatewayId != gatewayId) pending.value = null
  }
}

internal class GatewayUpdates(
  private val watch: UpdateWatch = UpdateWatch(),
) {
  var attempt by watch.pending
    private set
  var offer by mutableStateOf<UpdateOffer?>(null)
    private set
  var message by mutableStateOf<String?>(null)
    private set
  var loading by mutableStateOf(false)
    private set
  var running by mutableStateOf(false)
    private set
  var retryVerification by mutableStateOf(false)
    private set
  var confirmation by mutableStateOf<UpdateOffer?>(null)
    private set
  private var connection: OpsConnection? = null
  private var eligible by mutableStateOf(false)

  val canUpdate get() = eligible && !loading && !running && attempt == null && connection?.current == true

  fun bind(
    gatewayId: String?,
    client: OpsConnection?,
  ) {
    watch.retain(gatewayId)
    retryVerification = false
    connection = client?.takeIf { it.gatewayId == gatewayId && it.current }
    offer = connection?.offer(null)
    confirmation = null
    eligible = false
    running = false
    loading = false
    message = if (attempt != null) nativeString("Waiting for the Gateway to reconnect…") else null
  }

  fun review() {
    if (canUpdate) confirmation = offer
  }

  fun dismiss() {
    confirmation = null
  }

  suspend fun refresh(manual: Boolean = false) {
    val client = connection?.takeIf { it.current } ?: return
    if (loading || confirmation != null) return
    eligible = false
    loading = true
    val verifyingGit = attempt?.let { it.offer.sha != null && it.revision != client.revision } == true
    try {
      if (!client.admin || !client.supports("update.status")) {
        offer = client.offer(null)
        message =
          if (client.admin) {
            nativeString("This Gateway does not advertise update checks.")
          } else {
            nativeString("Read-only. Availability comes from the Gateway connection. Checking for new releases and installing require admin access.")
          }
        return
      }
      val refreshCheckout = verifyingGit || (manual && !running)
      val status =
        try {
          client.request("update.status", if (refreshCheckout) """{"refreshCheckout":true}""" else "{}")
        } catch (error: Exception) {
          currentCoroutineContext().ensureActive()
          if (!verifyingGit || client !== connection || !client.current) throw error
          client.request("update.status")
        }
      if (client === connection && client.current) applyStatus(client, status)
    } catch (_: Exception) {
      currentCoroutineContext().ensureActive()
      if (client === connection && client.current) {
        message =
          if (verifyingGit) {
            stillVerifying()
          } else {
            nativeString("Could not refresh update status. The last reading may be stale.")
          }
      }
    } finally {
      if (client === connection) loading = false
    }
  }

  private fun stillVerifying(): String {
    retryVerification = true
    return nativeString("Still verifying the installed commit. Retry to check again.")
  }

  private fun applyStatus(
    client: OpsConnection,
    status: JsonObject,
  ) {
    check("updateAvailable" in status)
    retryVerification = false
    val latest = client.offer(status)
    offer = latest
    val active = status.obj("activeRun")
    val last = status.obj("lastRun")
    val schedule = status.obj("schedule")
    val applying = schedule?.obj("campaign")?.field("state") == "applying"
    running = active != null || applying
    val pending = attempt
    val expectedSha = pending?.offer?.sha
    val currentSha = schedule?.obj("install")?.obj("git")?.field("currentSha")
    val run = last?.takeIf { pending?.runId != null && it.field("runId") == pending.runId }
    val failure = run?.field("status") in setOf("failed", "rolled-back", "skipped")
    eligible =
      client.supports("update.run") && !latest.managed && latest.current != null && latest.targetLabel != null &&
      (latest.current != latest.target || latest.sha != null)
    message =
      when {
        failure -> {
          attempt = null
          run.failureMessage()
        }

        expectedSha != null && client.revision != pending.revision && currentSha == null -> {
          stillVerifying()
        }

        running -> {
          updatePhase(active?.field("phase"))
        }

        pending != null && client.revision != pending.revision -> {
          val expected = pending.offer
          val verified = if (expectedSha != null) currentSha == expectedSha else client.version != null && client.version == expected.target
          attempt = null
          if (verified) {
            nativeString("Verified after reconnect: \$version", client.version ?: expected.targetLabel.orEmpty())
          } else {
            nativeString("Could not verify \$target after reconnect. Check the current Gateway version.", expected.targetLabel.orEmpty())
          }
        }

        pending != null && run?.field("status") == "succeeded" -> {
          nativeString("Waiting for restart and version verification…")
        }

        pending != null -> {
          attempt = null
          nativeString("No matching update is running. Check the Gateway before retrying.")
        }

        latest.managed -> {
          nativeString("This installation is managed outside the Gateway.")
        }

        !client.supports("update.run") -> {
          nativeString("This Gateway does not advertise update installation.")
        }

        last?.field("status") in setOf("failed", "rolled-back", "skipped") -> {
          last.failureMessage()
        }

        else -> {
          null
        }
      }
  }

  suspend fun confirm() {
    val reviewed = confirmation ?: return
    confirmation = null
    val client = connection ?: return
    if (!canUpdate || reviewed != offer) return
    loading = true
    eligible = false
    message = nativeString("Checking the update target…")
    try {
      val status = client.request("update.status", """{"refreshCheckout":true}""")
      if (client !== connection || !client.current) return
      applyStatus(client, status)
      if (running || !eligible || offer != reviewed) {
        if (!running) message = nativeString("The update changed. Review the new details before continuing.")
        return
      }
      eligible = false
      val pending = UpdateAttempt(client.gatewayId, client.revision, reviewed)
      attempt = pending
      message = nativeString("Starting Gateway update…")
      val result = client.request("update.run")
      if (client !== connection) return
      val id = result.field("runId")
      if (result["ok"] == JsonPrimitive(true) && id != null) {
        attempt = pending.copy(runId = id)
        running = true
        message = nativeString("Update accepted. Waiting for progress…")
      } else {
        if (result["ok"] == JsonPrimitive(false)) attempt = null
        message = result.field("message") ?: result.obj("result").failureMessage()
      }
    } catch (error: Exception) {
      currentCoroutineContext().ensureActive()
      if (client !== connection) return
      if (error is GatewayRequestDefinitiveFailure) attempt = null
      message =
        if (attempt == null) {
          nativeString("Could not start the update. Refresh and check Gateway permissions.")
        } else {
          nativeString("Submission was interrupted. Refresh to check progress before retrying.")
        }
    } finally {
      if (client === connection) loading = false
    }
  }
}

private fun JsonObject?.failureMessage(): String = this?.field("reason")?.let { nativeString("Update did not complete: \$reason", it) } ?: nativeString("Update did not complete. Refresh to check status.")

private fun updatePhase(phase: String?): String =
  when (phase) {
    "staging" -> nativeString("Preparing the release…")
    "validating" -> nativeString("Validating the release…")
    "repairing" -> nativeString("Repairing the installation…")
    "activating" -> nativeString("Activating the release…")
    "restarting" -> nativeString("Restarting the Gateway…")
    "verifying" -> nativeString("Verifying the installation…")
    else -> nativeString("Gateway update in progress…")
  }
