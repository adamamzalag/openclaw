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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 34, 36])
class GatewayReconnectWakeTest {
  private lateinit var app: Application
  private lateinit var wake: GatewayReconnectWake

  @Before
  fun setUp() {
    app = RuntimeEnvironment.getApplication()
    ShadowPowerManager.clearWakeLocks()
    wake = GatewayReconnectWake(app).apply { setServiceRunning(true) }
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

    wake.setNeeded(Role.Operator, false)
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
        ).apply { setServiceRunning(true) }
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

  @Test
  fun aStoppedServiceIgnoresLateFailuresUntilItRunsAgain() {
    wake.setNeeded(Role.Operator, true)
    val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())

    wake.setServiceRunning(false)
    // The attempt that was running at shutdown can still settle, fail, and be reported by both sockets.
    wake.setNeeded(Role.Operator, true)
    wake.setNeeded(Role.Operator, false)
    wake.setNeeded(Role.Operator, true)
    wake.setNeeded(Role.Node, true)

    assertFalse(lock.isHeld)
    assertTrue(alarms().isEmpty())
    assertFalse("A late alarm must not wake sessions without the service", wake.onAlarm())
    assertFalse(lock.isHeld)
    assertTrue(alarms().isEmpty())

    wake.setServiceRunning(true)
    assertTrue("The outage is still going on", lock.isHeld)
    assertEquals(1, alarms().size)
  }

  @Test
  fun nothingIsHeldBeforeTheServiceRuns() {
    val early = GatewayReconnectWake(app)

    early.setNeeded(Role.Operator, true)

    assertNull(ShadowPowerManager.getLatestWakeLock())
    assertTrue(alarms().isEmpty())
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun anAlarmInsideTheCurrentHoldDoesNotRenewIt() {
    wake.setNeeded(Role.Operator, true)
    val lock = faultyLock()
    lock.refuseAcquire = true

    advance(30_000L)
    assertTrue(wake.onAlarm())

    assertEquals(1, lock.acquires)
    assertTrue(lock.held())
    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS - 30_000L)
    assertFalse("The original timeout must survive the alarm", lock.held())
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun aRefusedRenewalLeavesNoUntimedWakeLock() {
    wake.setNeeded(Role.Operator, true)
    val lock = faultyLock()
    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS - 1)
    lock.refuseAcquire = true

    assertTrue(wake.onAlarm())

    assertEquals(2, lock.acquires)
    assertFalse(lock.held())
    assertEquals("Alarms still drive the retries", 1, alarms().size)
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun aRefusedRenewalAndReleaseIsCleanedUpByTheNextReport() {
    wake.setNeeded(Role.Operator, true)
    val lock = faultyLock()
    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS - 1)
    lock.refuseAcquire = true
    lock.refuseRelease = true
    assertTrue(wake.onAlarm())
    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS * 10)
    assertTrue("Android left the lock held without a timeout", lock.held())

    lock.refuseRelease = false
    wake.setNeeded(Role.Operator, true)

    assertFalse(lock.held())
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun everyLaterCallRetriesARefusedRelease() {
    for (cleanUp in listOf<() -> Unit>(
      { wake.setNeeded(Role.Operator, false) },
      { wake.setServiceRunning(true) },
      { wake.setServiceRunning(false) },
      { assertFalse(wake.onAlarm()) },
    )) {
      ShadowPowerManager.clearWakeLocks()
      wake = GatewayReconnectWake(app).apply { setServiceRunning(true) }
      wake.setNeeded(Role.Operator, true)
      val lock = faultyLock()
      lock.refuseRelease = true
      wake.setNeeded(Role.Operator, false)
      assertTrue(lock.held())
      assertTrue(alarms().isEmpty())

      lock.refuseRelease = false
      cleanUp()

      assertFalse(lock.held())
    }
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun aRefusedReleaseRetriesOnItsOwnButNotForever() {
    wake.setNeeded(Role.Operator, true)
    val lock = faultyLock()
    lock.refuseRelease = true
    wake.setServiceRunning(false)
    assertEquals(1, lock.releases)

    ShadowLooper.idleMainLooper(GATEWAY_RECONNECT_RELEASE_RETRY_MS, TimeUnit.MILLISECONDS)
    assertEquals(2, lock.releases)
    assertTrue(lock.held())
    lock.refuseRelease = false
    ShadowLooper.idleMainLooper(GATEWAY_RECONNECT_RELEASE_RETRY_MS, TimeUnit.MILLISECONDS)
    assertFalse(lock.held())
    assertEquals(3, lock.releases)

    wake.setServiceRunning(true)
    lock.refuseRelease = true
    wake.setServiceRunning(false)
    ShadowLooper.idleMainLooper(1, TimeUnit.HOURS)
    assertEquals(3 + 1 + GATEWAY_RECONNECT_RELEASE_RETRIES, lock.releases)
  }

  @Test
  @Config(shadows = [FaultyWakeLock::class])
  fun aNewOutageRestoresTheTimeoutOfALockThatCouldNotBeReleased() {
    wake.setNeeded(Role.Operator, true)
    val lock = faultyLock()
    lock.refuseRelease = true
    wake.setNeeded(Role.Operator, false)
    advance(GATEWAY_RECONNECT_SETTLED_MS)

    wake.setNeeded(Role.Operator, true)

    assertEquals(2, lock.acquires)
    assertTrue(lock.held())
    advance(GATEWAY_RECONNECT_WAKE_LOCK_MS)
    assertFalse(lock.held())
  }

  private fun faultyLock(): FaultyWakeLock = Shadow.extract(checkNotNull(ShadowPowerManager.getLatestWakeLock()))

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

/**
 * Follows Android 16's order for a lock without reference counting: acquire and release both drop
 * the pending timeout before calling the power service, so a refusal leaves a held lock untimed.
 */
@Implements(PowerManager.WakeLock::class)
class FaultyWakeLock : ShadowPowerManager.ShadowWakeLock() {
  var refuseAcquire = false
  var refuseRelease = false
  var acquires = 0
  var releases = 0
  private var heldUntilMs = 0L

  fun held(): Boolean = android.os.SystemClock.elapsedRealtime() < heldUntilMs

  @Implementation
  public override fun acquire(timeout: Long) {
    acquires += 1
    if (held()) heldUntilMs = Long.MAX_VALUE
    if (refuseAcquire) throw SecurityException("acquire refused")
    heldUntilMs = android.os.SystemClock.elapsedRealtime() + timeout
  }

  @Implementation
  public override fun release(flags: Int) {
    releases += 1
    if (held()) heldUntilMs = Long.MAX_VALUE
    if (refuseRelease) throw IllegalStateException("release refused")
    heldUntilMs = 0L
  }

  @Implementation
  public override fun isHeld(): Boolean = held()
}
