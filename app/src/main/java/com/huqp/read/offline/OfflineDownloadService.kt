package com.huqp.read.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.huqp.read.MainActivity
import com.huqp.read.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 轻量按需后台保活服务：
 * 仅在 [OfflineDownloadManager] 有活跃下载任务时挂一条安静的进度通知（支持暂停/取消），
 * 全部任务完成或暂停后立即 `stopSelf()`，平时零后台驻留。
 */
class OfflineDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                OfflineDownloadManager.pauseAll()
                stopSelfGracefully()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_ALL -> {
                OfflineDownloadManager.cancelAll()
                stopSelfGracefully()
                return START_NOT_STICKY
            }
        }

        val initial = buildNotification(OfflineDownloadManager.tasks.value.values.toList())
        startForegroundCompat(initial)

        if (observeJob == null) {
            observeJob = scope.launch {
                OfflineDownloadManager.tasks.collectLatest { map ->
                    val active = map.values.filter { it.status == DownloadTaskStatus.Downloading }
                    if (active.isEmpty()) {
                        stopSelfGracefully()
                    } else {
                        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NOTIFICATION_ID, buildNotification(active))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun stopSelfGracefully() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "离线缓存进度",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "展示小说与漫画离线下载进度"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(activeTasks: List<BookDownloadTask>): Notification {
        val first = activeTasks.firstOrNull()
        val unit = if (first?.isComic == true) "话" else "章"
        val title = when {
            first == null -> "正在离线缓存"
            activeTasks.size == 1 -> "正在缓存《${first.title}》"
            else -> "正在缓存《${first.title}》等 ${activeTasks.size} 本"
        }
        val total = activeTasks.sumOf { it.totalCount }.coerceAtLeast(1)
        val completed = activeTasks.sumOf { it.completedCount }.coerceIn(0, total)
        val contentText = if (first != null && activeTasks.size == 1) {
            "已缓存 ${first.completedCount} / ${first.totalCount} $unit"
        } else {
            "总进度 $completed / $total"
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OfflineDownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OfflineDownloadService::class.java).setAction(ACTION_CANCEL_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setProgress(total, completed, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "全部暂停", pauseIntent)
            .addAction(0, "取消", cancelIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "offline_download"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_PAUSE_ALL = "com.huqp.read.offline.PAUSE_ALL"
        private const val ACTION_CANCEL_ALL = "com.huqp.read.offline.CANCEL_ALL"
    }
}
