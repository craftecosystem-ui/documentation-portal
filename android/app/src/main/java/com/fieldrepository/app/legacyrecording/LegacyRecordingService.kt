package com.fieldrepository.app.legacyrecording

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fieldrepository.app.R
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.openAppIntent
import com.fieldrepository.app.recording.RecordingService

class LegacyRecordingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!LegacyTake.active) {
            stopSelf()
            return START_NOT_STICKY
        }
        RecordingService.ensureChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        LegacyTake.finaliseForLater()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        LegacyTake.finaliseForLater()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, openAppIntent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, RecordingService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_recording)
            .setContentText(applicationInfo.loadLabel(packageManager))
            .setContentTitle(TITLE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val TITLE = "Recording interview"
        private const val NOTIFICATION_ID = 7302

        fun start(context: Context) {
            val _ = attempt { ContextCompat.startForegroundService(context, Intent(context, LegacyRecordingService::class.java)) }
        }

        fun stop(context: Context) {
            if (LegacyTake.active) return
            val _ = attempt { context.stopService(Intent(context, LegacyRecordingService::class.java)) }
        }
    }
}
