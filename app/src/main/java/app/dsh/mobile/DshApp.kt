package app.dsh.mobile

import android.app.Application
import android.content.Context
import android.os.Build
import app.dsh.mobile.data.AgentStore
import app.dsh.mobile.data.ChatCache
import app.dsh.mobile.data.DshApi
import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.KeystoreVault
import app.dsh.mobile.data.TickStore
import java.io.File

class DshApp : Application() {
    val api: DshApi by lazy { DshClient(KeystoreVault(this), deviceLabel = "DSH Android (${Build.MODEL})") }

    /** The pinned chats of the paired host. One instance: the screens and the background service share it. */
    val agents: AgentStore by lazy { AgentStore(this) }
    val demoAgents: AgentStore by lazy { AgentStore(this, "demo-agents") }

    /** The last messages of each pinned chat of the paired host, for reading offline. */
    val chats: ChatCache by lazy { ChatCache(File(filesDir, "chats")) }

    /** The ticks the user left on the checklists of the cards. */
    val ticks: TickStore by lazy { TickStore(this) }

    /** Whether an activity of the app is on screen, and which chat it shows. */
    @Volatile var foreground = false
    @Volatile var openChat: String? = null

    private val prefs by lazy { getSharedPreferences("dsh", Context.MODE_PRIVATE) }

    /** The user's choice to be notified in the background. On until they turn it off. */
    var notificationsWanted: Boolean
        get() = prefs.getBoolean("notify", true)
        set(value) = prefs.edit().putBoolean("notify", value).apply()

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
    }

    /** Start or stop the background listener to match pairing, the user's choice and the permission. */
    fun syncWatch() {
        if (api.paired && notificationsWanted && Notifier.allowed(this)) WatchService.start(this) else WatchService.stop(this)
    }
}
