package ai.openclaw.app.push

import ai.openclaw.app.fullStableDigest
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal fun replyTag(run: String) = "openclaw-agent-finished-" + run.trim().take(80).trimEnd { it.isHighSurrogate() }

internal fun attentionTag(
  id: String,
  question: Boolean,
) = if (question) "openclaw-question-" + id.trim().take(80).trimEnd { it.isHighSurrogate() } else "openclaw-approval-$id"

private var shared: GatewayPushDedupe? = null

@Synchronized
internal fun Context.pushDedupe(): GatewayPushDedupe = shared ?: GatewayPushDedupe(getSharedPreferences("gateway.push.dedupe", Context.MODE_PRIVATE)).also { shared = it }

/** Keep the live notifier's own history and preview upgrades intact. Only cross-source duplicates lose. */
internal class GatewayPushDedupe(
  private val prefs: SharedPreferences? = null,
  private val now: () -> Long = System::currentTimeMillis,
) {
  // Persist only digests and signed timestamps, never routing information or message contents.
  private val seen =
    linkedMapOf<String, Long>().apply {
      prefs
        ?.all
        ?.mapNotNull { (key, value) -> (value as? Long)?.let { key to it } }
        ?.sortedBy { kotlin.math.abs(it.second) }
        ?.takeLast(256)
        ?.let { putAll(it) }
    }

  fun claimPush(
    gateway: String,
    payload: GatewayPushPayload,
    liveReady: Boolean,
  ): Boolean {
    // Pending and terminal approvals share a tag. Keep that tag for live suppression and
    // notification replacement, but remember each displayed version across process restarts.
    val version = if (payload.route is PushRoute.Approval) fullStableDigest(gateway, payload.tag, payload.title, payload.body) else null
    return claim(gateway, payload.tag, push = true, liveReady = liveReady, version = version)
  }

  @Synchronized
  fun claim(
    gateway: String,
    tag: String,
    push: Boolean,
    liveReady: Boolean = false,
    version: String? = null,
  ): Boolean {
    val time = now()
    seen.entries.removeAll { time - kotlin.math.abs(it.value) !in 0L until 300_000L }
    val key = fullStableDigest(gateway, tag)
    val previous = seen[key]
    if (!push && previous != null) return previous >= 0
    if (push) {
      if (version != null && version in seen) return false
      // Even after a reconnect, the live notifier cannot replace a push it did not post.
      val updatingPush = version != null && previous != null && previous < 0
      if (!updatingPush && (liveReady || previous != null)) return false
    }
    val stamp = if (push) -time.coerceAtLeast(1) else time
    seen.remove(key)
    seen[key] = stamp
    if (version != null) seen[version] = stamp
    while (seen.size > 256) seen.remove(seen.keys.first())
    prefs?.edit {
      clear()
      seen.forEach { (digest, stamp) -> putLong(digest, stamp) }
    }
    return true
  }
}
