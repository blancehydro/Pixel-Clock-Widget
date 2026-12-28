package com.pixeldeck.clockwidget

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class EarbudDetailBattery(
    val leftPercent: Int? = null,
    val leftCharging: Boolean = false,
    val rightPercent: Int? = null,
    val rightCharging: Boolean = false,
    val casePercent: Int? = null,
    val caseCharging: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun hasAnyComponent(): Boolean =
        leftPercent != null || rightPercent != null || casePercent != null

    fun summaryLine(): String {
        val parts = mutableListOf<String>()
        leftPercent?.let { parts.add("G $it%${if (leftCharging) "⚡" else ""}") }
        rightPercent?.let { parts.add("D $it%${if (rightCharging) "⚡" else ""}") }
        casePercent?.let { parts.add("Boîtier $it%${if (caseCharging) "⚡" else ""}") }
        return parts.joinToString("  ·  ")
    }
}

data class BluetoothBatteryInfo(
    val name: String,
    val batteryPercent: Int,
    val details: EarbudDetailBattery? = null
)

object BluetoothBatteryHelper {

    const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    // Google Fast Pair 16-bit Service UUID (0xFE2C)
    private val FAST_PAIR_UUID = ParcelUuid.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")

    // Hidden AOSP BluetoothDevice metadata keys (accessible on some ROMs)
    private const val META_LEFT_BATTERY = 10
    private const val META_RIGHT_BATTERY = 11
    private const val META_CASE_BATTERY = 12
    private const val META_LEFT_CHARGING = 13
    private const val META_RIGHT_CHARGING = 14
    private const val META_CASE_CHARGING = 15

    private const val DETAIL_TTL_MS = 15 * 60_000L

    private val liveLevels = ConcurrentHashMap<String, Int>()
    private val liveDetails = ConcurrentHashMap<String, EarbudDetailBattery>()

    @Volatile
    private var latestFastPairDetail: EarbudDetailBattery? = null

    private val isScanning = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun hasConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasPermission(context: Context): Boolean = hasConnectPermission(context)

    fun onBatteryBroadcast(intent: Intent) {
        val device = extractDevice(intent) ?: return
        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
        if (level in 0..100) {
            liveLevels[device.address] = level
        } else {
            liveLevels.remove(device.address)
        }
    }

    fun onDeviceDisconnected(intent: Intent) {
        val device = extractDevice(intent) ?: return
        liveLevels.remove(device.address)
        liveDetails.remove(device.address)
        latestFastPairDetail = null
    }

    /**
     * Parses HFP vendor-specific AT events (+XEVENT / +XIAOMI / +IPHONEACCEV) if broadcast by earbuds.
     */
    fun onVendorHeadsetEvent(intent: Intent): Boolean {
        val device = extractDevice(intent) ?: return false
        val cmd = intent.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD)
            ?.uppercase() ?: return false
        @Suppress("DEPRECATION")
        val args = intent.extras?.get(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS) as? Array<*>
            ?: return false

        val nums = args.mapNotNull { it?.toString()?.trim()?.toIntOrNull() }
        if (cmd.contains("XEVENT") || cmd.contains("XIAOMI") || cmd.contains("BATT")) {
            // Common OEM format: [eventType, left, right, case] or [left, right, case]
            val candidate = when {
                nums.size >= 4 && nums[1] in 0..100 && nums[2] in 0..100 -> Triple(nums[1], nums[2], nums[3])
                nums.size >= 3 && nums[0] in 0..100 && nums[1] in 0..100 -> Triple(nums[0], nums[1], nums[2])
                else -> null
            }
            if (candidate != null) {
                val (l, r, c) = candidate
                val detail = EarbudDetailBattery(
                    leftPercent = l.takeIf { it in 1..100 },
                    rightPercent = r.takeIf { it in 1..100 },
                    casePercent = c.takeIf { it in 1..100 }
                )
                if (detail.hasAnyComponent()) {
                    liveDetails[device.address] = detail
                    return true
                }
            }
        }
        return false
    }

    /**
     * Runs a short, low-power BLE scan (default 6s) listening strictly for Google Fast Pair
     * Service Data (0xFE2C) battery frames carrying Left / Right / Case percentages.
     */
    @SuppressLint("MissingPermission")
    fun triggerFastPairBatteryScan(
        context: Context,
        durationMs: Long = 6500L,
        onFinished: ((EarbudDetailBattery?) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        if (!hasScanPermission(appCtx) || !hasConnectPermission(appCtx)) {
            onFinished?.invoke(null)
            return
        }
        val bm = appCtx.getSystemService(BluetoothManager::class.java) ?: run {
            onFinished?.invoke(null)
            return
        }
        val adapter = bm.adapter ?: run {
            onFinished?.invoke(null)
            return
        }
        if (!adapter.isEnabled) {
            onFinished?.invoke(null)
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            onFinished?.invoke(null)
            return
        }
        if (!isScanning.compareAndSet(false, true)) {
            onFinished?.invoke(latestFastPairDetail)
            return
        }

        var found: EarbudDetailBattery? = null
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val fpBytes = record.getServiceData(FAST_PAIR_UUID) ?: return
                val parsed = parseFastPairBattery(fpBytes) ?: return
                found = parsed
                latestFastPairDetail = parsed
                result.device?.address?.let { liveDetails[it] = parsed }
                BatteryWidgetProvider.updateAllWidgets(appCtx)
                PixelClockWidgetProvider.updateAllWidgets(appCtx)
            }
        }

        val filters = listOf(
            ScanFilter.Builder().setServiceData(FAST_PAIR_UUID, ByteArray(0)).build()
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(filters, settings, callback)
        } catch (_: Exception) {
            isScanning.set(false)
            onFinished?.invoke(null)
            return
        }

        mainHandler.postDelayed({
            try {
                scanner.stopScan(callback)
            } catch (_: Exception) {
            } finally {
                isScanning.set(false)
            }
            onFinished?.invoke(found ?: latestFastPairDetail)
        }, durationMs)
    }

    /**
     * Parses official Google Fast Pair 0xFE2C non-discoverable advertisement TLV battery bytes:
     *   byte 0: flags (0x00)
     *   bytes 1..n: TLV blocks where high nibble = length, low nibble = type
     *   type 0x03 (show UI) or 0x04 (hide UI) with length >= 3 -> [left, right, case]
     *   each battery byte: bit 7 = charging, bits 6..0 = percent (0..100, 127 = unknown)
     */
    internal fun parseFastPairBattery(data: ByteArray): EarbudDetailBattery? {
        if (data.size < 5) return null
        // Discoverable 3-byte model ID ads do not contain flags=0x00 + TLVs
        if ((data[0].toInt() and 0xFF) != 0x00) return null

        var idx = 1
        while (idx < data.size) {
            val header = data[idx].toInt() and 0xFF
            val len = (header ushr 4) and 0x0F
            val type = header and 0x0F
            val start = idx + 1
            val end = start + len
            if (end > data.size) break

            if ((type == 0x03 || type == 0x04) && len >= 3) {
                val (lp, lc) = decodeFastPairByte(data[start])
                val (rp, rc) = decodeFastPairByte(data[start + 1])
                val (cp, cc) = decodeFastPairByte(data[start + 2])
                val detail = EarbudDetailBattery(
                    leftPercent = lp,
                    leftCharging = lc,
                    rightPercent = rp,
                    rightCharging = rc,
                    casePercent = cp,
                    caseCharging = cc
                )
                if (detail.hasAnyComponent()) return detail
            }
            idx = end
        }
        return null
    }

    private fun decodeFastPairByte(raw: Byte): Pair<Int?, Boolean> {
        val u = raw.toInt() and 0xFF
        val charging = (u and 0x80) != 0
        val value = u and 0x7F
        val pct = if (value in 0..100) value else null
        return pct to charging
    }

    @SuppressLint("MissingPermission")
    fun getConnectedDeviceBattery(context: Context): BluetoothBatteryInfo? {
        if (!hasConnectPermission(context)) return null
        val bm = context.getSystemService(BluetoothManager::class.java) ?: return null
        val adapter = bm.adapter ?: return null
        if (!adapter.isEnabled) return null

        val bonded = try {
            adapter.bondedDevices
        } catch (_: Exception) {
            null
        } ?: return null

        val now = System.currentTimeMillis()
        for (device in bonded) {
            if (!isDeviceConnected(device)) continue
            val level = readBatteryLevel(device)

            val metaDetail = readMetadataDetails(device)
            val cachedDetail = liveDetails[device.address]?.takeIf { now - it.updatedAtMs < DETAIL_TTL_MS }
            val fpDetail = latestFastPairDetail?.takeIf { now - it.updatedAtMs < DETAIL_TTL_MS }
            val bestDetail = metaDetail ?: cachedDetail ?: fpDetail

            val effectivePercent = when {
                level in 0..100 -> level
                bestDetail != null -> listOfNotNull(bestDetail.leftPercent, bestDetail.rightPercent).minOrNull()
                    ?: bestDetail.casePercent ?: -1
                else -> -1
            }

            if (effectivePercent in 0..100) {
                val name = try {
                    device.name
                } catch (_: Exception) {
                    null
                }?.takeIf { it.isNotBlank() } ?: "Bluetooth"
                return BluetoothBatteryInfo(
                    name = name,
                    batteryPercent = effectivePercent,
                    details = bestDetail
                )
            }
        }
        return null
    }

    private fun readMetadataDetails(device: BluetoothDevice): EarbudDetailBattery? {
        return try {
            val m = device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
            fun readInt(key: Int): Int? {
                val bytes = m.invoke(device, key) as? ByteArray ?: return null
                return String(bytes, Charsets.UTF_8).trim().toIntOrNull()?.takeIf { it in 0..100 }
            }
            fun readBool(key: Int): Boolean {
                val bytes = m.invoke(device, key) as? ByteArray ?: return false
                return String(bytes, Charsets.UTF_8).trim().equals("true", ignoreCase = true)
            }
            val detail = EarbudDetailBattery(
                leftPercent = readInt(META_LEFT_BATTERY),
                leftCharging = readBool(META_LEFT_CHARGING),
                rightPercent = readInt(META_RIGHT_BATTERY),
                rightCharging = readBool(META_RIGHT_CHARGING),
                casePercent = readInt(META_CASE_BATTERY),
                caseCharging = readBool(META_CASE_CHARGING)
            )
            detail.takeIf { it.hasAnyComponent() }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractDevice(intent: Intent): BluetoothDevice? {
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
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
