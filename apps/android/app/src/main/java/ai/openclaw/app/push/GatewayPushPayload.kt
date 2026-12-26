package ai.openclaw.app.push

import ai.openclaw.app.ChatNotificationCategory
import ai.openclaw.app.ChatNotificationEvent
import ai.openclaw.app.ChatNotificationInvolvement
import ai.openclaw.app.ChatNotificationPreferences
import ai.openclaw.app.allowsChatNotification
import ai.openclaw.app.chatNotificationSessionKey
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

private fun decodeChatPart(raw: String): String? =
  when (raw) {
    "~dot" -> "."
    "~dotdot" -> ".."
    else -> decodePart(if (raw.startsWith("~~")) raw.drop(1) else raw)?.takeUnless { ':' in it }
  }

private fun isPlainAppPath(url: String): Boolean {
  if (url.startsWith('/') || unsafe.containsMatchIn(url)) return false
  val uri = runCatching { URI(url) }.getOrNull() ?: return false
  if (uri.isAbsolute || uri.rawAuthority != null || uri.rawFragment != null) return false
  if (uri.rawPath.isEmpty()) return !uri.rawQuery.isNullOrEmpty()
  val parts = uri.rawPath.split('/')
  if (parts.first() in setOf("chat", "ask", "approve")) return false
  return parts.all { decodePart(it)?.let { part -> ':' !in part } == true }
}

/** The optional Control UI fragment is never used to choose or connect to a gateway. */
private fun gatewayPath(url: String): String? {
  if (url.length !in 1..4096) return null
  val fragment = url.substringAfter('#', "")
  if ('#' in url && !Regex("gatewayUrl=wss?%3A%2F%2F[A-Za-z0-9._~%-]+").matches(fragment)) return null
  return url.substringBefore('#')
}

internal fun parsePushRoute(url: String): PushRoute? = gatewayPath(url)?.let { routeForPath(it) }

private fun routeForPath(path: String): PushRoute? {
  val parts = path.split('/')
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
      val rest = segments.map { decodeChatPart(it) ?: return null }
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
  private val agent: String? = null,
  private val session: String? = null,
) {
  private fun allowsAttention(
    policy: ChatNotificationPreferences,
    category: ChatNotificationCategory,
  ): Boolean {
    val scoped = if (agent == null) policy.copy(allowedAgentIds = emptySet()) else policy
    if (!allowsChatNotification(scoped, category, agent)) return false
    if (session == null) return true
    return session !in policy.mutedSessionKeys && (agent == null || chatNotificationSessionKey(agent, session) !in policy.mutedSessionKeys)
  }

  fun allowed(policy: ChatNotificationPreferences): Boolean =
    when (route) {
      // The Gateway applies involvement before dispatch. Reapply this phone's narrower filters.
      is PushRoute.Chat -> shouldNotifyChatEvent(policy, ChatNotificationEvent(ChatNotificationCategory.Reply, route.agent, route.session), ChatNotificationInvolvement.Involved)

      is PushRoute.Question -> allowsAttention(policy, ChatNotificationCategory.Question)

      is PushRoute.Approval -> allowsAttention(policy, ChatNotificationCategory.Approval)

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
      val url = gatewayPath(string("url") ?: return null) ?: return null
      val route = routeForPath(url)
      if (route == null && !isPlainAppPath(url)) return null
      val path = url.takeIf { route != null }
      val tag = string("tag")?.takeIf { it.length in 1..2112 && it.isNotBlank() && !unsafe.containsMatchIn(it) } ?: return null
      val renotify = (json["renotify"] as? JsonPrimitive)?.booleanOrNull ?: false
      val agent = string("agentId")?.trim()?.ifEmpty { null }
      val session = string("sessionKey")?.trim()?.ifEmpty { null }
      return GatewayPushPayload(title, body, tag, renotify, path, route, agent, session)
    }
  }
}
