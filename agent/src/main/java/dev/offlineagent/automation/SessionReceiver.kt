package dev.offlineagent.automation

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dev.offlineagent.AgentApp
import dev.offlineagent.ui.MainActivity

class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = (context.applicationContext as AgentApp).controller
        val session = intent.getStringExtra("session") ?: return
        if (controller.state.value.id != session) return
        when (intent.action) {
            STOP -> controller.stop()
            PAUSE -> controller.pause()
        }
    }

    companion object {
        const val STOP = "dev.offlineagent.STOP"
        const val PAUSE = "dev.offlineagent.PAUSE"
    }
}

class SessionNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun available(): Boolean {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Automation sessions", NotificationManager.IMPORTANCE_LOW))
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }

    @SuppressLint("MissingPermission")
    fun show(session: String, status: String) {
        if (!available()) return
        fun action(command: String, code: Int): PendingIntent = PendingIntent.getBroadcast(context, code,
            Intent(context, SessionReceiver::class.java).setAction(command).putExtra("session", session),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Offline Android Agent")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Pause", action(SessionReceiver.PAUSE, 1)).build())
            .addAction(Notification.Action.Builder(null, "Stop", action(SessionReceiver.STOP, 2)).build())
            .build()
        manager.notify(ID, notification)
    }

    fun clear() = manager.cancel(ID)
    companion object {
        private const val CHANNEL = "automation"
        private const val ID = 91
    }
}
