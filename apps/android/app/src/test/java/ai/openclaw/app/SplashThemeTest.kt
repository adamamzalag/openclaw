package ai.openclaw.app

import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import android.app.Activity
import android.content.ComponentName
import android.view.ContextThemeWrapper
import android.view.View
import androidx.annotation.StyleRes
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SplashThemeTest {
  @get:Rule val composeRule = createComposeRule()

  private val app = RuntimeEnvironment.getApplication()

  @Test
  @Config(qualifiers = "notnight")
  fun lightDeviceKeepsExplicitChoicesAndFollowsSystem() = verifySplash(systemDark = false)

  @Test
  @Config(qualifiers = "night")
  fun darkDeviceKeepsExplicitChoicesAndFollowsSystem() = verifySplash(systemDark = true)

  @Test
  @Suppress("DEPRECATION")
  fun launcherActivityStartsWithTheDefaultAppearanceSplash() {
    val info = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
    assertEquals(splashThemeFor(AppearanceThemeMode.fromRawValue(null)), info.themeResource)
  }

  @Test
  fun firstDrawWaitsForTheRealScreenButNeverPastTheLimit() {
    val view = View(Robolectric.buildActivity(Activity::class.java).setup().get())
    var now = 0L
    var ready = false
    view.holdFirstDrawUntil(limitMs = 100, now = { now }) { ready }
    assertTrue("Draw stays cancelled while the screen is not ready", view.viewTreeObserver.dispatchOnPreDraw())
    ready = true
    assertFalse(view.viewTreeObserver.dispatchOnPreDraw())
    ready = false
    assertFalse("The hold is released for good", view.viewTreeObserver.dispatchOnPreDraw())

    view.holdFirstDrawUntil(limitMs = 100, now = { now }) { false }
    assertTrue(view.viewTreeObserver.dispatchOnPreDraw())
    now = 100
    assertFalse("Slow storage cannot block drawing", view.viewTreeObserver.dispatchOnPreDraw())
  }

  private fun verifySplash(systemDark: Boolean) {
    var dark = 0
    var light = 0
    composeRule.setContent {
      ClawDesignTheme(dark = true) { dark = ClawTheme.colors.canvas.toArgb() }
      ClawDesignTheme(dark = false) { light = ClawTheme.colors.canvas.toArgb() }
    }
    composeRule.waitForIdle()
    assertSplash(AppearanceThemeMode.Dark, dark, lightBars = false)
    assertSplash(AppearanceThemeMode.Light, light, lightBars = true)
    assertSplash(AppearanceThemeMode.System, if (systemDark) dark else light, lightBars = !systemDark)
  }

  private fun assertSplash(
    mode: AppearanceThemeMode,
    background: Int,
    lightBars: Boolean,
  ) {
    val theme = splashThemeFor(mode)
    assertEquals("$mode splash canvas", background, attribute(theme, android.R.attr.windowSplashScreenBackground) { getColor(0, 0) })
    assertEquals("$mode status icons", lightBars, attribute(theme, android.R.attr.windowLightStatusBar) { getBoolean(0, !lightBars) })
    assertEquals(
      "$mode splash icon",
      R.mipmap.ic_launcher_foreground,
      attribute(theme, android.R.attr.windowSplashScreenAnimatedIcon) { getResourceId(0, 0) },
    )
  }

  private fun <T> attribute(
    @StyleRes theme: Int,
    attribute: Int,
    read: android.content.res.TypedArray.() -> T,
  ): T {
    val values = ContextThemeWrapper(app, theme).obtainStyledAttributes(intArrayOf(attribute))
    return try {
      values.read()
    } finally {
      values.recycle()
    }
  }
}
