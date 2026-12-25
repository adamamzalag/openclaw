package ai.openclaw.app.voice

import ai.openclaw.app.asObjectOrNull
import ai.openclaw.app.asStringOrNull
import ai.openclaw.app.i18n.LocaleResolvingStateFlow
import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.i18n.resolveNativeText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal val talkVoiceSelectionMethods = listOf("talk.voice.get", "talk.voice.set", "talk.voice.complete")

internal data class TalkVoiceOption(
  val id: String,
  val label: String,
)

internal enum class TalkVoiceRoute {
  Realtime,
  Speech,
}

internal enum class TalkVoiceEffect {
  CurrentCall,
  NextCall,
  NextReply,
}

internal data class TalkVoiceState(
  val activeVoiceId: String? = null,
  val activeVoiceLabel: String? = null,
  val voices: List<TalkVoiceOption> = emptyList(),
  val loading: Boolean = false,
  val saving: Boolean = false,
  val savingVoiceId: String? = null,
  val errorText: String? = null,
  val supported: Boolean = false,
  val effect: TalkVoiceEffect = TalkVoiceEffect.NextCall,
)

internal data class TalkVoiceCatalog(
  val provider: String?,
  val activeVoiceId: String?,
  val voices: List<TalkVoiceOption>,
)

internal data class TalkCallVoices(
  val sessionId: String,
  val provider: String,
  val activeVoiceId: String?,
  val voices: List<TalkVoiceOption>,
  val canChange: Boolean,
)

internal class TalkVoiceSelection {
  private data class Choice(
    val provider: String?,
    val voiceId: String,
  )

  private data class Snapshot(
    val catalogs: Map<TalkVoiceRoute, TalkVoiceCatalog> = emptyMap(),
    val configuredRoute: TalkVoiceRoute = TalkVoiceRoute.Realtime,
    val callRoute: TalkVoiceRoute? = null,
    val callAcceptsChanges: Boolean = false,
    val call: TalkCallVoices? = null,
    val choices: Map<TalkVoiceRoute, Choice> = emptyMap(),
    val refreshes: Int = 0,
    /** Never reused. Calls, gateway changes and saves advance it, so a superseded save cannot settle. */
    val generation: Long = 0,
    val savingVoiceId: String? = null,
    val error: NativeText? = null,
  ) {
    val route: TalkVoiceRoute get() = callRoute ?: configuredRoute
    val changesCurrentCall: Boolean
      get() = callRoute == TalkVoiceRoute.Realtime && callAcceptsChanges && call?.canChange != false

    fun provider(route: TalkVoiceRoute): String? = call?.provider?.takeIf { route == TalkVoiceRoute.Realtime } ?: catalogs[route]?.provider

    fun choice(
      route: TalkVoiceRoute,
      provider: String?,
    ): String? = choices[route]?.takeIf { it.provider.equals(provider, ignoreCase = true) }?.voiceId
  }

  private val snapshot = MutableStateFlow(Snapshot())
  val state: StateFlow<TalkVoiceState> = LocaleResolvingStateFlow(snapshot, ::present)

  val changesCurrentCall: Boolean get() = snapshot.value.changesCurrentCall

  fun realtimeVoice(): String? =
    snapshot.value.let { current ->
      val catalog = current.catalogs[TalkVoiceRoute.Realtime]
      val chosen = current.choices[TalkVoiceRoute.Realtime] ?: return@let null
      chosen.voiceId.takeIf {
        catalog == null ||
          (chosen.provider.equals(catalog.provider, ignoreCase = true) && (catalog.voices.isEmpty() || catalog.voices.any { it.id == chosen.voiceId }))
      }
    }

  fun speechVoice(provider: String?): String? = snapshot.value.choice(TalkVoiceRoute.Speech, provider)

  fun rememberSpeechVoice(
    provider: String?,
    voiceId: String,
  ) = snapshot.update { it.copy(choices = it.choices + (TalkVoiceRoute.Speech to Choice(provider, voiceId))) }

  fun publish(
    catalog: JsonObject?,
    config: JsonObject?,
  ) {
    if (catalog == null && config == null) {
      snapshot.update { it.copy(error = nativeText("Could not load voices.")) }
      return
    }
    val parsed = TalkModeGatewayConfigParser.parse(config)
    val route = if (parsed.realtimeRelayModelSupported || parsed.webRtcCallConfigured) TalkVoiceRoute.Realtime else TalkVoiceRoute.Speech
    val catalogs =
      mapOf(
        TalkVoiceRoute.Realtime to parseRealtimeCatalog(catalog, config),
        TalkVoiceRoute.Speech to parseSpeechCatalog(catalog, config, parsed.speechProvider),
      )
    snapshot.update { it.copy(catalogs = catalogs, configuredRoute = route, error = null) }
  }

  suspend fun refreshing(load: suspend () -> Unit) {
    snapshot.update { it.copy(refreshes = it.refreshes + 1, error = null) }
    try {
      load()
    } finally {
      snapshot.update { it.copy(refreshes = (it.refreshes - 1).coerceAtLeast(0)) }
    }
  }

  fun callStarted(
    route: TalkVoiceRoute,
    acceptsChanges: Boolean = false,
  ) = supersedeCall(route, acceptsChanges)

  fun callEnded() = supersedeCall(route = null, acceptsChanges = false)

  private fun supersedeCall(
    route: TalkVoiceRoute?,
    acceptsChanges: Boolean,
  ) = snapshot.update {
    it.copy(callRoute = route, callAcceptsChanges = acceptsChanges, call = null, generation = it.generation + 1, savingVoiceId = null)
  }

  fun publishCall(call: TalkCallVoices) = snapshot.update { if (it.callRoute == TalkVoiceRoute.Realtime) it.copy(call = call) else it }

  fun choose(voiceId: String) =
    snapshot.update { current ->
      if (current.savingVoiceId != null) {
        current
      } else {
        current.copy(choices = current.choices + (current.route to Choice(current.provider(current.route), voiceId)), error = null)
      }
    }

  /** Returns the generation that owns this save, or null while another save is pending. */
  fun beginSaving(voiceId: String): Long? {
    var claimed: Long? = null
    snapshot.update { current ->
      if (current.savingVoiceId != null) {
        claimed = null
        current
      } else {
        current.copy(generation = current.generation + 1, savingVoiceId = voiceId, error = null).also { claimed = it.generation }
      }
    }
    return claimed
  }

  fun isSaving(generation: Long): Boolean = snapshot.value.let { it.savingVoiceId != null && it.generation == generation }

  fun finishSaving(
    generation: Long,
    error: NativeText? = null,
  ) = snapshot.update { if (it.savingVoiceId != null && it.generation == generation) it.copy(savingVoiceId = null, error = error) else it }

  fun report(error: NativeText) = snapshot.update { it.copy(error = error) }

  fun callVoiceChanged(
    sessionId: String,
    voiceId: String,
  ) = snapshot.update { current ->
    val realtime = TalkVoiceRoute.Realtime
    current.copy(
      call = current.call?.copy(sessionId = sessionId, activeVoiceId = voiceId),
      choices = current.choices + (realtime to Choice(current.provider(realtime), voiceId)),
    )
  }

  fun reset() = snapshot.update { Snapshot(generation = it.generation + 1) }

  private fun present(current: Snapshot): TalkVoiceState {
    val catalog = current.catalogs[current.route]
    val call = current.call
    val chosen = current.choice(current.route, current.provider(current.route))
    val requested =
      if (call != null && current.changesCurrentCall) {
        call.activeVoiceId ?: chosen
      } else {
        chosen ?: call?.activeVoiceId
      } ?: catalog?.activeVoiceId
    val voices = call?.voices ?: catalog?.voices.orEmpty()
    val active = requested?.let { id -> voices.match(id) ?: TalkVoiceOption(id, talkVoiceLabel(id)) }
    return TalkVoiceState(
      activeVoiceId = active?.id,
      activeVoiceLabel = active?.label,
      voices = voices,
      loading = current.refreshes > 0,
      saving = current.savingVoiceId != null,
      savingVoiceId = current.savingVoiceId,
      errorText = current.error?.resolveNativeText(),
      supported = voices.isNotEmpty(),
      effect =
        when {
          current.route == TalkVoiceRoute.Speech -> TalkVoiceEffect.NextReply
          current.changesCurrentCall -> TalkVoiceEffect.CurrentCall
          else -> TalkVoiceEffect.NextCall
        },
    )
  }
}

private fun List<TalkVoiceOption>.match(voice: String): TalkVoiceOption? = firstOrNull { it.id == voice } ?: firstOrNull { it.id.equals(voice, ignoreCase = true) || it.label.equals(voice, ignoreCase = true) }

internal fun talkVoiceLabel(id: String): String = if (id.all { it in 'a'..'z' }) id.replaceFirstChar(Char::uppercaseChar) else id

internal fun parseTalkCallVoices(payload: String): TalkCallVoices? {
  val root = runCatching { Json.parseToJsonElement(payload) }.getOrNull().asObjectOrNull() ?: return null
  return TalkCallVoices(
    sessionId = root.text("voiceSessionId") ?: return null,
    provider = root.text("provider") ?: return null,
    activeVoiceId = root.text("voice"),
    voices = (root["voices"] as? JsonArray ?: return null).options(),
    canChange = (root["canChange"] as? JsonPrimitive)?.booleanOrNull ?: return null,
  )
}

private fun parseRealtimeCatalog(
  catalog: JsonObject?,
  config: JsonObject?,
): TalkVoiceCatalog {
  val realtime = config.child("talk").child("realtime")
  val group = catalog.child("realtime")
  val entry = group.provider(group.text("activeProvider") ?: realtime.text("provider"))
  val provider = entry.text("id") ?: realtime.text("provider")
  val providerConfig = realtime.child("providers").providerConfig(provider, entry)
  val model = realtime.text("model") ?: providerConfig.text("model") ?: entry.text("defaultModel")
  return TalkVoiceCatalog(
    provider = provider,
    activeVoiceId = realtime.voice() ?: providerConfig.voice(),
    voices = if (group.isReady()) entry.voices(model) else emptyList(),
  )
}

private fun parseSpeechCatalog(
  catalog: JsonObject?,
  config: JsonObject?,
  provider: String?,
): TalkVoiceCatalog {
  val talk = config.child("talk")
  val group = catalog.child("speech")
  val entry = group.provider(provider ?: group.text("activeProvider"))
  val providerConfig = talk.child("resolved").child("config") ?: talk.child("providers").providerConfig(provider, entry)
  val aliases =
    providerConfig
      .child("voiceAliases")
      ?.mapNotNull { (alias, value) ->
        val id = value.asStringOrNull()?.trim()?.takeIf(String::isNotEmpty)
        if (id == null || alias.isBlank()) null else TalkVoiceOption(id, talkVoiceLabel(alias.trim()))
      }.orEmpty()
      .distinctBy(TalkVoiceOption::id)
      .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, TalkVoiceOption::label))
  val listed = if (group.isReady()) entry.voices(providerConfig.text("modelId") ?: providerConfig.text("model")) else emptyList()
  return TalkVoiceCatalog(
    provider = provider,
    activeVoiceId = providerConfig.voice(),
    voices = (aliases + listed).distinctBy(TalkVoiceOption::id),
  )
}

private fun JsonObject?.child(key: String): JsonObject? = this?.get(key).asObjectOrNull()

private fun JsonObject?.text(key: String): String? =
  this
    ?.get(key)
    .asStringOrNull()
    ?.trim()
    ?.takeIf(String::isNotEmpty)

private fun JsonObject?.voice(): String? = listOf("speakerVoiceId", "speakerVoice", "voiceId", "voice", "voiceName").firstNotNullOfOrNull { text(it) }

private fun JsonObject?.isReady(): Boolean = (this?.get("ready") as? JsonPrimitive)?.booleanOrNull != false

private fun JsonObject?.providerIds(): List<String> = listOfNotNull(text("id")) + (this?.get("aliases") as? JsonArray)?.mapNotNull { it.asStringOrNull() }.orEmpty()

private fun JsonObject?.provider(id: String?): JsonObject? {
  val entries = (this?.get("providers") as? JsonArray)?.mapNotNull { it.asObjectOrNull() }.orEmpty()
  return entries.firstOrNull { it.text("id").equals(id, ignoreCase = true) }
    ?: entries.firstOrNull { entry -> id != null && entry.providerIds().any { it.equals(id, ignoreCase = true) } }
}

private fun JsonObject?.providerConfig(
  provider: String?,
  entry: JsonObject?,
): JsonObject? {
  val ids = listOfNotNull(provider) + entry.providerIds()
  return this
    ?.entries
    ?.firstOrNull { (key, _) -> ids.any { it.equals(key, ignoreCase = true) } }
    ?.value
    .asObjectOrNull()
}

private fun JsonObject?.voices(model: String?): List<TalkVoiceOption> =
  (
    this?.get("activeVoices") as? JsonArray
      ?: model?.let { child("voicesByModel")?.get(it) as? JsonArray }
      ?: this?.get("voices") as? JsonArray
  )?.options().orEmpty()

private fun JsonArray.options(): List<TalkVoiceOption> =
  mapNotNull { it.asStringOrNull()?.trim()?.takeIf(String::isNotEmpty) }
    .distinct()
    .map { TalkVoiceOption(it, talkVoiceLabel(it)) }
