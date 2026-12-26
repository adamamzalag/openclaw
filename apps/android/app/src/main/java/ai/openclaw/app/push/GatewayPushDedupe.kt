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

  @Synchronized
  fun claim(
    gateway: String,
    tag: String,
    push: Boolean,
    liveReady: Boolean = false,
  ): Boolean {
    if (push && liveReady) return false
    val time = now()
    seen.entries.removeAll { time - kotlin.math.abs(it.value) !in 0L until 300_000L }
    val key = fullStableDigest(gateway, tag)
    seen[key]?.let { return !push && it >= 0 }
    if (seen.size >= 256) seen.remove(seen.keys.first())
    seen[key] = if (push) -time.coerceAtLeast(1) else time
    prefs?.edit {
      clear()
      seen.forEach { (digest, stamp) -> putLong(digest, stamp) }
    }
    return true
  }
}
