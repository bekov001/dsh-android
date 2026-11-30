package app.dsh.mobile

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.HostEvent

/** Notification channels and the notifications the app posts. */
object Notifier {
    const val CONNECTION = "connection"
    const val REPLIES = "replies"
    const val QUESTIONS = "questions"
    const val PINGS = "pings"
    const val CONNECTION_ID = 1
    const val EXTRA_SESSION = "app.dsh.mobile.session"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CONNECTION, "Connection to your computer", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Shown while the app listens for replies in the background"
                    setShowBadge(false)
                },
                NotificationChannel(REPLIES, "Replies", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A chat finished a reply"
                },
                NotificationChannel(QUESTIONS, "Questions", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "A chat asks you something and waits"
                },
                NotificationChannel(PINGS, "Pings", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "An agent pings you on purpose: something it watched for happened"
                },
            ),
        )
    }

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openChat(context: Context, sessionId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { if (sessionId != null) putExtra(EXTRA_SESSION, sessionId) }
        return PendingIntent.getActivity(context, sessionId?.hashCode() ?: 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun connection(context: Context) = NotificationCompat.Builder(context, CONNECTION)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Listening for replies")
        .setContentText("Your chats will notify you when they answer")
        .setContentIntent(openChat(context, null))
        .setOngoing(true)
        .setSilent(true)
        .build()

    /** A reply preview as plain text: notifications do not render markdown. */
    fun plain(markdown: String): String = markdown
        .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
        .replace(Regex("\\*\\*|__|`"), "")
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun post(context: Context, agent: Agent, event: HostEvent) {
        if (!allowed(context)) return
        val (channel, text) = when (event) {
            is HostEvent.TurnFinished -> REPLIES to plain(event.preview)
            is HostEvent.QuestionAsked -> QUESTIONS to event.question.ifBlank { "Waiting for your answer" }
            is HostEvent.Pinged -> PINGS to event.message
        }
        val urgent = event !is HostEvent.TurnFinished
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (event is HostEvent.QuestionAsked) "${agent.name} asks" else agent.name)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openChat(context, agent.sessionId))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(idOf(agent.sessionId, event is HostEvent.Pinged), notification)
    }

    /** One slot per chat for replies and questions, a second for pings. */
    private fun idOf(sessionId: String, ping: Boolean) = sessionId.hashCode() * 2 + if (ping) 1 else 0

    fun clear(context: Context, sessionId: String) {
        NotificationManagerCompat.from(context).apply {
            cancel(idOf(sessionId, false))
            cancel(idOf(sessionId, true))
        }
    }
}
