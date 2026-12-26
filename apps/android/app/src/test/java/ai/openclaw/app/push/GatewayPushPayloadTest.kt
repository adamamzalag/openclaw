package ai.openclaw.app.push

import ai.openclaw.app.ChatNotificationPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayPushPayloadTest {
  @Test
  fun parsesGatewaySessionContract() {
    assertEquals(PushRoute.Chat("research", "agent:research:main"), parsePushRoute("chat/research"))
    assertEquals(PushRoute.Chat("research", "agent:research:thread.1"), parsePushRoute("chat/research/thread%2E1"))
    assertEquals(PushRoute.Chat("main", "agent:main:dashboard:work"), parsePushRoute("chat/main/dashboard/work"))
    assertEquals(PushRoute.Chat("research", "agent:research:abcdef12"), parsePushRoute("chat/research/~key/abcdef12"))
    assertEquals(PushRoute.Question("question:1"), parsePushRoute("ask/question%3A1"))
    assertEquals(PushRoute.Approval("exec:1"), parsePushRoute("approve/exec%3A1#gatewayUrl=wss%3A%2F%2Fgateway.example.test%2Foperator"))
  }

  @Test
  fun decodesEscapedSessionSegmentsOnlyOnce() {
    assertEquals(PushRoute.Chat("main", "agent:main:cron:.:..:run"), parsePushRoute("chat/main/cron/~dot/~dotdot/run"))
    assertEquals(PushRoute.Chat("main", "agent:main:~key"), parsePushRoute("chat/main/~~key"))
    assertEquals(PushRoute.Chat("main", "agent:main:~dot"), parsePushRoute("chat/main/~~dot"))
    assertEquals(PushRoute.Chat("main", "agent:main:~dot"), parsePushRoute("chat/main/%7Edot"))
    assertEquals(PushRoute.Approval("~dot"), parsePushRoute("approve/~dot"))
  }

  @Test
  fun rejectsExternalAndAmbiguousNavigation() {
    listOf(
      "",
      "https://evil.test/chat/a",
      "//evil.test",
      "openclaw://ask/foo",
      "intent://chat/a",
      "chat",
      "/chat/a",
      "chat/a/",
      "chat/a//x",
      "chat/a/..",
      "chat/a/%2E%2E",
      "chat/a/%252f",
      "chat/a/%00",
      "chat/a/a%3Ab",
      "chat/a/%FF",
      "chat/a/%5C",
      "chat/a/%",
      "chat/a/%2f",
      "ask/",
      "ask/a/b",
      "approve/a?url=x",
      "ask/a#gatewayUrl=https%3A%2F%2Fevil.test",
      "approve/a#foo",
      "approve/a\n",
      "ask/" + "a".repeat(2049),
    ).forEach { assertNull(it, parsePushRoute(it)) }
  }

  @Test
  fun readsOnlyBoundedSanitizedTextAndInternalRoutes() {
    val payload =
      requireNotNull(
        parse("""{"title":"Hello\u202e\u0000world","body":"${"a".repeat(1500)}","tag":"openclaw-question-1","renotify":true,"icon":"https://example.test","url":"ask/1"}"""),
      )
    assertEquals("Hello  world", payload.title)
    assertEquals(1024, payload.body.length)
    assertEquals(PushRoute.Question("1"), payload.route)
    assertTrue(payload.renotify)
    assertFalse(payload.allowed(ChatNotificationPreferences(questionsEnabled = false)))
    assertFalse(payload.allowed(ChatNotificationPreferences(enabled = false)))
    assertTrue(payload.allowed(ChatNotificationPreferences()))
  }

  @Test
  fun ignoresMalformedMessagesAndRespectsMutedChats() {
    assertNull(parse("[]"))
    assertNull(parse("not-json"))
    assertNull(parse("""{"title":"a","body":"b","tag":"x","url":"https://example.test"}"""))
    assertNull(parse("""{"title":"a","body":"b","tag":"x","url":null}"""))
    assertNull(parse("""{"title":"a","body":"b","tag":"x\n","url":"ask/a"}"""))
    assertNull(parse("""{"title":1,"body":"b"}"""))
    assertNull(GatewayPushPayload.parse(ByteArray(8193)))
    val payload = requireNotNull(parse("""{"title":"a","body":"b","tag":"openclaw-agent-finished-r","url":"chat/a/b"}"""))
    assertFalse(payload.allowed(ChatNotificationPreferences(mutedSessionKeys = setOf("agent:a:b"))))
    assertFalse(payload.allowed(ChatNotificationPreferences(repliesEnabled = false)))
    assertTrue(payload.allowed(ChatNotificationPreferences()))
  }

  @Test
  fun appliesAttentionFiltersOnlyToProvidedScope() {
    val policy = ChatNotificationPreferences(allowedAgentIds = setOf("a"), mutedSessionKeys = setOf("agent:a:muted"))
    for (path in listOf("ask/id", "approve/id")) {
      fun allowed(scope: String) = requireNotNull(parse("""{"title":"a","body":"b","tag":"x","url":"$path"$scope}""")).allowed(policy)

      assertTrue(allowed(""))
      assertTrue(allowed(""","agentId":"a""""))
      assertTrue(allowed(""","sessionKey":"agent:b:other""""))
      assertFalse(allowed(""","agentId":"b""""))
      assertFalse(allowed(""","sessionKey":"agent:a:muted""""))
      assertFalse(allowed(""","sessionKey":"muted","agentId":"a""""))
    }
  }

  @Test
  fun plainAppTapsNeverCarryUnrecognizedPaths() {
    fun notice(url: String) = parse("""{"title":"Recovery kit used","body":"Check access","tag":"security","url":"$url"}""")

    listOf("access", "?openclawId=123", "automations?id=1", "sessions", "access#gatewayUrl=wss%3A%2F%2Fgw.test").forEach {
      val notice = requireNotNull(notice(it))
      assertNull(notice.route)
      assertNull(notice.path)
      assertEquals("Recovery kit used", notice.title)
    }
    listOf("https://evil.example", "http://evil.example", "javascript:alert(1)", "intent:bad", "//evil.example", "chat/a/%2E%2E", "ask/a/b", "access#bad").forEach {
      assertNull(it, notice(it))
    }
  }

  @Test
  fun testNoticesHaveNoNavigationOrSocketCounterpart() {
    val test = requireNotNull(parse("""{"title":"OpenClaw","body":"Web push test notification"}"""))
    assertNull(test.route)
    assertNull(test.path)
  }

  @Test
  fun socketSuppressionDoesNotConsumeTheLiveAlert() {
    val cache = GatewayPushDedupe { 1L }
    assertFalse(cache.claim("a", replyTag("1"), push = true, liveReady = true))
    assertTrue(cache.claim("a", replyTag("1"), push = false))
    assertFalse(cache.claim("a", "openclaw-agent-finished-1", push = true))
    assertTrue(cache.claim("b", "openclaw-agent-finished-1", push = true))
  }

  @Test
  fun pushBeforeLiveIsDeduplicatedUntilExpiryOrEviction() {
    var time = 1000L
    val cache = GatewayPushDedupe { time }
    assertTrue(cache.claim("a", "openclaw-question-1", push = true))
    assertFalse(cache.claim("a", attentionTag("1", true), push = false))
    assertFalse(cache.claim("a", attentionTag("1", true), push = true))
    assertTrue(cache.claim("a", attentionTag("1", false), push = true))
    time += 300_000L
    assertTrue(cache.claim("a", attentionTag("1", true), push = true))
    repeat(256) { cache.claim("a", replyTag(it.toString()), push = true) }
    assertTrue(cache.claim("a", attentionTag("1", true), push = true))
  }

  private fun parse(text: String) = GatewayPushPayload.parse(text.toByteArray())
}
