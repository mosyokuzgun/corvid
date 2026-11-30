package io.github.mosyokuzgun.corvid.stream

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.mosyokuzgun.corvid.CorvidApp
import io.github.mosyokuzgun.corvid.MainActivity
import io.github.mosyokuzgun.corvid.R

/**
 * Keeps the app in the foreground while the phone sends a stream, so it goes on when the
 * screen turns off or another app is opened. Android requires the notification it shows.
 */
class StreamService : Service() {

    companion object {
        private const val CHANNEL = "stream"
        private const val ID = 1
        const val ACTION_STOP = "io.github.mosyokuzgun.corvid.STOP"

        fun start(context: Context) {
            val i = Intent(context, StreamService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StreamService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as CorvidApp).publisher.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Yayın", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, StreamService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_corvid)
            .setContentTitle("Corvid'e yayın gönderiliyor")
            .setContentText("Durdurmak için dokunun ya da uygulamayı açın.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Durdur", stop)
            .build()
        // only the types whose permission is granted (a USB card needs neither camera nor microphone)
        var type = 0
        if (Build.VERSION.SDK_INT >= 30) {
            fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
            if (has(Manifest.permission.CAMERA)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (has(Manifest.permission.RECORD_AUDIO)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        try {
            ServiceCompat.startForeground(this, ID, n, type)
        } catch (_: Exception) {
            try {
                ServiceCompat.startForeground(this, ID, n, if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
            } catch (_: Exception) {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
}
