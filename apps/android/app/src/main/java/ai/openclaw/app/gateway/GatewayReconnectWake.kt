package ai.openclaw.app.gateway

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

internal const val GATEWAY_RECONNECT_WAKE_LOCK_TAG = "OpenClaw:GatewayReconnect"
internal const val GATEWAY_RECONNECT_WAKE_LOCK_MS = 120_000L

/** Covers one dial, its handshake, and a little scheduling delay after an alarm. */
internal const val GATEWAY_RECONNECT_ALARM_WAKE_LOCK_MS = GATEWAY_CONNECT_TIMEOUT_MS + 10_000L

/** A gateway that drops again this soon continues the same outage instead of earning a new wake-lock budget. */
internal const val GATEWAY_RECONNECT_SETTLED_MS = 60_000L

private val alarmDelaysMs = longArrayOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L)

/** Backoff between alarm wakes. Doze may stretch these further. */
internal fun gatewayReconnectAlarmDelayMs(step: Int): Long = alarmDelaysMs[step.coerceIn(alarmDelaysMs.indices)]

/**
 * Keeps gateway retries running while the phone sleeps. Coroutine timers stop with the CPU, so a
 * lost connection first gets a bounded wake lock and then alarms with increasing gaps.
 *
 * The sessions decide when a wake is needed and own every connection attempt. This class only
 * keeps the CPU available; its wake lock is separate from the one a Talk call holds.
 */
internal class GatewayReconnectWake(
  private val context: Context,
) {
  enum class Role { Operator, Node }

  private val logTag = "OpenClaw/ReconnectWake"
  private val lock = Any()
  private val waiting = mutableSetOf<Role>()
  private var wakeLock: PowerManager.WakeLock? = null
  private var wakeLockUntilMs = 0L
  private var alarmStep = 0
  private var settledAtMs: Long? = null

  /** Repeated calls with the same value change nothing, so a long outage cannot renew its wake lock. */
  fun setNeeded(
    role: Role,
    needed: Boolean,
  ) {
    synchronized(lock) {
      if (needed) {
        if (waiting.add(role) && waiting.size == 1) begin()
      } else if (waiting.remove(role) && waiting.isEmpty()) {
        end()
      }
    }
  }

  fun release() {
    synchronized(lock) {
      if (waiting.isEmpty()) return
      waiting.clear()
      end()
    }
  }

  /** Returns false for an alarm that lost the race with its own cancellation. */
  fun onAlarm(): Boolean =
    synchronized(lock) {
      if (waiting.isEmpty()) return false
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
    guarded("release") { wakeLock?.takeIf { it.isHeld }?.release() }
    guarded("cancel alarm") { context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent()) }
  }

  private fun holdWakeLock() {
    val remainingMs = wakeLockUntilMs - SystemClock.elapsedRealtime()
    if (remainingMs <= 0) return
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
  ) {
    try {
      block()
    } catch (err: RuntimeException) {
      Log.w(logTag, "$action refused: ${err::class.java.simpleName}")
    }
  }
}
