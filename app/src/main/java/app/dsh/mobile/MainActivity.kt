package app.dsh.mobile

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.dsh.mobile.ui.App

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()
    private val app get() = application as DshApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light system-bar icons on its black background.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) open(intent)
        setContent { App(model) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onResume() {
        super.onResume()
        app.foreground = true
        model.refreshNotifications()
        app.syncWatch()
    }

    override fun onPause() {
        app.foreground = false
        super.onPause()
    }

    /** A pairing link connects; a tapped notification opens its chat. */
    private fun open(intent: Intent?) {
        intent?.getStringExtra(Notifier.EXTRA_SESSION)?.let(model::openFromNotification)
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.let(model::connect)
    }
}
