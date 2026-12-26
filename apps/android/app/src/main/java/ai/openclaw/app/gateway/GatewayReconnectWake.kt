package ai.openclaw.app.gateway

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

internal const val GATEWAY_RECONNECT_WAKE_LOCK_TAG = "OpenClaw:GatewayReconnect"
internal const val GATEWAY_RECONNECT_WAKE_LOCK_MS = 120_000L

/** Covers one dial, its handshake, and a little scheduling delay after an alarm. */
internal const val GATEWAY_RECONNECT_ALARM_WAKE_LOCK_MS = GATEWAY_CONNECT_TIMEOUT_MS + 10_000L

/** A gateway that drops again this soon continues the same outage instead of earning a new wake-lock budget. */
internal const val GATEWAY_RECONNECT_SETTLED_MS = 60_000L

/** Android drops a wake lock's timeout before releasing it, so a refused release needs its own retries. */
internal const val GATEWAY_RECONNECT_RELEASE_RETRY_MS = 1_000L
internal const val GATEWAY_RECONNECT_RELEASE_RETRIES = 5

private val alarmDelaysMs = longArrayOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L)

/** Backoff between alarm wakes. Doze may stretch these further. */
internal fun gatewayReconnectAlarmDelayMs(step: Int): Long = alarmDelaysMs[step.coerceIn(alarmDelaysMs.indices)]

/**
 * Keeps gateway retries running while the phone sleeps. Coroutine timers stop with the CPU, so a
 * lost connection first gets a bounded wake lock and then alarms with increasing gaps.
 *
 * The sessions decide when a wake is needed and own every connection attempt. This class only
 * keeps the CPU available; its wake lock is separate from the one a Talk call holds.
 *
 * It holds nothing unless [setServiceRunning] says the foreground service is running. The runtime
 * outlives that service, so its sessions can still report failures after the service is destroyed.
 */
internal class GatewayReconnectWake(
  private val context: Context,
) {
  enum class Role { Operator, Node }

  private val logTag = "OpenClaw/ReconnectWake"
  private val lock = Any()
  private val mainHandler = Handler(Looper.getMainLooper())
  private val releaseRetry = Runnable { synchronized(lock) { retryRefusedRelease() } }
  private val waiting = mutableSetOf<Role>()
  private var serviceRunning = false
  private var wakeLock: PowerManager.WakeLock? = null
  private var wakeLockUntilMs = 0L

  /** When Android's own timeout ends the current hold. */
  private var wakeLockTimeoutAtMs = 0L

  /** The lock is still held, without a timeout, because Android refused to release it. */
  private var releaseRefused = false
  private var releaseRetries = 0
  private var alarmStep = 0
  private var settledAtMs: Long? = null

  /** Repeated calls with the same value change nothing, so a long outage cannot renew its wake lock. */
  fun setNeeded(
    role: Role,
    needed: Boolean,
  ) {
    synchronized(lock) {
      retryRefusedRelease()
      val changed = if (needed) waiting.add(role) && waiting.size == 1 else waiting.remove(role) && waiting.isEmpty()
      if (!changed || !serviceRunning) return
      if (needed) begin() else end()
    }
  }

  /** Stopping releases everything at once. An outage that is still going on resumes with the next service. */
  fun setServiceRunning(running: Boolean) {
    synchronized(lock) {
      retryRefusedRelease()
      if (serviceRunning == running) return
      serviceRunning = running
      if (waiting.isEmpty()) return
      if (running) begin() else end()
    }
  }

  /** Returns false for an alarm that lost the race with its own cancellation. */
  fun onAlarm(): Boolean =
    synchronized(lock) {
      retryRefusedRelease()
      if (!serviceRunning || waiting.isEmpty()) return false
      // Android may sleep again as soon as the broadcast ends, before the dial finishes.
      wakeLockUntilMs = maxOf(wakeLockUntilMs, SystemClock.elapsedRealtime() + GATEWAY_RECONNECT_ALARM_WAKE_LOCK_MS)
      holdWakeLock()
      alarmStep += 1
      scheduleAlarm()
      true
    }

  private fun begin() {
    val nowMs = SystemClock.elapsedRealtime()
    if (settledAtMs?.let { nowMs - it < GATEWAY_RECONNECT_SETTLED_MS } != true) {
      wakeLockUntilMs = nowMs + GATEWAY_RECONNECT_WAKE_LOCK_MS
      alarmStep = 0
    }
    holdWakeLock()
    scheduleAlarm()
  }

  private fun end() {
    settledAtMs = SystemClock.elapsedRealtime()
    releaseWakeLock()
    guarded("cancel alarm") { context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent()) }
  }

  private fun holdWakeLock() {
    val remainingMs = wakeLockUntilMs - SystemClock.elapsedRealtime()
    if (remainingMs <= 0) return
    // Renewing replaces the running timeout, so leave a hold that already lasts long enough alone.
    if (!releaseRefused && wakeLockTimeoutAtMs >= wakeLockUntilMs && wakeLock?.isHeld == true) return
    val acquired =
      guarded("acquire") {
        val held =
          wakeLock
            ?: context
              .getSystemService(PowerManager::class.java)
              .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, GATEWAY_RECONNECT_WAKE_LOCK_TAG)
              .apply { setReferenceCounted(false) }
              .also { wakeLock = it }
        held.acquire(remainingMs)
      }
    if (acquired) {
      wakeLockTimeoutAtMs = wakeLockUntilMs
      clearRefusedRelease()
    } else {
      // A refused renewal has already lost its timeout. Losing the hold is safer than keeping it forever.
      releaseWakeLock()
    }
  }

  private fun releaseWakeLock() {
    val held = wakeLock?.takeIf { it.isHeld }
    if (held == null || guarded("release") { held.release() }) {
      clearRefusedRelease()
      return
    }
    releaseRefused = true
    mainHandler.removeCallbacks(releaseRetry)
    if (releaseRetries < GATEWAY_RECONNECT_RELEASE_RETRIES) {
      releaseRetries += 1
      mainHandler.postDelayed(releaseRetry, GATEWAY_RECONNECT_RELEASE_RETRY_MS)
    }
  }

  /** Every later call tries once more, so cleanup does not depend on the timed retries alone. */
  private fun retryRefusedRelease() {
    if (releaseRefused) releaseWakeLock()
  }

  private fun clearRefusedRelease() {
    releaseRefused = false
    releaseRetries = 0
    mainHandler.removeCallbacks(releaseRetry)
  }

  private fun scheduleAlarm() {
    guarded("schedule alarm") {
      // Inexact on purpose: exact alarms need a permission the user can revoke.
      context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
        AlarmManager.ELAPSED_REALTIME_WAKEUP,
        SystemClock.elapsedRealtime() + gatewayReconnectAlarmDelayMs(alarmStep),
        alarmIntent(),
      )
    }
  }

  private fun alarmIntent(): PendingIntent =
    PendingIntent.getBroadcast(
      context,
      0,
      Intent(context, GatewayReconnectAlarmReceiver::class.java),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  /** A device that refuses alarms or wake locks still has the session's own retry timer. */
  private inline fun guarded(
    action: String,
    block: () -> Unit,
  ): Boolean =
    try {
      block()
      true
    } catch (err: RuntimeException) {
      Log.w(logTag, "$action refused: ${err::class.java.simpleName}")
      false
    }
}
