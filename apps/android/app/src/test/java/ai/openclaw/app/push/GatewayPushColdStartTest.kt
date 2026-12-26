package ai.openclaw.app.push

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GatewayPushColdStartTest {
  private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)

  private fun tap(token: String) = Intent("ai.openclaw.app.action.OPEN_GATEWAY_PUSH").setIdentifier(token)

  @Test
  fun authenticatesColdTapAndIgnoresUntrustedIntentData() {
    val token = PushTapStore { prefs }.mint("gw", "approve/id", "viewer")
    val cold = PushTapStore { prefs }
    assertNull(cold.take(tap(UUID.randomUUID().toString())))
    assertNull(cold.take(Intent().setIdentifier(token)))
    val actual = requireNotNull(cold.take(tap(token).putExtra("gateway", "other").putExtra("url", "https://example.test")))
    assertEquals("gw", actual.gateway)
    assertEquals("approve/id", actual.path)
    assertEquals("viewer", actual.viewer)
    assertNull(PushTapStore { prefs }.take(tap(token)))
  }

  @Test
  fun forgettingAGatewayRetiresOnlyItsPendingTaps() {
    val store = PushTapStore { prefs }
    val removed = tap(store.mint("removed", "ask/id", null))
    val kept = tap(store.mint("kept", "chat/main", null))
    store.forget("removed")
    assertNull(store.take(removed))
    assertEquals("kept", store.take(kept)?.gateway)
  }

  @Test
  fun changedApprovalReplacesPendingPushEvenAfterRestartAndReconnect() {
    fun approval(body: String) =
      requireNotNull(
        GatewayPushPayload.parse("""{"title":"Approval","body":"$body","tag":"openclaw-approval-1","url":"approve/1"}""".toByteArray()),
      )

    val pending = approval("Review this request in OpenClaw.")
    val resolved = approval("This approval is no longer pending.")
    assertEquals(pending.tag, resolved.tag)
    assertTrue(GatewayPushDedupe(prefs).claimPush("gw", pending, liveReady = false))
    val cold = GatewayPushDedupe(prefs)
    assertFalse(cold.claimPush("gw", pending, liveReady = false))
    assertFalse(cold.claim("gw", pending.tag, push = false))
    assertTrue(cold.claimPush("gw", resolved, liveReady = true))
    assertFalse(cold.claimPush("gw", resolved, liveReady = false))
    assertFalse(cold.claimPush("gw", pending, liveReady = false))
    assertFalse(prefs.all.toString().contains(resolved.body))
  }

  @Test
  fun coldDeliveryStillDeduplicatesWithoutSavingPlaintextTags() {
    val gateway = "private-gateway"
    val tag = "openclaw-question-private"
    assertTrue(GatewayPushDedupe(prefs) { 100 }.claim(gateway, tag, push = false))
    assertFalse(GatewayPushDedupe(prefs) { 200 }.claim(gateway, tag, push = true))
    assertFalse(prefs.all.toString().contains("private"))
    assertTrue(GatewayPushDedupe(prefs) { 300_100 }.claim(gateway, tag, push = true))
    assertFalse(GatewayPushDedupe(prefs) { 300_101 }.claim(gateway, tag, push = false))
  }
}
