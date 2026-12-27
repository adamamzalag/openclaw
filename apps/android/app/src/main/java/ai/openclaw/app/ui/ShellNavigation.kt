package ai.openclaw.app.ui

import ai.openclaw.app.resolveAgentIdFromMainSessionKey
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Back remembers this many linked threads; the oldest origins fall off first. */
internal const val MAX_CHAT_ORIGINS = 16

/** One chat on one Gateway. Its key can be written with or without the agent prefix. */
@Serializable
internal data class ChatDestination(
  val gatewayId: String?,
  val agentId: String?,
  val sessionKey: String,
) {
  private val owner: String? get() = (resolveAgentIdFromMainSessionKey(sessionKey) ?: agentId)?.lowercase()
  private val bareKey: String
    get() = if (resolveAgentIdFromMainSessionKey(sessionKey) == null) sessionKey else sessionKey.split(":", limit = 3).last()

  /** The same bare key names a different chat for every agent, so an unknown agent matches nothing. */
  fun isSameChatAs(other: ChatDestination): Boolean = gatewayId == other.gatewayId && bareKey == other.bareKey && owner != null && owner == other.owner

  /** Whether switching to this chat from [current] is sure to open it: same Gateway, known agent. */
  fun isReachableFrom(current: ChatDestination): Boolean = gatewayId == current.gatewayId && owner != null
}

/** Where a chat was being read. Row keys change with every history load, so [entryId] is what finds the row again. */
@Serializable
internal data class ChatReadingPosition(
  val itemKey: String,
  val offset: Int,
  val entryId: String? = null,
)

/** The chat a linked thread was opened from, and the place in it unless it was at the latest reply. */
@Serializable
internal data class ChatOrigin(
  val chat: ChatDestination,
  val title: String,
  val reading: ChatReadingPosition? = null,
)

@Serializable
private data class SavedChatOrigins(
  val origins: List<ChatOrigin>,
  val current: ChatDestination?,
  val deepLinked: ChatDestination? = null,
)

internal fun initialShellTab(
  eligible: Boolean,
  currentOwnerHasChat: Boolean,
): Tab = if (eligible && currentOwnerHasChat) Tab.Chat else Tab.Overview

/**
 * Shell navigation state: the visible tab, the open settings route, and where Back
 * returns after a cross-tab detail open. All tab/route transitions go through this
 * class so Back semantics stay consistent across every entry point.
 */
internal class ShellNavigation(
  activeTab: Tab = Tab.Overview,
  settingsRoute: SettingsRoute = SettingsRoute.Home,
  returnTab: Tab? = null,
  settingsRouteFromHome: Boolean = false,
  dashboardSessionKey: String = "main",
  chatOrigins: List<ChatOrigin> = emptyList(),
  linkedChat: ChatDestination? = null,
  deepLinkedChat: ChatDestination? = null,
) {
  var activeTab by mutableStateOf(activeTab)
    private set
  var settingsRoute by mutableStateOf(settingsRoute)
    private set
  var dashboardSessionKey by mutableStateOf(dashboardSessionKey)
    private set

  // Single-slot origin: Back from a cross-tab detail (settings route, Sessions,
  // Providers) returns to the tab that opened it; deeper history intentionally
  // collapses to Overview so the shell never accumulates a navigation stack.
  private var returnTab by mutableStateOf(returnTab)

  // Distinguishes a detail reached from the Settings Home list (Back unwinds to
  // Home) from one opened cross-tab (Back leaves the Settings tab entirely).
  private var settingsRouteFromHome by mutableStateOf(settingsRouteFromHome)

  // Only opening a linked thread adds an origin. The history describes [linkedChat] alone, so reaching
  // any other chat by another route ends it.
  private var chatOrigins by mutableStateOf(chatOrigins)
  private var linkedChat by mutableStateOf(linkedChat)

  // Opened from outside the app, so nothing was left behind; its verified parent becomes the origin.
  private var deepLinkedChat by mutableStateOf(deepLinkedChat)

  val awaitsChatParent: Boolean get() = deepLinkedChat != null

  /** Where Back and the return pill lead from the open linked thread. */
  val chatOrigin: ChatOrigin? get() = chatOrigins.lastOrNull()

  /** Records an explicit step from [origin] into one of its linked threads. */
  fun openLinkedChat(
    origin: ChatOrigin,
    destination: ChatDestination,
  ) {
    if (origin.chat.isSameChatAs(destination)) return
    val history = if (linkedChat?.isSameChatAs(origin.chat) == true) chatOrigins else emptyList()
    // Going back to a chat already on the path unwinds to it instead of looping.
    val revisited = history.indexOfFirst { it.chat.isSameChatAs(destination) }
    chatOrigins = if (revisited >= 0) history.take(revisited) else (history + origin).takeLast(MAX_CHAT_ORIGINS)
    linkedChat = destination.takeIf { chatOrigins.isNotEmpty() }
    deepLinkedChat = null
  }

  /** Records that [destination] was opened by a notification rather than from another chat. */
  fun openDeepLinkedChat(destination: ChatDestination) {
    if (linkedChat?.isSameChatAs(destination) == true) return
    clearChatOrigins()
    deepLinkedChat = destination
  }

  /** Lets Back from the deep-linked [child] lead to its verified [parent]. */
  fun adoptChatParent(
    parent: ChatOrigin,
    child: ChatDestination,
  ) {
    if (deepLinkedChat?.isSameChatAs(child) == true) openLinkedChat(parent, child)
  }

  /** Drops the history once the open chat is no longer the linked thread it belongs to. */
  fun retainChatOrigins(current: ChatDestination) {
    if ((linkedChat ?: deepLinkedChat)?.isSameChatAs(current) == false) clearChatOrigins()
  }

  /**
   * Takes the origin of the visible linked thread; null leaves Back to the tabs. [current] is the chat open at this
   * moment: history that does not belong to it is dropped, and nothing is taken while it is unknown.
   */
  fun popChatOrigin(current: ChatDestination?): ChatOrigin? {
    if (activeTab != Tab.Chat || current == null) return null
    retainChatOrigins(current)
    val origin = chatOrigins.lastOrNull() ?: return null
    if (!origin.chat.isReachableFrom(current)) {
      clearChatOrigins()
      return null
    }
    chatOrigins = chatOrigins.dropLast(1)
    linkedChat = origin.chat.takeIf { chatOrigins.isNotEmpty() }
    return origin
  }

  private fun clearChatOrigins() {
    chatOrigins = emptyList()
    linkedChat = null
    deepLinkedChat = null
  }

  /** Tab-bar-style switch: Back from the selected tab returns to Overview. */
  fun selectTab(tab: Tab) {
    if (tab != Tab.Chat || activeTab != Tab.Chat) clearChatOrigins()
    if (tab == Tab.Settings) settingsRoute = SettingsRoute.Home
    settingsRouteFromHome = false
    returnTab = null
    activeTab = tab
  }

  /** Opens a settings route from another tab, remembering the origin for Back. */
  fun openSettingsRoute(route: SettingsRoute) {
    settingsRoute = route
    settingsRouteFromHome = false
    openDetailTab(Tab.Settings)
  }

  /** Opens a settings route from the Settings Home list; Back returns to Home. */
  fun openSettingsRouteFromHome(route: SettingsRoute) {
    settingsRoute = route
    settingsRouteFromHome = true
  }

  /** Opens a detail tab (Sessions, Providers) from another tab, remembering the origin for Back. */
  fun openDetailTab(tab: Tab) {
    if (activeTab != tab) returnTab = activeTab
    activeTab = tab
  }

  /** Opens the web dashboard for the chat session that initiated navigation. */
  fun openSessionDashboard(sessionKey: String) {
    dashboardSessionKey = sessionKey
    openDetailTab(Tab.Dashboard)
  }

  /** Unwinds one Back step: settings detail to Home or origin, otherwise tab to origin or Overview. */
  fun back() {
    if (activeTab == Tab.Settings && settingsRoute != SettingsRoute.Home) {
      settingsRoute = SettingsRoute.Home
      if (settingsRouteFromHome) {
        settingsRouteFromHome = false
        return
      }
    }
    if (activeTab == Tab.Dashboard) dashboardSessionKey = "main"
    activeTab = returnTab ?: Tab.Overview
    returnTab = null
  }

  companion object {
    // Android may restore a saved Voice destination from before voice moved into
    // Chat. Normalize it here so runtime navigation only contains live screens.
    private fun restoreTab(name: String): Tab = if (name == "Voice") Tab.Chat else Tab.valueOf(name)

    /** Persists shell navigation across process death for rememberSaveable. */
    val Saver =
      listSaver<ShellNavigation, String>(
        save = { nav ->
          listOfNotNull(
            nav.activeTab.name,
            nav.settingsRoute.name,
            nav.returnTab?.name.orEmpty(),
            nav.settingsRouteFromHome.toString(),
            nav.dashboardSessionKey,
            if (nav.chatOrigins.isEmpty() && nav.deepLinkedChat == null) {
              null
            } else {
              Json.encodeToString(SavedChatOrigins(nav.chatOrigins, nav.linkedChat, nav.deepLinkedChat))
            },
          )
        },
        restore = { saved ->
          val chats = saved.getOrNull(5)?.let { runCatching { Json.decodeFromString<SavedChatOrigins>(it) }.getOrNull() }
          ShellNavigation(
            activeTab = restoreTab(saved[0]),
            settingsRoute = SettingsRoute.valueOf(saved[1]),
            returnTab = saved[2].takeIf { it.isNotEmpty() }?.let(::restoreTab),
            settingsRouteFromHome = saved[3].toBoolean(),
            dashboardSessionKey = saved.getOrNull(4) ?: "main",
            chatOrigins = chats?.origins.orEmpty(),
            linkedChat = chats?.current,
            deepLinkedChat = chats?.deepLinked,
          )
        },
      )
  }
}
