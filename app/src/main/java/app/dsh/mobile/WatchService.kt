package app.dsh.mobile

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.dsh.mobile.data.HostEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the connection to the computer while the app is in the background and
 * turns host events into notifications for the chats the user pinned. Android
 * needs a foreground service for a long-lived socket; it runs as the
 * `remoteMessaging` type and shows one silent ongoing notification.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DshApp
        ServiceCompat.startForeground(
            this,
            Notifier.CONNECTION_ID,
            Notifier.connection(this),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0,
        )
        if (!started) {
            started = true
            scope.launch { app.api.events.collect { event -> deliver(app, event) } }
        }
        return START_STICKY
    }

    private fun deliver(app: DshApp, event: HostEvent) {
        val agent = app.agents.agents.value.firstOrNull { it.sessionId == event.sessionId } ?: return
        if (event is HostEvent.TurnFinished) {
            app.agents.update(agent.sessionId) {
                it.copy(preview = event.preview.lineSequence().firstOrNull { line -> line.isNotBlank() }.orEmpty().take(120), lastActivity = System.currentTimeMillis())
            }
        }
        // The user is looking at this chat: the reply or question is already on screen.
        if (app.foreground && app.openChat == agent.sessionId) return
        // Agent mode: the chat works on its own and speaks up through pings and questions only.
        if (agent.agentMode && event is HostEvent.TurnFinished) return
        app.agents.update(agent.sessionId) { it.copy(unread = true) }
        Notifier.post(this, agent, event)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, WatchService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, WatchService::class.java))
    }
}
