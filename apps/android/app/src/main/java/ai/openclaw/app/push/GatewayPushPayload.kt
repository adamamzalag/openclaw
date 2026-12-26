package ai.openclaw.app.push

import ai.openclaw.app.ChatNotificationCategory
import ai.openclaw.app.ChatNotificationEvent
import ai.openclaw.app.ChatNotificationInvolvement
import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.allowsChatNotification
import ai.openclaw.app.shouldNotifyChatEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.net.URI

internal sealed interface PushRoute {
  data class Chat(
    val agent: String,
    val session: String,
  ) : PushRoute

  data class Question(
    val id: String,
  ) : PushRoute

  data class Approval(
    val id: String,
  ) : PushRoute
}

private val unsafe = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]")
private val agentId = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}")
private val segment = Regex("[A-Za-z0-9._~!*'()+:@%-]+")

private fun decodePart(raw: String): String? {
  if (!segment.matches(raw)) return null
  val part = runCatching { URI("/$raw").path.substring(1) }.getOrNull() ?: return null
  return part.takeIf {
    it.length in 1..2048 && it != "." && it != ".." && it.none { c -> c in "/\\?#%\uFFFD" || c.isWhitespace() } && !unsafe.containsMatchIn(it)
  }
}

/** The optional Control UI fragment is never used to choose or connect to a gateway. */
internal fun parsePushRoute(url: String): PushRoute? {
  if (url.length !in 1..4096) return null
  val fragment = url.substringAfter('#', "")
  if ('#' in url && !Regex("gatewayUrl=wss?%3A%2F%2F[A-Za-z0-9._~%-]+").matches(fragment)) return null
  val parts = url.substringBefore('#').split('/')
  val id = decodePart(parts.getOrNull(1) ?: return null) ?: return null
  return when (parts.first()) {
    "ask" -> {
      PushRoute.Question(id).takeIf { parts.size == 2 }
    }

    "approve" -> {
      PushRoute.Approval(id).takeIf { parts.size == 2 }
    }

    "chat" -> {
      if (!agentId.matches(id)) return null
      val raw = parts.drop(2)
      val segments = if (raw.size == 2 && raw.first() == "~key") raw.drop(1) else raw
      val rest = segments.map { decodePart(it)?.takeUnless { part -> ':' in part } ?: return null }
      val key = "agent:$id:" + (if (rest.isEmpty()) "main" else rest.joinToString(":"))
      PushRoute.Chat(id, key).takeIf { key.length <= 2048 }
    }

    else -> {
      null
    }
  }
}

internal class GatewayPushPayload(
  val title: String,
  val body: String,
  val tag: String,
  val renotify: Boolean,
  val path: String?,
  val route: PushRoute?,
) {
  fun allowed(policy: ChatNotificationPreferences): Boolean =
    when (route) {
      // The Gateway applies involvement before dispatch. Reapply this phone's narrower filters.
      is PushRoute.Chat -> shouldNotifyChatEvent(policy, ChatNotificationEvent(ChatNotificationCategory.Reply, route.agent, route.session), ChatNotificationInvolvement.Involved)

      is PushRoute.Question -> policy.mutedSessionKeys.isEmpty() && allowsChatNotification(policy, ChatNotificationCategory.Question, null)

      is PushRoute.Approval -> policy.mutedSessionKeys.isEmpty() && allowsChatNotification(policy, ChatNotificationCategory.Approval, null)

      null -> true
    }

  companion object {
    fun parse(content: ByteArray): GatewayPushPayload? {
      if (content.size !in 1..8192) return null
      val json = runCatching { Json.parseToJsonElement(content.decodeToString(throwOnInvalidSequence = true)) as? JsonObject }.getOrNull() ?: return null

      fun string(key: String) = (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

      fun display(
        key: String,
        limit: Int,
      ) = string(key)
        ?.replace(unsafe, " ")
        ?.trim()
        ?.take(limit)
        ?.trimEnd { it.isHighSurrogate() }
        ?.takeIf { it.isNotBlank() }

      val title = display("title", 128) ?: return null
      val body = display("body", 1024) ?: return null
      // push.web.test has neither a tag nor a URL, and no corresponding socket event.
      if ("url" !in json && "tag" !in json) return GatewayPushPayload(title, body, "test", true, null, null)
      val path = string("url") ?: return null
      val route = parsePushRoute(path) ?: return null
      val tag = string("tag")?.takeIf { it.length in 1..2112 && it.isNotBlank() && !unsafe.containsMatchIn(it) } ?: return null
      val renotify = (json["renotify"] as? JsonPrimitive)?.booleanOrNull ?: false
      return GatewayPushPayload(title, body, tag, renotify, path.substringBefore('#'), route)
    }
  }
}
