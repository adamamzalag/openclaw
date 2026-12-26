package ai.openclaw.app

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.OpenClawTheme
import ai.openclaw.app.ui.RootScreen
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
  private val viewModel: MainViewModel by viewModels()
  private val permissionRequester: PermissionRequester
    get() = (application as NodeApp).permissionRequester
  private var initializedViewModel: MainViewModel? = null
  private var foreground = false
  private val pendingIntentRouter = MainActivityPendingIntentRouter()
  private val runtimeUiStarter = MainActivityRuntimeUiStarter()
  private var screenshotScene: AndroidScreenshotScene? = null
  private var firstScreenComposed = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    pendingIntentRouter.setInitialIntent(intent)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    permissionRequester.attach(this)
    if (BuildConfig.DEBUG) {
      screenshotScene = parseAndroidScreenshotModeIntent(intent)
      if (screenshotScene != null) hideScreenshotModeStatusBar()
    }

    window.decorView.holdFirstDrawUntil(SPLASH_HOLD_LIMIT_MS) { firstScreenComposed }

    setContent {
      var activeViewModel by remember { mutableStateOf<MainViewModel?>(null) }

      LaunchedEffect(Unit) {
        withFrameNanos { }
        withContext(Dispatchers.Default) {
          val app = application as NodeApp
          app.prefs
          // The ViewModel reads restored drafts while it is constructed on the main thread.
          app.chatDraftStore.load()
        }
        val readyViewModel = viewModel
        screenshotScene?.let(readyViewModel::enterScreenshotFixtureMode)
        activateViewModel(readyViewModel, restored = savedInstanceState != null)
        activeViewModel = readyViewModel
      }

      val currentViewModel = activeViewModel
      if (currentViewModel != null) {
        val appearanceThemeMode by currentViewModel.appearanceThemeMode.collectAsState()
        val appearanceTextScale by currentViewModel.appearanceTextScale.collectAsState()
        OpenClawTheme(themeMode = appearanceThemeMode, textScale = appearanceTextScale) {
          RootScreen(viewModel = currentViewModel)
        }
        SideEffect { firstScreenComposed = true }
      }
    }
  }

  private fun hideScreenshotModeStatusBar() {
    WindowCompat
      .getInsetsController(window, window.decorView)
      .apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.statusBars())
      }
  }

  override fun onStart() {
    super.onStart()
    foreground = true
    initializedViewModel?.setForeground(true)
  }

  override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
    super.onTopResumedActivityChanged(isTopResumedActivity)
    // minSdk 31 guarantees this callback and lets multi-resume select the actually interactive task.
    updateTopResumedPermissionHost(
      isTopResumedActivity = isTopResumedActivity,
      activate = { permissionRequester.activate(this) },
      deactivate = { permissionRequester.deactivate(this) },
      refreshPermissionSurface = { initializedViewModel?.refreshNodePermissionSurface() },
    )
  }

  override fun onStop() {
    // Top-resumed ownership normally clears first; this also covers abnormal lifecycle ordering.
    permissionRequester.deactivate(this)
    foreground = false
    if (shouldNotifyRuntimeBackgrounded(isChangingConfigurations)) {
      initializedViewModel?.setForeground(false)
    }
    super.onStop()
  }

  override fun onDestroy() {
    permissionRequester.detach(this)
    super.onDestroy()
  }

  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    initializedViewModel?.setInitialChatEligible(false)
    setIntent(intent)
    pendingIntentRouter.onNewIntent(intent) { routedIntent ->
      initializedViewModel?.let { handleLaunchIntent(viewModel = it, intent = routedIntent) }
    }
  }

  override fun onRequestPermissionsResult(
    requestCode: Int,
    permissions: Array<String>,
    grantResults: IntArray,
  ) {
    // AppCompatActivity marks this callback @CallSuper; it preserves Fragment and ActivityResult dispatch.
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    permissionRequester.onRequestPermissionsResult(requestCode, permissions, grantResults)
    initializedViewModel?.refreshNodePermissionSurface()
  }

  /**
   * Wires MainViewModel only after the first frame callback and background prefs warm-up.
   */
  private suspend fun activateViewModel(
    readyViewModel: MainViewModel,
    restored: Boolean,
  ) {
    if (initializedViewModel != null) return
    if (!readyViewModel.claimInitialIntentRouting()) {
      pendingIntentRouter.discardInitialIntent()
    }
    readyViewModel.setInitialChatEligible(
      pendingIntentRouter.isOrdinaryLauncher(
        restored = restored,
        screenshot = screenshotScene != null,
        onboarded = readyViewModel.onboardingCompleted.value,
      ),
    )
    initializedViewModel = readyViewModel
    readyViewModel.setForeground(foreground)
    startViewModelCollectors(readyViewModel)
    pendingIntentRouter.activate { initialIntent ->
      handleLaunchIntent(viewModel = readyViewModel, intent = initialIntent)
    }
    readyViewModel.reportShareLaunchOverflow(pendingIntentRouter.takeShareOverflowCount())
    readyViewModel.prepareInitialChat()
  }

  /**
   * Starts lifecycle collectors after ViewModel construction so they cannot force early startup.
   */
  private fun startViewModelCollectors(readyViewModel: MainViewModel) {
    collectStarted(readyViewModel.preventSleep) { enabled ->
      if (enabled) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      }
    }

    collectStarted(readyViewModel.appearanceThemeMode) { mode ->
      // The system draws the splash before the app can read this preference, so store it for next launch.
      splashScreen.setSplashScreenTheme(splashThemeFor(mode))
    }

    collectStarted(readyViewModel.runtimeInitialized) { ready ->
      runtimeUiStarter.onRuntimeInitialized(
        ready = ready,
        startRuntimeUi = screenshotScene == null,
        attachRuntimeUi = {
          // Runtime UI helpers need an Activity owner, so attach once after NodeRuntime is ready.
          readyViewModel.attachRuntimeUi(owner = this@MainActivity, permissionRequester = permissionRequester)
        },
        startNodeService = {
          NodeForegroundService.start(this@MainActivity)
        },
      )
    }

    collectStarted(readyViewModel.shareLaunchOverflowRevision) { revision ->
      if (revision == 0L) return@collectStarted
      repeat(readyViewModel.takeShareLaunchOverflowCount()) {
        Toast
          .makeText(
            this@MainActivity,
            nativeString("Too many shares are waiting to be added."),
            Toast.LENGTH_SHORT,
          ).show()
      }
    }
  }

  private fun <T> collectStarted(
    states: Flow<T>,
    onValue: suspend (T) -> Unit,
  ) {
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) { states.collect(onValue) }
    }
  }

  private fun handleLaunchIntent(
    viewModel: MainViewModel,
    intent: Intent?,
  ) {
    if (intent?.isShareLaunchIntent() == true) {
      viewModel.handleShareLaunchIntent(intent)
      return
    }
    (application as NodeApp).prefs.pushTaps.take(intent)?.let { tap ->
      viewModel.openGatewayPush(tap)
      return
    }
    (application as NodeApp).peekRuntime()?.attention?.take(intent)?.let { target ->
      viewModel.openAttentionNotification(target)
      return
    }
    parseConversationNotificationLaunchIntent(
      intent = intent,
      takeTarget = (application as NodeApp).conversationNotificationLaunchStore::take,
    )?.let { target ->
      viewModel.openConversationNotification(target)
      return
    }
    parseHomeDestinationIntent(intent)?.let { destination ->
      viewModel.requestHomeDestination(destination)
      return
    }
    val request = parseAssistantLaunchIntent(intent) ?: return
    viewModel.handleAssistantLaunch(request)
  }
}

/** Queues shares until ViewModel activation while retaining only the latest ordinary launch intent. */
internal class MainActivityPendingIntentRouter {
  private data class PendingLaunchIntent(
    val sequence: Long,
    val intent: Intent,
    val initial: Boolean,
  )

  private var activated = false
  private var sequence = 0L
  private val pendingShareIntents = ArrayDeque<PendingLaunchIntent>()
  private var pendingNonShareIntent: PendingLaunchIntent? = null
  private var shareOverflowCount = 0

  fun setInitialIntent(intent: Intent?) {
    if (!activated && intent != null) store(intent = intent, initial = true)
  }

  fun onNewIntent(
    intent: Intent,
    routeIntent: (Intent) -> Unit,
  ): Boolean {
    if (!activated) return store(intent = intent, initial = false)
    routeIntent(intent)
    return true
  }

  fun isOrdinaryLauncher(
    restored: Boolean,
    screenshot: Boolean,
    onboarded: Boolean,
  ): Boolean {
    if (restored || screenshot || !onboarded || pendingShareIntents.isNotEmpty()) return false
    val intent = pendingNonShareIntent?.takeIf { it.initial }?.intent ?: return false
    return intent.action == Intent.ACTION_MAIN &&
      intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
      intent.data == null && intent.type == null && intent.clipData == null &&
      intent.selector == null && intent.extras?.isEmpty != false
  }

  fun discardInitialIntent() {
    if (activated) return
    pendingShareIntents.removeAll { it.initial }
    if (pendingNonShareIntent?.initial == true) pendingNonShareIntent = null
  }

  fun activate(routeIntent: (Intent) -> Unit): Boolean {
    if (activated) return false
    activated = true
    (pendingShareIntents + listOfNotNull(pendingNonShareIntent))
      .sortedBy(PendingLaunchIntent::sequence)
      .forEach { pending -> routeIntent(pending.intent) }
    pendingShareIntents.clear()
    pendingNonShareIntent = null
    return true
  }

  fun takeShareOverflowCount(): Int =
    shareOverflowCount.also {
      shareOverflowCount = 0
    }

  private fun store(
    intent: Intent,
    initial: Boolean,
  ): Boolean {
    val pending = PendingLaunchIntent(sequence = sequence++, intent = intent, initial = initial)
    if (!intent.isShareLaunchIntent()) {
      pendingNonShareIntent = pending
      return true
    }
    if (pendingShareIntents.size >= MAX_PENDING_CHAT_SHARES) {
      shareOverflowCount += 1
      return false
    }
    pendingShareIntents.addLast(pending)
    return true
  }
}

private fun Intent.isShareLaunchIntent(): Boolean = action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE

/** Keeps launch intents one-shot across same-process Activity recreation, but not process death. */
internal class MainActivityInitialIntentGate {
  private var claimed = false

  fun claim(): Boolean {
    if (claimed) return false
    claimed = true
    return true
  }
}

internal fun shouldNotifyRuntimeBackgrounded(isChangingConfigurations: Boolean): Boolean = !isChangingConfigurations

internal fun updateTopResumedPermissionHost(
  isTopResumedActivity: Boolean,
  activate: () -> Unit,
  deactivate: () -> Unit,
  refreshPermissionSurface: () -> Unit,
) {
  if (isTopResumedActivity) {
    activate()
    refreshPermissionSurface()
  } else {
    deactivate()
  }
}

/** Preserves one-shot runtime UI startup while allowing screenshot fixtures to skip side effects. */
internal class MainActivityRuntimeUiStarter {
  private var completed = false

  fun onRuntimeInitialized(
    ready: Boolean,
    startRuntimeUi: Boolean,
    attachRuntimeUi: () -> Unit,
    startNodeService: () -> Unit,
  ) {
    if (!ready || completed) return
    if (startRuntimeUi) attachRuntimeUi()
    completed = true
    if (startRuntimeUi) startNodeService()
  }
}

internal const val SPLASH_HOLD_LIMIT_MS = 1_500L

@StyleRes
internal fun splashThemeFor(mode: AppearanceThemeMode): Int =
  when (mode) {
    AppearanceThemeMode.Dark -> R.style.Theme_OpenClawNode_Launch
    AppearanceThemeMode.Light -> R.style.Theme_OpenClawNode_Launch_Light
    AppearanceThemeMode.System -> R.style.Theme_OpenClawNode_Launch_System
  }

internal fun View.holdFirstDrawUntil(
  limitMs: Long,
  now: () -> Long = SystemClock::uptimeMillis,
  ready: () -> Boolean,
) {
  val deadline = now() + limitMs
  viewTreeObserver.addOnPreDrawListener(
    object : ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw(): Boolean {
        if (!ready() && now() < deadline) return false
        viewTreeObserver.removeOnPreDrawListener(this)
        return true
      }
    },
  )
}
