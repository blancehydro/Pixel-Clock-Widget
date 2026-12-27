package com.pixeldeck.clockwidget

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

data class BluetoothBatteryInfo(
    val name: String,
    val batteryPercent: Int
)

object BluetoothBatteryHelper {

    const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    private val liveLevels = ConcurrentHashMap<String, Int>()

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun onBatteryBroadcast(intent: Intent) {
        @Suppress("DEPRECATION")
        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } ?: return

        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
        if (level in 0..100) {
            liveLevels[device.address] = level
        } else {
            liveLevels.remove(device.address)
        }
    }

    @SuppressLint("MissingPermission")
    fun getConnectedDeviceBattery(context: Context): BluetoothBatteryInfo? {
        if (!hasPermission(context)) return null
        val bm = context.getSystemService(BluetoothManager::class.java) ?: return null
        val adapter = bm.adapter ?: return null
        if (!adapter.isEnabled) return null

        val bonded = try {
            adapter.bondedDevices
        } catch (_: Exception) {
            null
        } ?: return null

        for (device in bonded) {
            if (!isDeviceConnected(device)) continue
            val level = readBatteryLevel(device)
            if (level in 0..100) {
                val name = try {
                    device.name
                } catch (_: Exception) {
                    null
                }?.takeIf { it.isNotBlank() } ?: "Bluetooth"
                return BluetoothBatteryInfo(name = name, batteryPercent = level)
            }
        }
        return null
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        return try {
            val m = device.javaClass.getMethod("isConnected")
            (m.invoke(device) as? Boolean) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun readBatteryLevel(device: BluetoothDevice): Int {
        liveLevels[device.address]?.let { if (it in 0..100) return it }
        return try {
            val m = device.javaClass.getMethod("getBatteryLevel")
            (m.invoke(device) as? Int) ?: -1
        } catch (_: Exception) {
            -1
        }
    }
}
