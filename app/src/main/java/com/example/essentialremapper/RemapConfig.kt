package com.example.essentialremapper

import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StockEssentialStatus(
    val installedCount: Int,
    val enabledCount: Int
) {
    val isStockActive: Boolean get() = enabledCount > 0
}

private val STOCK_ESSENTIAL_PACKAGES = listOf(
    "com.nothing.ntessentialspace",
    "com.nothing.ntessentialrecorder",
    "com.nothing.essentialapps",
    "com.nothing.essentialintelligence"
)

fun inspectStockEssentialStatus(context: Context): StockEssentialStatus {
    val pm = context.packageManager
    var installed = 0
    var enabled = 0
    for (pkg in STOCK_ESSENTIAL_PACKAGES) {
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
        installed++
        if (info.enabled) enabled++
    }
    return StockEssentialStatus(installedCount = installed, enabledCount = enabled)
}

enum class KeyGesture(val label: String, val dotTitle: String) {
    SINGLE("Single Press", "SINGLE"),
    DOUBLE("Double Press", "DOUBLE"),
    LONG("Long Press", "LONG")
}

enum class KeyAction(val label: String) {
    NONE("DO NOTHING"),
    OPEN_CAMERA("OPEN CAMERA"),
    TOGGLE_FLASHLIGHT("TOGGLE FLASHLIGHT"),
    TOGGLE_RINGER("TOGGLE RINGER (RING / VIBRATE)"),
    TAKE_SCREENSHOT("TAKE SCREENSHOT"),
    NOTIFICATION_SHADE("NOTIFICATION SHADE"),
    QUICK_SETTINGS("QUICK SETTINGS"),
    TOGGLE_AUTO_ROTATE("TOGGLE AUTO-ROTATE"),
    QUICK_VOICE_NOTE("QUICK VOICE NOTE"),
    OPEN_UPI_SCANNER("UPI / QR SCANNER"),
    MEDIA_PLAY_PAUSE("MEDIA PLAY / PAUSE"),
    MEDIA_NEXT("MEDIA NEXT TRACK"),
    SPLIT_SCREEN("TOGGLE SPLIT SCREEN"),
    LAUNCH_APP("LAUNCH APP");

    companion object {
        fun fromStored(raw: String?, fallback: KeyAction = NONE): KeyAction {
            if (raw.isNullOrBlank()) return fallback
            entries.firstOrNull { it.name == raw }?.let { return it }
            return when (raw.uppercase()) {
                "CAMERA" -> OPEN_CAMERA
                "FLASHLIGHT", "TORCH" -> TOGGLE_FLASHLIGHT
                "RINGER", "MUTE", "VIBRATE" -> TOGGLE_RINGER
                "SCREENSHOT" -> TAKE_SCREENSHOT
                "NOTIFICATIONS" -> NOTIFICATION_SHADE
                "APP" -> LAUNCH_APP
                else -> fallback
            }
        }
    }
}

object KeyDetectionBridge {
    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    private val _lastDetectedScanCode = MutableStateFlow<Int?>(null)
    val lastDetectedScanCode: StateFlow<Int?> = _lastDetectedScanCode.asStateFlow()

    fun startCapture() {
        _isCapturing.value = true
    }

    fun stopCapture() {
        _isCapturing.value = false
    }

    fun reportDetected(scanCode: Int) {
        _lastDetectedScanCode.value = scanCode
        _isCapturing.value = false
    }
}

class RemapPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("essential_remapper_prefs", Context.MODE_PRIVATE)

    var hasSeenOnboarding: Boolean
        get() = prefs.getBoolean("has_seen_onboarding", false)
        set(value) = prefs.edit().putBoolean("has_seen_onboarding", value).apply()

    var themeMode: NothingThemeMode
        get() {
            val saved = prefs.getString("theme_mode", null)
            return NothingThemeMode.entries.firstOrNull { it.name == saved }
                ?: NothingThemeMode.BLACK_YELLOW
        }
        set(value) {
            prefs.edit().putString("theme_mode", value.name).apply()
        }

    var targetScanCode: Int
        get() = prefs.getInt("target_scan_code", 250)
        set(value) = prefs.edit().putInt("target_scan_code", value).apply()

    // Opt-in: disabled by default until user activates via Launchpad
    var cameraShutterEnabled: Boolean
        get() = prefs.getBoolean("camera_shutter_enabled", false)
        set(value) = prefs.edit().putBoolean("camera_shutter_enabled", value).apply()

    var lockScreenDoubleOnly: Boolean
        get() = prefs.getBoolean("lock_screen_double_only", true)
        set(value) = prefs.edit().putBoolean("lock_screen_double_only", value).apply()

    var lockDoubleAction: KeyAction
        get() = KeyAction.fromStored(prefs.getString("lock_double_action", null), KeyAction.OPEN_CAMERA)
        set(value) = prefs.edit().putString("lock_double_action", value.name).apply()

    var lockLongAction: KeyAction
        get() = KeyAction.fromStored(prefs.getString("lock_long_action", null), KeyAction.TOGGLE_FLASHLIGHT)
        set(value) = prefs.edit().putString("lock_long_action", value.name).apply()

    var pocketGuardEnabled: Boolean
        get() = prefs.getBoolean("pocket_guard_enabled", true)
        set(value) = prefs.edit().putBoolean("pocket_guard_enabled", value).apply()

    var mediaModeEnabled: Boolean
        get() = prefs.getBoolean("media_mode_enabled", true)
        set(value) = prefs.edit().putBoolean("media_mode_enabled", value).apply()

    var doublePressWindowMs: Int
        get() = prefs.getInt("double_press_window_ms", 300).coerceIn(150, 500)
        set(value) = prefs.edit().putInt("double_press_window_ms", value.coerceIn(150, 500)).apply()

    var longPressTimeoutMs: Int
        get() = prefs.getInt("long_press_timeout_ms", 500).coerceIn(300, 850)
        set(value) = prefs.edit().putInt("long_press_timeout_ms", value.coerceIn(300, 850)).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean("haptics_enabled", true)
        set(value) = prefs.edit().putBoolean("haptics_enabled", value).apply()

    var upiScannerPackage: String?
        get() = prefs.getString("upi_scanner_pkg", null)
        set(value) = prefs.edit().putString("upi_scanner_pkg", value).apply()

    fun getAction(gesture: KeyGesture): KeyAction {
        val defaultAction = when (gesture) {
            KeyGesture.SINGLE -> KeyAction.TOGGLE_RINGER
            KeyGesture.DOUBLE -> KeyAction.OPEN_CAMERA
            KeyGesture.LONG -> KeyAction.TAKE_SCREENSHOT
        }
        return KeyAction.fromStored(prefs.getString("action_${gesture.name}", null), defaultAction)
    }

    fun setAction(gesture: KeyGesture, action: KeyAction) {
        prefs.edit().putString("action_${gesture.name}", action.name).apply()
    }

    fun getAppPackage(gesture: KeyGesture): String? {
        return prefs.getString("pkg_${gesture.name}", null)
    }

    fun setAppPackage(gesture: KeyGesture, packageName: String?) {
        prefs.edit().putString("pkg_${gesture.name}", packageName).apply()
    }
}

fun detectDeviceLabel(context: Context): String {
    val model = Build.MODEL.orEmpty().trim()
    val brand = Build.BRAND.orEmpty().trim()
    val manufacturer = Build.MANUFACTURER.orEmpty().trim()

    val nothingCodes = mapOf(
        "A063" to "NOTHING PHONE (1)",
        "A065" to "NOTHING PHONE (2)",
        "AIN065" to "NOTHING PHONE (2)",
        "A142" to "NOTHING PHONE (2A)",
        "A142P" to "NOTHING PHONE (2A) PLUS",
        "A024" to "NOTHING PHONE (3)",
        "A059" to "NOTHING PHONE (3A)",
        "A059P" to "NOTHING PHONE (3A) PRO",
        "A001T" to "NOTHING PHONE (3A) LITE",
        "A069" to "NOTHING PHONE (4A)",
        "A069P" to "NOTHING PHONE (4A) PRO",
        "A009P" to "NOTHING PHONE (4B)",
        "A015" to "CMF PHONE 1",
        "A001" to "CMF PHONE 2 PRO"
    )
    nothingCodes[model.uppercase()]?.let { return it }

    val marketProps = listOf(
        "ro.product.marketname",
        "ro.product.odm.marketname",
        "ro.config.marketing_name",
        "ro.product.vendor.marketname"
    )
    for (prop in marketProps) {
        val value = runCatching {
            val sysProps = Class.forName("android.os.SystemProperties")
            val get = sysProps.getMethod("get", String::class.java)
            (get.invoke(null, prop) as? String)?.trim()
        }.getOrNull()
        if (!value.isNullOrBlank()) {
            return value.uppercase()
        }
    }

    val deviceName = runCatching {
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.trim()
    }.getOrNull()
    if (!deviceName.isNullOrBlank() && !deviceName.equals(model, ignoreCase = true)) {
        return deviceName.uppercase()
    }

    val prefix = if (brand.isNotBlank()) brand else manufacturer
    val combined = if (model.startsWith(prefix, ignoreCase = true)) model else "$prefix $model"
    return combined.trim().ifBlank { "ANDROID DEVICE" }.uppercase()
}

enum class NothingThemeMode(val shortLabel: String) {
    BLACK_BLACK("BLK"),
    BLACK_RED("RED"),
    BLACK_YELLOW("YLW"),
    BLACK_GRAY("GRY")
}
