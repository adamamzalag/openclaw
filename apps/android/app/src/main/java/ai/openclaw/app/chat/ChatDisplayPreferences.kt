package ai.openclaw.app.chat

import ai.openclaw.app.ChatSpeechBubbles
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

/** Presentation only. None of these switches changes the model or the shared session. */
internal data class ChatDisplayPreferences(
  val reasoning: Boolean = true,
  val toolCalls: Boolean = true,
  val keepCommentary: Boolean = true,
  val speechBubbles: Boolean = true,
) {
  fun showsHistoryReasoning(session: ChatSessionEntry?): Boolean = reasoning && (session?.reasoningLevel ?: session?.reasoningDefault) == "on"
}

internal class ChatDisplayPreferenceStore(
  private val preferences: SharedPreferences,
  private val bubbles: ChatSpeechBubbles,
) {
  private val overrides = mutableStateMapOf<ChatComposerOwner, ChatDisplayPreferences>()

  private fun key(owner: ChatComposerOwner): String {
    val identity = listOf(owner.gatewayStableId, owner.agentId, owner.sessionKey).joinToString("\u0000")
    return "chatDisplay.${UUID.nameUUIDFromBytes(identity.encodeToByteArray())}"
  }

  fun read(owner: ChatComposerOwner): ChatDisplayPreferences {
    val key = key(owner)
    val display =
      overrides[owner] ?: ChatDisplayPreferences(
        reasoning = preferences.getBoolean("$key.reasoning", true),
        toolCalls = preferences.getBoolean("$key.tools", true),
        keepCommentary = preferences.getBoolean("$key.commentary", true),
      )
    return display.copy(speechBubbles = bubbles.speechBubblesEnabled(owner))
  }

  fun update(
    owner: ChatComposerOwner,
    change: (ChatDisplayPreferences) -> ChatDisplayPreferences,
  ) {
    val previous = read(owner)
    val next = change(previous)
    if (previous.speechBubbles != next.speechBubbles) bubbles.setSpeechBubblesEnabled(owner, next.speechBubbles)
    if (previous.copy(speechBubbles = next.speechBubbles) == next) return
    overrides[owner] = next
    if (!owner.keepsDraftOnDisk()) return
    val key = key(owner)
    preferences
      .edit()
      .putBoolean("$key.reasoning", next.reasoning)
      .putBoolean("$key.tools", next.toolCalls)
      .putBoolean("$key.commentary", next.keepCommentary)
      .apply()
  }
}

/** Match the web client's explicit thinking blocks. Never infer reasoning from prose or signatures. */
internal fun chatDisplayReasoning(message: JsonObject): String? =
  (message["content"] as? JsonArray)
    ?.mapNotNull { element ->
      val block = element as? JsonObject ?: return@mapNotNull null
      if (block["type"] != JsonPrimitive("thinking")) return@mapNotNull null
      (block["thinking"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf(String::isNotEmpty)
    }?.joinToString("\n")
    ?.takeIf(String::isNotEmpty)

internal fun ChatDisplayPreferences.showsMessage(
  message: ChatMessage,
  activeRunIds: Set<String> = emptySet(),
  showReasoning: Boolean = false,
): Boolean {
  if (message.role != "assistant" || message.isError || message.provenance != null) return true
  if (!keepCommentary && message.phase == "commentary" && message.runId !in activeRunIds &&
    message.content.none { it.toolActivity == null && it.type !in setOf("text", "reply") }
  ) {
    return false
  }
  return (reasoning && showReasoning) || message.displayReasoning == null || message.content.any { it.toolActivity == null && it.type != "reply" }
}
