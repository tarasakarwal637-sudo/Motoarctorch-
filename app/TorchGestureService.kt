package com.example.motoarctorch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class TorchGestureService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var cameraManager: CameraManager
    private var cameraId: String? = null

    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null

    private var isTorchOn = false
    private var latestX = 0f
    private var latestRotGamma = 0f
    private var latestRotBeta = 0f

    private val arcLateralThreshold = 16f
    private val arcRotationThreshold = 2.2f
    private val swingWindowMs = 1300L
    private val requiredArcSwings = 3
    private val cooldownMs = 1800L

    private var lastDirection = 0
    private var lastHalfSwingTime = 0L
    private var swingCount = 0
    private var lastToggleTime = 0L

    companion object {
        const val ACTION_TOGGLE_MANUAL = "com.example.motoarctorch.ACTION_TOGGLE_MANUAL"
        const val ACTION_STOP_SERVICE = "com.example.motoarctorch.ACTION_STOP_SERVICE"
        const val EXTRA_TORCH_STATE = "extra_torch_state"
        const val BROADCAST_STATE = "com.example.motoarctorch.BROADCAST_STATE"
        private const val CHANNEL_ID = "moto_arc_torch_channel"
        private const val NOTIF_ID = 101
    }

    override fun onCreate() {
        super.onCreate()
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cameraId = findFlashCameraId()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_MANUAL -> setTorch(!isTorchOn)
            ACTION_STOP_SERVICE -> {
                setTorch(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                latestX = event.values[0]
                evaluateArcSwing(event.timestamp / 1_000_000L)
            }
            Sensor.TYPE_GYROSCOPE -> {
                latestRotBeta = event.values[1]
                latestRotGamma = event.values[2]
            }
        }
    }

    private fun evaluateArcSwing(nowMs: Long) {
        if (nowMs - lastToggleTime < cooldownMs) return

        val hasStrongRotation =
            abs(latestRotGamma) >= arcRotationThreshold || abs(latestRotBeta) >= arcRotationThreshold

        val direction = when {
            latestX > arcLateralThreshold && hasStrongRotation -> 1
            latestX < -arcLateralThreshold && hasStrongRotation -> -1
            else -> 0
        }

        if (direction != 0 && direction != lastDirection) {
            if (lastHalfSwingTime == 0L || nowMs - lastHalfSwingTime <= swingWindowMs) {
                swingCount++
                lastHalfSwingTime = nowMs
                lastDirection = direction

                if (swingCount >= requiredArcSwings) {
                    swingCount = 0
                    lastDirection = 0
                    lastHalfSwingTime = 0L
                    lastToggleTime = nowMs
                    setTorch(!isTorchOn)
                }
            } else {
                swingCount = 1
                lastHalfSwingTime = nowMs
                lastDirection = direction
            }
        }
    }

    private fun setTorch(enable: Boolean) {
        val id = cameraId ?: return
        try {
            cameraManager.setTorchMode(id, enable)
            isTorchOn = enable
            updateNotification()
            sendStateBroadcast()
        } catch (_: Exception) {
        }
    }

    private fun findFlashCameraId(): String? {
        return try {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                facing == CameraCharacteristics.LENS_FACING_BACK && hasFlash
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sendStateBroadcast() {
        val intent = Intent(BROADCAST_STATE).apply {
            putExtra(EXTRA_TORCH_STATE, isTorchOn)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Moto Arc Torch Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Moto Arc Torch")
            .setContentText(if (isTorchOn) "Torch is ON" else "Gesture listening active")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, buildNotification())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
