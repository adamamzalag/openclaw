package ai.openclaw.app.gateway

import ai.openclaw.app.NodeApp
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Wakes the sessions of a running process. It never starts a runtime or a connection of its own. */
class GatewayReconnectAlarmReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val app = context.applicationContext as? NodeApp ?: return
    // Runtime construction can hold the lock peekRuntime needs, so stay off the main thread.
    val pending: PendingResult? = goAsync()
    app
      .launchRuntimeTask { app.peekRuntime()?.onGatewayReconnectAlarm() }
      .invokeOnCompletion { pending?.finish() }
  }
}
