package ai.openclaw.app.ui

import ai.openclaw.app.GatewayModelProviderSummary
import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.MainViewModel
import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.nativeText
import ai.openclaw.app.i18n.resolveNativeText
import ai.openclaw.app.i18n.verbatimText
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.search.GlobalSearch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.vector.ImageVector

@Composable
internal fun CommandPalette(
  viewModel: MainViewModel,
  onDismiss: () -> Unit,
  onOpen: (CommandAction) -> Unit,
  onOpenSession: (String, String?) -> Unit,
) {
  val isConnected by viewModel.isConnected.collectAsState()
  val sessions by viewModel.chatSessions.collectAsState()
  val models by viewModel.providerModelCatalog.collectAsState()
  val providers by viewModel.modelAuthProviders.collectAsState()
  val desktopObserveAvailable by viewModel.desktopObserveAvailable.collectAsState()
  val gatewayId = viewModel.activeGatewayStableId.collectAsState().value
  val revision = viewModel.gatewayCatalogRevision.collectAsState().value
  key(gatewayId) {
    GlobalSearch(
      sessions = sessions,
      gatewayId = gatewayId,
      revision = revision,
      connected = isConnected,
      desktopObserveAvailable = desktopObserveAvailable,
      providerSubtitle = providerCommandSubtitle(isConnected, providers, models),
      search = viewModel::searchSessions,
      onDismiss = onDismiss,
      onOpen = onOpen,
      onOpenSession = { sessionKey, agentId ->
        if (gatewayId == viewModel.activeGatewayStableId.value && revision == viewModel.gatewayCatalogRevision.value) {
          onOpenSession(sessionKey, agentId)
        }
      },
    )
  }
}

internal sealed interface CommandAction {
  data object Chat : CommandAction

  data object Voice : CommandAction

  data object Sessions : CommandAction

  data class Settings(
    val route: SettingsRoute,
  ) : CommandAction
}

internal fun commandItems(
  query: String,
  desktopObserveAvailable: Boolean,
  providerSubtitle: String,
): List<CommandItem> =
  buildList<CommandAction> {
    add(CommandAction.Chat)
    add(CommandAction.Voice)
    add(CommandAction.Sessions)
    add(CommandAction.Settings(SettingsRoute.ProvidersModels))
    add(CommandAction.Settings(SettingsRoute.Home))
    if (query.isNotEmpty()) addAll(SettingsRoute.entries.map { CommandAction.Settings(it) })
  }.distinct()
    .filter { it !is CommandAction.Settings || it.route.isAvailable(desktopObserveAvailable) }
    .map { action ->
      when (action) {
        CommandAction.Chat -> {
          CommandItem(action, nativeText("Open Chat"), nativeText("Start or continue a conversation"), ClawIcons.Chat)
        }

        CommandAction.Voice -> {
          CommandItem(action, nativeText("Start Voice"), nativeText("Talk or dictate with OpenClaw"), ClawIcons.Mic)
        }

        CommandAction.Sessions -> {
          CommandItem(action, nativeText("Browse Threads"), nativeText("Find previous conversations"), ClawIcons.Threads)
        }

        is CommandAction.Settings -> {
          val route = action.route
          val subtitle =
            when (route) {
              SettingsRoute.Home -> nativeText("Gateway, voice, notifications, privacy")
              SettingsRoute.ProvidersModels -> verbatimText(providerSubtitle)
              SettingsRoute.SystemAgent -> nativeText("Setup, status, and repair")
              else -> checkNotNull(route.category).title
            }
          CommandItem(action, route.title, subtitle, route.icon)
        }
      }
    }.filter { it.matches(query) }

internal data class CommandItem(
  val action: CommandAction,
  val title: NativeText,
  val subtitle: NativeText,
  val icon: ImageVector,
) {
  fun matches(query: String): Boolean =
    query.isEmpty() ||
      title.resolveNativeText().contains(query, ignoreCase = true) ||
      subtitle.resolveNativeText().contains(query, ignoreCase = true) ||
      (
        action is CommandAction.Settings && action.route.category
          ?.title
          ?.resolveNativeText()
          ?.contains(query, ignoreCase = true) == true
      )
}

internal fun commandSessionMatches(
  title: String,
  query: String,
): Boolean = query.isEmpty() || title.contains(query, ignoreCase = true)

internal fun commandActionAccessibilityDescription(
  action: CommandAction,
  title: String,
  resolve: (String, String) -> String = { source, argument -> nativeString(source, argument) },
): String = if (action is CommandAction.Settings) resolve("Open \${row.title}", title) else title

internal fun providerCommandSubtitle(
  isConnected: Boolean,
  providers: List<GatewayModelProviderSummary>,
  models: List<GatewayModelSummary>,
): String {
  if (!isConnected) return nativeString("Connect Gateway to view providers")
  val rows = providerRows(providers = providers, models = models)
  val readyProviderCount = rows.count { it.ready }
  if (readyProviderCount > 0) return nativeString("\$readyProviderCount providers ready", readyProviderCount)
  if (rows.any { it.availability == ProviderAvailability.Unknown }) return nativeString("Provider availability unknown")
  return nativeString("No ready providers")
}
