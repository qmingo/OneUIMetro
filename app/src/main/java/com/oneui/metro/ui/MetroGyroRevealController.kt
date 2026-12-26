package com.oneui.metro.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs

/**
 * 磁贴微重力 3D 光泽与轻倾斜控制器：
 * - 仅在桌面亮屏前台且开启开关时注册低频加速度传感器（SENSOR_DELAY_UI）
 * - 离开桌面或息屏立即反注册，0 后台耗电
 * - 手机平放静止时通过死区阈值过滤，不触发任何重绘（不影响 LTPO 降频）
 */
class MetroGyroRevealController(
    context: Context,
    private val onTiltUpdated: (nx: Float, ny: Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor: Sensor? = runCatching {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }.getOrNull()

    private var enabled = false
    private var active = false
    private var registered = false

    private var smoothX = 0f
    private var smoothY = 0f
    private var lastEmittedX = 0f
    private var lastEmittedY = 0f
    private var lastEmitTimeMs = 0L

    fun setEnabled(isEnabled: Boolean) {
        if (enabled == isEnabled) return
        enabled = isEnabled
        updateSensorState()
        if (!isEnabled) {
            resetTilt()
        }
    }

    fun setActive(isActive: Boolean) {
        if (active == isActive) return
        active = isActive
        updateSensorState()
        if (!isActive) {
            resetTilt()
        }
    }

    private fun resetTilt() {
        smoothX = 0f
        smoothY = 0f
        if (lastEmittedX != 0f || lastEmittedY != 0f) {
            lastEmittedX = 0f
            lastEmittedY = 0f
            onTiltUpdated(0f, 0f)
        }
    }

    private fun updateSensorState() {
        val shouldRun = enabled && active && accelSensor != null
        if (shouldRun && !registered) {
            runCatching {
                sensorManager?.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
                registered = true
            }
        } else if (!shouldRun && registered) {
            runCatching { sensorManager?.unregisterListener(this) }
            registered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!enabled || !active || event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val rawX = (event.values.getOrNull(0) ?: 0f) / 6.5f
        val rawY = ((event.values.getOrNull(1) ?: 0f) - 4.5f) / 6.5f
        val targetX = (-rawX).coerceIn(-1f, 1f)
        val targetY = rawY.coerceIn(-1f, 1f)

        // 低通滤波防抖
        smoothX += (targetX - smoothX) * 0.16f
        smoothY += (targetY - smoothY) * 0.16f

        // 限频（最高 ~20fps）+ 静止死区阈值过滤：手机平放或轻微手抖时 0 重绘，不影响三星 LTPO 降频省电
        val now = System.currentTimeMillis()
        if (now - lastEmitTimeMs < 50L) return
        if (abs(smoothX - lastEmittedX) < 0.06f && abs(smoothY - lastEmittedY) < 0.06f) return
        lastEmitTimeMs = now
        lastEmittedX = smoothX
        lastEmittedY = smoothY
        onTiltUpdated(smoothX, smoothY)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
