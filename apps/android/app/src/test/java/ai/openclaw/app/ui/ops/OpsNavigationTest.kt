package ai.openclaw.app.ui.ops

import ai.openclaw.app.ui.SettingsRoute
import ai.openclaw.app.ui.ShellNavigation
import ai.openclaw.app.ui.SidebarDestination
import ai.openclaw.app.ui.Tab
import ai.openclaw.app.ui.orderedSidebarDestinations
import ai.openclaw.app.ui.sidebarMorePages
import org.junit.Assert.assertEquals
import org.junit.Test

class OpsNavigationTest {
  @Test
  fun moreKeepsBothDestinationsEvenWhenEveryCustomizablePageIsVisible() {
    val pages = orderedSidebarDestinations(emptyList())
    val more = sidebarMorePages(pages, pages)
    assertEquals(listOf(SidebarDestination.Updates, SidebarDestination.Busyness), more)
    val nav = ShellNavigation()
    for ((destination, expected) in more.zip(listOf(Tab.GatewayUpdates, Tab.SystemBusyness))) {
      nav.selectTab(checkNotNull(destination.tab))
      assertEquals(expected, nav.activeTab)
      nav.back()
      assertEquals(Tab.Overview, nav.activeTab)
    }
  }

  @Test
  fun settingsUpdatesLinkReturnsToAboutAndThenSettings() {
    val nav = ShellNavigation(activeTab = Tab.Settings)
    nav.openSettingsRouteFromHome(SettingsRoute.About)
    nav.openDetailTab(Tab.GatewayUpdates)
    nav.back()
    assertEquals(Tab.Settings, nav.activeTab)
    assertEquals(SettingsRoute.About, nav.settingsRoute)
    nav.back()
    assertEquals(SettingsRoute.Home, nav.settingsRoute)
    assertEquals(Tab.Settings, nav.activeTab)
  }
}
