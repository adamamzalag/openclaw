package ai.openclaw.app.voice

import ai.openclaw.app.i18n.nativeText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TalkVoiceSelectionTest {
  private val selection = TalkVoiceSelection()
  private val state get() = selection.state.value

  @Test
  fun realtimeVoicesFollowTheGatewayOrderOfModelLists() {
    val cases =
      mapOf(
        """"activeVoices":["cedar","marin"],"voicesByModel":{"live":["ash"]},"voices":["alloy"]""" to listOf("cedar", "marin"),
        """"voicesByModel":{"live":["ash","ash"," "]},"voices":["alloy"]""" to listOf("ash"),
        """"voicesByModel":{"other":["ash"]},"voices":["alloy","verse"]""" to listOf("alloy", "verse"),
        """"label":"No voices"""" to emptyList(),
      )
    for ((lists, expected) in cases) {
      selection.publish(realtimeCatalog(lists), realtimeConfig(""""speakerVoice":"cedar""""))
      assertEquals(lists, expected, state.voices.map { it.id })
      assertEquals(lists, expected.isNotEmpty(), state.supported)
      assertEquals("cedar", state.activeVoiceId)
      assertEquals("Cedar", state.activeVoiceLabel)
      assertEquals(TalkVoiceEffect.NextCall, state.effect)
    }
  }

  @Test
  fun unreadyProviderOffersNoVoices() {
    selection.publish(realtimeCatalog(""""voices":["alloy"]""", ready = false), realtimeConfig(""""voice":"alloy""""))
    assertFalse(state.supported)
    assertEquals("Alloy", state.activeVoiceLabel)
  }

  @Test
  fun speechVoicesComeFromConfigAliasesWhenTheCatalogIsMissing() {
    val config =
      json(
        """
        {"talk":{
          "resolved":{"provider":"elevenlabs","config":{"voiceId":"id-Clawd-1","voiceAliases":{"roger":"id-Roger-2","Clawd":"id-Clawd-1","empty":""}}},
          "realtime":{"mode":"stt-tts"}
        }}
        """,
      )
    selection.publish(null, config)
    assertEquals(listOf(TalkVoiceOption("id-Clawd-1", "Clawd"), TalkVoiceOption("id-Roger-2", "Roger")), state.voices)
    assertEquals("Clawd", state.activeVoiceLabel)
    assertEquals(TalkVoiceEffect.NextReply, state.effect)

    selection.choose("id-Roger-2")
    assertEquals("Roger", state.activeVoiceLabel)
    assertEquals("id-Roger-2", selection.speechVoice("elevenlabs"))
    assertNull("Another provider cannot use this voice", selection.speechVoice("openai"))
    assertNull("A spoken-reply voice is not a call voice", selection.realtimeVoice())
  }

  @Test
  fun choiceIsNotSentAfterItsProviderOrVoiceDisappears() {
    selection.publish(realtimeCatalog(""""voices":["alloy","cedar"]"""), realtimeConfig(""""voice":"alloy""""))
    assertNull("The configured voice stays the Gateway's to apply", selection.realtimeVoice())
    selection.choose("cedar")
    assertEquals("cedar", selection.realtimeVoice())
    selection.publish(realtimeCatalog(""""voices":["alloy"]"""), realtimeConfig(""""voice":"alloy""""))
    assertNull(selection.realtimeVoice())
    selection.publish(realtimeCatalog(""""voices":["cedar"]""", provider = "google"), realtimeConfig(""""model":"live"""", provider = "google"))
    assertNull(selection.realtimeVoice())
    assertNull(state.activeVoiceId)
  }

  @Test
  fun failedReadKeepsTheLastListAndAGoodReadClearsTheError() {
    val catalog = realtimeCatalog(""""voices":["alloy"]""")
    selection.publish(catalog, realtimeConfig(""""voice":"alloy""""))
    selection.publish(null, null)
    assertEquals("Could not load voices.", state.errorText)
    assertEquals(listOf("alloy"), state.voices.map { it.id })
    selection.publish(catalog, null)
    assertNull(state.errorText)
  }

  @Test
  fun callPayloadNeedsItsOwnerVoicesAndPermission() {
    val valid = """{"voiceSessionId":"call","provider":"openai","voice":"cedar","voices":["cedar","ash"],"canChange":true}"""
    assertEquals(
      TalkCallVoices("call", "openai", "cedar", listOf(TalkVoiceOption("cedar", "Cedar"), TalkVoiceOption("ash", "Ash")), canChange = true),
      parseTalkCallVoices(valid),
    )
    assertNull(parseTalkCallVoices(valid.replace(""""voice":"cedar",""", ""))?.activeVoiceId)
    for (field in listOf("voiceSessionId", "provider", "voices", "canChange")) {
      assertNull(field, parseTalkCallVoices(valid.replace("\"$field\"", "\"missing\"")))
    }
    for (payload in listOf("", "[]", "not json")) assertNull(payload, parseTalkCallVoices(payload))
  }

  @Test
  fun aCallThatCannotChangeKeepsThePickForTheNextCall() {
    selection.publish(realtimeCatalog(""""voices":["alloy","cedar"]"""), realtimeConfig(""""voice":"alloy""""))
    selection.callStarted(TalkVoiceRoute.Realtime, acceptsChanges = true)
    assertEquals(TalkVoiceEffect.CurrentCall, state.effect)
    selection.publishCall(TalkCallVoices("call", "openai", "alloy", listOf(TalkVoiceOption("cedar", "Cedar")), canChange = false))
    assertEquals(TalkVoiceEffect.NextCall, state.effect)
    selection.choose("cedar")
    selection.callEnded()
    assertEquals("cedar", state.activeVoiceId)
    assertEquals("cedar", selection.realtimeVoice())
  }

  @Test
  fun onlyOneChangeRunsAndResetClearsEverything() =
    runTest {
      selection.publish(realtimeCatalog(""""voices":["alloy","cedar"]"""), realtimeConfig(""""voice":"alloy""""))
      val save = checkNotNull(selection.beginSaving("cedar"))
      assertNull(selection.beginSaving("alloy"))
      selection.choose("alloy")
      assertTrue(state.saving)
      assertEquals("cedar", state.savingVoiceId)
      assertNull(selection.realtimeVoice())
      selection.finishSaving(save, nativeText("Could not load voices."))
      assertFalse(state.saving)
      assertEquals("Could not load voices.", state.errorText)

      val finish = CompletableDeferred<Unit>()
      val refresh = launch { selection.refreshing { finish.await() } }
      runCurrent()
      assertTrue(state.loading)
      assertNull(state.errorText)
      finish.complete(Unit)
      refresh.join()
      assertFalse(state.loading)

      selection.reset()
      assertEquals(TalkVoiceState(), state)
    }

  @Test
  fun aSaveCannotOutliveItsCallOrGateway() {
    val boundaries =
      mapOf<String, () -> Unit>(
        "call ended" to { selection.callEnded() },
        "call started" to { selection.callStarted(TalkVoiceRoute.Realtime, acceptsChanges = true) },
        "gateway changed" to { selection.reset() },
      )
    for ((boundary, supersede) in boundaries) {
      selection.callStarted(TalkVoiceRoute.Realtime, acceptsChanges = true)
      val stale = checkNotNull(selection.beginSaving("cedar"))
      supersede()
      assertFalse(boundary, state.saving)
      assertNull(boundary, state.savingVoiceId)

      val current = checkNotNull(selection.beginSaving("alloy"))
      assertTrue(boundary, current > stale)
      assertFalse(boundary, selection.isSaving(stale))
      selection.finishSaving(stale, nativeText("Could not load voices."))
      assertEquals(boundary, "alloy", state.savingVoiceId)
      assertNull(boundary, state.errorText)
      selection.finishSaving(current)
      assertFalse(boundary, state.saving)
    }
  }

  private fun json(text: String): JsonObject = Json.parseToJsonElement(text.trimIndent()).jsonObject

  private fun realtimeCatalog(
    fields: String,
    provider: String = "openai",
    ready: Boolean = true,
  ) = json("""{"realtime":{"ready":$ready,"activeProvider":"$provider","providers":[{"id":"$provider","defaultModel":"live",$fields}]}}""")

  private fun realtimeConfig(
    fields: String,
    provider: String = "openai",
  ) = json("""{"talk":{"realtime":{"provider":"$provider",$fields}}}""")
}
