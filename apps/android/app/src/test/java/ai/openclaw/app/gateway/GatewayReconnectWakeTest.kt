package ai.openclaw.app.gateway

import ai.openclaw.app.gateway.GatewayReconnectWake.Role
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 34, 36])
class GatewayReconnectWakeTest {
  private lateinit var app: Application
  private lateinit var wake: GatewayReconnectWake

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication()
    ShadowPowerManager.clearWakeLocks()
    wake = GatewayReconnectWake(app)
  }

  @Test
  fun anOutageHoldsOneBoundedWakeLockAndSchedulesAnIdleAlarm() {
    val startedAtMs = now()

    wake.setNeeded(Role.Operator, true)

    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
    assertTrue(lock.isHeld)
    assertEquals(GATEWAY_RECONNECT_WAKE_LOCK_TAG, shadowOf(lock).tag)
    val alarm = alarms().single()
    assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.getType())
    assertTrue(alarm.isAllowWhileIdle)
    assertEquals(startedAtMs + 30_000L, alarm.triggerAtMs)
    assertNotNull("The alarm must target the reconnect receiver", reconnectAlarmIntent(app))
  }

  @Test
  fun wakeLockExpiresAfterTwoMinutesWhileTheAlarmStaysArmed() {
    wake.setNeeded(Role.Operator, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())

    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS - 1)
    assertTrue(lock.isHeld)
    advance(2)
    assertFalse(lock.isHeld)

    // Failed attempts keep reporting the same outage. They must not buy more awake time.
    wake.setNeeded(Role.Operator, true)
    assertFalse(lock.isHeld)
    assertEquals(1, alarms().size)
  }

  @Test
  fun alarmsBackOffToTenMinutesAndHoldTheCpuForOneAttempt() {
    wake.setNeeded(Role.Operator, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
    val delays =
      List(7) {
        val alarm = alarms().single()
        val delayMs = alarm.triggerAtMs - now()
        advance(delayMs)
        assertTrue(wake.onAlarm())
        assertTrue(lock.isHeld)
        delayMs
      }
    assertEquals(listOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 600_000L, 600_000L), delays)

    advance(GATEWAY_RECONNECT_ALARM_WAKE_LOCK_MS + 1)
    assertFalse(lock.isHeld)
  }

  @Test
  fun anEarlyAlarmNeitherShortensNorExtendsTheTwoMinuteWindow() {
    wake.setNeeded(Role.Operator, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
    advance(30_000L)
    assertTrue(wake.onAlarm())

    advance(89_999L)
    assertTrue(lock.isHeld)
    advance(2)
    assertFalse(lock.isHeld)
  }

  @Test
  fun bothSocketsMustSettleBeforeTheWakeIsReleased() {
    wake.setNeeded(Role.Operator, true)
    wake.setNeeded(Role.Node, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())

    wake.setNeeded(Role.Operator, false)
    assertTrue(lock.isHeld)
    assertEquals(1, alarms().size)

    wake.setNeeded(Role.Node, false)
    assertFalse(lock.isHeld)
    assertTrue(alarms().isEmpty())
    assertFalse("A late alarm must not wake settled sessions", wake.onAlarm())
    assertTrue(alarms().isEmpty())
  }

  @Test
  fun aFlappingGatewayCannotHoldThePhoneAwakeButALaterOutageStartsFresh() {
    wake.setNeeded(Role.Operator, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
    advance(100_000L)
    wake.setNeeded(Role.Operator, false)
    advance(5_000L)
    wake.setNeeded(Role.Operator, true)
    advance(15_001L)
    assertFalse("The same outage keeps its original two-minute limit", lock.isHeld)

    wake.setNeeded(Role.Operator, false)
    advance(GATEWAY_RECONNECT_SETTLED_MS)
    wake.setNeeded(Role.Operator, true)
    assertTrue(lock.isHeld)
    assertEquals(now() + 30_000L, alarms().single().triggerAtMs)
  }

  @Test
  fun reconnectAndTalkNeverReleaseEachOthersWakeLock() {
    val talk =
      app
        .getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenClaw:TalkCall")
        .apply { setReferenceCounted(false) }
    talk.acquire()
    wake.setNeeded(Role.Operator, true)
    val reconnect = checkNotNull(ShadowPowerManager.getLatestWakeLock())

    wake.release()
    assertFalse(reconnect.isHeld)
    assertTrue(talk.isHeld)

    wake.setNeeded(Role.Operator, true)
    talk.release()
    assertTrue(reconnect.isHeld)
    assertFalse(talk.isHeld)
  }

  @Test
  fun refusedAlarmsAndWakeLocksNeverThrow() {
    for (refused in listOf(Context.ALARM_SERVICE, Context.POWER_SERVICE)) {
      ShadowPowerManager.clearWakeLocks()
      val restricted =
        GatewayReconnectWake(
          object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? {
              if (name == refused) throw SecurityException("refused")
              return super.getSystemService(name)
            }
          },
        )
      restricted.setNeeded(Role.Node, true)
      if (refused == Context.ALARM_SERVICE) {
        assertNotNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(alarms().isEmpty())
      } else {
        assertNull(ShadowPowerManager.getLatestWakeLock())
        assertEquals(1, alarms().size)
      }
      assertTrue(restricted.onAlarm())
      restricted.setNeeded(Role.Node, false)
      assertTrue(alarms().isEmpty())
    }
  }

  private fun reconnectAlarmIntent(context: Context): PendingIntent? =
    PendingIntent.getBroadcast(
      context,
      0,
      Intent(context, GatewayReconnectAlarmReceiver::class.java),
      PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

  private fun alarms() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms

  private fun now() = android.os.SystemClock.elapsedRealtime()

  private fun advance(ms: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
}
