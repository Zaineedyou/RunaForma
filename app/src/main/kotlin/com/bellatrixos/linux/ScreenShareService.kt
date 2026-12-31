package com.bellatrixos.linux

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.bellatrixos.R
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Holds the MediaProjection the user agreed to and mirrors the phone's screen
 * through a hardware H.264 encoder (MediaCodec) into a FIFO in the guest's
 * runtime dir (`screen.fifo`), one packet per output buffer: a 20-byte
 * little-endian header (width, height, sequence, byte count), then the
 * Annex B bytes. A guest (Altair's Go Live) reads it as its screen capture
 * source and sends its bitrate/keyframe requests back through
 * `screen-ctrl.txt`. Started by [ScreenPermissionActivity] once the user
 * says yes; stopped when the guest removes `screen-share.request`
 * (the bridge in AudioBridge watches for that) or from the notification.
 *
 * Privacy, stated plainly because screen capture rightly worries people:
 * capture exists only between the user's grant of Android's recording
 * prompt and the guest withdrawing its request (or the user stopping the
 * projection from the system UI or the notification's Stop action);
 * packets go to the local FIFO in the shared guest runtime dir — readable
 * by any Linux process there (mode 0666), so "that guest" means the guest
 * side as a whole, not one verified app; RunaForma cannot tell which
 * guest wrote the request. RunaForma itself keeps no copy and has no
 * network path for the packets; it writes only the FIFO (if mkfifo fails,
 * the writer falls back to a regular file at the same path) and text
 * status files. Screen capture needs API 29+; below that this service
 * stops itself immediately. System audio (with the microphone permission)
 * travels the same way in `screen-audio.fifo`.
 */
class ScreenShareService : Service() {
    internal var projection: MediaProjection? = null
    internal var callback: MediaProjection.Callback? = null
    internal var display: VirtualDisplay? = null
    internal var reader: ImageReader? = null
    @Volatile internal var recorder: AudioRecord? = null
    @Volatile internal var capturing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT < 29) {
            stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data =
            if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getParcelableExtra(EXTRA_DATA)
            }
        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // The type goes first: getMediaProjection throws on Android 14+ unless the service already runs with it.
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification())
        }
        release()
        val p =
            try {
                getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            } catch (e: SecurityException) {
                Log.w(TAG, "no projection: ${e.message}")
                null
            }
        if (p == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        projection = p
        callback =
            object : MediaProjection.Callback() {
                override fun onStop() {
                    stopSelf()
                }
            }.also { p.registerCallback(it, Handler(Looper.getMainLooper())) }
        capturing = true
        status("recording")
        thread(name = "screen-share", isDaemon = true) { capture(p) }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            thread(name = "screen-share-audio", isDaemon = true) { captureAudio(p) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        release()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen sharing", NotificationManager.IMPORTANCE_LOW))
        val stop =
            PendingIntent.getService(
                this,
                0,
                Intent(this, ScreenShareService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return Notification
            .Builder(this, CHANNEL)
            .setContentTitle("Sharing your screen with a guest app")
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        internal const val TAG = "screen-share"
        private const val CHANNEL = "screen-share"
        private const val NOTIFICATION_ID = 7
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.bellatrixos.linux.STOP_SCREEN_SHARE"

        /** The running service, for stopping it when the guest ends the share. */
        @Volatile
        var instance: ScreenShareService? = null
    }
}
