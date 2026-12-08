package com.togetha.map

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.IBinder
import android.os.SystemClock

internal class LiveLocationService : Service(), LocationListener {
    private lateinit var locations: LocationManager
    private val uploader = LocationUploader()
    private var token: String? = null

    override fun onCreate() {
        super.onCreate()
        locations = getSystemService(LocationManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == stopAction) {
            stop(this)
            return START_NOT_STICKY
        }
        val session = TokenStore(this).load()
        if (!enabled(this) || session == null || !fineLocationAllowed()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (token == session) return START_STICKY
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER)
            .filter { it in locations.allProviders }
        return try {
            startForeground(1, notification())
            locations.removeUpdates(this)
            uploader.reset()
            token = session
            val request = LocationRequest.Builder(5_000)
                .setMinUpdateIntervalMillis(5_000)
                .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                .build()
            providers.forEach { locations.requestLocationUpdates(it, request, mainExecutor, this) }
            START_STICKY
        } catch (_: SecurityException) {
            stopSelf()
            START_NOT_STICKY
        } catch (_: IllegalArgumentException) {
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onLocationChanged(location: Location) {
        val session = token ?: return
        if (!enabled(this) || !fineLocationAllowed()) {
            stopSelf()
            return
        }
        if (!location.hasAccuracy() || SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos > 30_000_000_000L) return
        uploader.submit(
            ExactLocation(location.latitude, location.longitude, location.accuracy.toDouble()),
            send = { body, done ->
                MapHttp.request("PUT", "/location", session, body) { result ->
                    mainExecutor.execute { done(result) }
                }
            },
            unauthorized = {
                TokenStore(this).save(null)
                stop(this)
            },
        )
    }

    override fun onDestroy() {
        token = null
        uploader.reset()
        locations.removeUpdates(this)
        super.onDestroy()
    }

    private fun fineLocationAllowed() = checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, "Геопозиция", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, LiveLocationService::class.java).setAction(stopAction), flags)
        return Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Геопозиция обновляется")
            .setContentText("Togetha Map отправляет вашу позицию в фоне")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Остановить", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val channel = "location"
        private const val stopAction = "com.togetha.map.STOP_LOCATION"
        private fun preferences(context: Context) = context.getSharedPreferences("togetha-location", Context.MODE_PRIVATE)

        fun enabled(context: Context) = preferences(context).getBoolean(BuildConfig.API_URL, false)

        fun start(context: Context) {
            val wasEnabled = enabled(context)
            preferences(context).edit().putBoolean(BuildConfig.API_URL, true).apply()
            try {
                context.startForegroundService(Intent(context, LiveLocationService::class.java))
            } catch (error: RuntimeException) {
                preferences(context).edit().putBoolean(BuildConfig.API_URL, wasEnabled).apply()
                throw error
            }
        }

        fun stop(context: Context) {
            if (enabled(context)) {
                TokenStore(context).load()?.let { session ->
                    MapHttp.request("POST", "/location/stop", session, null) {}
                }
            }
            preferences(context).edit().putBoolean(BuildConfig.API_URL, false).apply()
            context.stopService(Intent(context, LiveLocationService::class.java))
        }
    }
}
