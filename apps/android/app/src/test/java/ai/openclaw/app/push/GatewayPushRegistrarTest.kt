package ai.openclaw.app.push

import ai.openclaw.app.gateway.GatewaySession
import com.google.crypto.tink.apps.fixed_webpush.WebPushHybridDecrypt
import com.google.crypto.tink.apps.fixed_webpush.WebPushHybridEncrypt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class GatewayPushRegistrarTest {
  private val first = "https://push.example.test/one"
  private val second = "https://push.example.test/two"

  private class Fixture(
    scope: CoroutineScope,
  ) : PushStore,
    PushDistributor {
    var prefs = GatewayPushPreferences()
    var services = listOf("ntfy", "builtin", "sunup")
    var current = true
    var healthy = true
    var failOn: String? = null
    var duringFailure: PushRegistration? = null
    var testId = "sub"
    val records = mutableListOf<Pair<String, JsonObject>>()
    val registered = mutableListOf<Pair<String, String>>()
    val unregistered = mutableListOf<String>()
    val push = GatewayPushRegistrar(this, this, scope = scope)
    override val builtin = "builtin"

    override fun read() = prefs

    override fun write(value: GatewayPushPreferences) {
      prefs = value
    }

    override fun available() = services

    override fun register(
      gateway: String,
      distributor: String,
      vapid: String,
    ) {
      check(vapid == "A".repeat(87))
      registered += gateway to distributor
    }

    override fun unregister(gateway: String) {
      unregistered += gateway
    }

    suspend fun ready(
      id: String = "a",
      live: Boolean = true,
    ) {
      val lease =
        GatewaySession.RequestLease(id, isCurrentImpl = { current }) { method, params, _, _ ->
          records += method to Json.parseToJsonElement(requireNotNull(params)).jsonObject
          if (method == failOn) {
            duringFailure = push.registration(id)
            error("disconnected")
          }
          when (method) {
            "push.web.vapidPublicKey" -> """{"vapidPublicKey":"${"A".repeat(87)}"}"""
            "push.web.subscribe" -> """{"subscriptionId":"sub"}"""
            "users.self" -> """{"profile":{"id":"profile"}}"""
            "push.web.test" -> """{"results":[{"subscriptionId":"$testId","ok":true}]}"""
            "health" -> if (healthy) "{}" else error("offline")
            else -> "{}"
          }
        }
      push.ready(lease) { live }.join()
    }
  }

  @Test
  fun sendsExactDeviceContractAndChecksThisPhoneInTestResults() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      assertEquals(listOf("a" to "builtin"), f.registered)
      assertEquals(
        PushStatus.Registering,
        f.push.settings.value["a"]
          ?.status,
      )
      f.push.endpoint("a", first, "pub", "auth").join()
      assertEquals(listOf("push.web.vapidPublicKey", "push.web.subscribe", "push.web.preferences.set"), f.records.take(3).map { it.first })
      assertEquals(Json.parseToJsonElement("""{"endpoint":"$first","keys":{"p256dh":"pub","auth":"auth"}}"""), f.records[1].second)
      assertEquals(Json.parseToJsonElement("""{"endpoint":"$first","scope":"device","preferences":{"enabled":true,"label":"","detailLevel":"private","categories":{"agentFinished":true,"agentQuestion":true}}}"""), f.records[2].second)
      assertEquals("profile", f.push.registration("a")?.viewer)
      assertEquals(
        PushStatus.Connected,
        f.push.settings.value["a"]
          ?.status,
      )
      assertTrue(
        f.push.settings.value
          .getValue("a")
          .canTest,
      )
      assertTrue(f.push.test("a"))
      f.testId = "another-device"
      assertFalse(f.push.test("a"))
    }

  @Test
  fun reconnectFailurePreservesConfirmedDeliveryAcrossRestart() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
      val secret = ByteArray(16).also { SecureRandom().nextBytes(it) }
      val encoder = Base64.getUrlEncoder().withoutPadding()
      val point = keys.public.encoded
      val publicKey = encoder.encodeToString(point.copyOfRange(point.size - 65, point.size))
      val auth = encoder.encodeToString(secret)
      f.push.endpoint("a", first, publicKey, auth).join()
      val confirmed = requireNotNull(f.push.registration("a"))
      for ((method, url) in listOf("push.web.subscribe" to first, "push.web.preferences.set" to second)) {
        f.ready()
        f.failOn = method
        f.push.endpoint("a", url, publicKey, auth).join()
        val settings = f.push.settings.value
        assertEquals(PushStatus.Failed, settings.getValue("a").status)
        assertEquals(confirmed, f.duringFailure)
        assertEquals(confirmed, f.push.registration("a"))
      }
      val cold = GatewayPushRegistrar(f, f, scope = backgroundScope)
      assertEquals(confirmed, cold.registration("a"))
      assertTrue(f.unregistered.isEmpty())
      assertFalse(f.records.any { it.first == "push.web.unsubscribe" })

      // UnifiedPush decrypts before handing content to the service. Exercise its Web Push codec.
      val subscription = f.records.first { it.first == "push.web.subscribe" }.second
      val registeredKeys = subscription.getValue("keys").jsonObject
      val decoder = Base64.getUrlDecoder()
      val sender =
        WebPushHybridEncrypt
          .Builder()
          .withRecipientPublicKey(decoder.decode(registeredKeys.getValue("p256dh").jsonPrimitive.content))
          .withAuthSecret(decoder.decode(registeredKeys.getValue("auth").jsonPrimitive.content))
          .build()
      val receiver =
        WebPushHybridDecrypt
          .Builder()
          .withRecipientPublicKey(keys.public as ECPublicKey)
          .withRecipientPrivateKey(keys.private as ECPrivateKey)
          .withAuthSecret(secret)
          .build()
      val message = """{"title":"Answer","body":"Ready","tag":"reply","url":"chat/main"}"""
      val content = receiver.decrypt(sender.encrypt(message.toByteArray(), null), null)
      assertEquals(PushRoute.Chat("main", "agent:main:main"), GatewayPushPayload.parse(content)?.route)
      f.failOn = null
      f.ready()
      assertEquals("push.web.unsubscribe" to Json.parseToJsonElement("""{"endpoint":"$second"}"""), f.records.first { it.first == "push.web.unsubscribe" })
      assertEquals(confirmed, f.push.registration("a"))
    }

  @Test
  fun transientViewerFailureKeepsTheKnownProfileWhenRotating() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      f.push.endpoint("a", first, "pub", "auth").join()
      f.failOn = "users.self"
      f.push.endpoint("a", second, "pub", "auth").join()
      val current = requireNotNull(f.push.registration("a"))
      assertEquals(second, current.endpoint)
      assertEquals("profile", current.viewer)
    }

  @Test
  fun rotatesEndpointAndForgetsOnlyTheSelectedGateway() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      f.ready("b")
      f.push.endpoint("a", first, "pub", "auth").join()
      f.push.endpoint("a", second, "pub", "auth").join()
      assertEquals("push.web.unsubscribe" to Json.parseToJsonElement("""{"endpoint":"$first"}"""), f.records.last())
      f.push.forget("a")
      assertEquals("push.web.unsubscribe" to Json.parseToJsonElement("""{"endpoint":"$second"}"""), f.records.last())
      assertEquals(listOf("a"), f.unregistered)
      assertEquals(setOf("b"), f.prefs.gateways.keys)
      f.push.endpoint("a", first, "pub", "auth").join()
      assertNull(f.push.registration("a"))
    }

  @Test
  fun offlineDisableDefersUnsubscribeAndIgnoresLateCallbacks() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      f.push.endpoint("a", first, "pub", "auth").join()
      f.current = false
      f.push.setEnabled("a", false).join()
      assertNull(f.push.registration("a"))
      f.push.endpoint("a", second, "pub", "auth").join()
      f.current = true
      f.ready()
      assertEquals("push.web.unsubscribe", f.records.last().first)
      assertEquals(
        PushStatus.Off,
        f.push.settings.value["a"]
          ?.status,
      )
      assertEquals(1, f.registered.size)
      f.push.setEnabled("a", true).join()
      assertEquals(2, f.registered.size)
    }

  @Test
  fun revocationClearsRegistrationAndDoesNotLoop() =
    runTest {
      val f = Fixture(backgroundScope)
      f.ready()
      f.push.endpoint("a", first, "pub", "auth").join()
      f.push.revoked("a").join()
      assertNull(f.push.registration("a"))
      assertEquals(
        PushStatus.Idle,
        f.push.settings.value["a"]
          ?.status,
      )
      assertEquals("push.web.unsubscribe", f.records.last().first)
      assertEquals(1, f.registered.size)
    }

  @Test
  fun requiresCurrentResponsiveSocketThatActuallyPostsAlerts() =
    runTest {
      val f = Fixture(backgroundScope)
      assertFalse(f.push.liveReady("a"))
      f.ready()
      assertTrue(f.push.liveReady("a"))
      f.healthy = false
      assertFalse(f.push.liveReady("a"))
      f.healthy = true
      f.ready("b", live = false)
      assertFalse(f.push.liveReady("b"))
      f.current = false
      assertFalse(f.push.liveReady("a"))
    }

  @Test
  fun pickerNeverSilentlySwitchesToAnExternalApp() =
    runTest {
      val f = Fixture(backgroundScope)
      f.services = listOf("ntfy", "sunup")
      f.ready()
      assertEquals(
        PushStatus.Unavailable,
        f.push.settings.value["a"]
          ?.status,
      )
      assertTrue(f.registered.isEmpty())
      f.push.select("a", "sunup").join()
      assertEquals(
        "sunup",
        f.push.settings.value["a"]
          ?.selected,
      )
      f.ready("b")
      f.push.select("a", "ntfy").join()
      assertEquals(setOf("a" to "ntfy", "b" to "ntfy"), f.registered.takeLast(2).toSet())
      assertNull(selectDistributor(listOf("builtin"), "builtin", "ntfy"))
      assertEquals("builtin", selectDistributor(listOf("ntfy", "builtin"), "builtin", null))
    }

  @Test
  fun rejectsInvalidSubscriptionsAtTheSchemaBoundary() {
    val prefix = "https://example.test/"
    val max = prefix.padEnd(2048, 'a')
    assertTrue(validSubscription(max, "a".repeat(512), "b".repeat(512)))
    assertFalse(validSubscription(max + "x", "pub", "auth"))
    assertFalse(validSubscription(first, "", "auth"))
    assertFalse(validSubscription(first, "pub", "a".repeat(513)))
    assertFalse(validSubscription("http://example.test", "pub", "auth"))
    assertFalse(validSubscription("https://user@example.test/", "pub", "auth"))
    assertFalse(validSubscription("https:///path", "pub", "auth"))
  }
}
