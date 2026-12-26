package com.example.essentialremapper

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NothingThemeMode(val shortLabel: String, val fullLabel: String) {
    BLACK_BLACK("BLK", "Black / Black"),
    BLACK_RED("RED", "Black / Red"),
    BLACK_YELLOW("YLW", "Black / Yellow"),
    BLACK_GREY("GRY", "Black / Grey")
}

enum class KeyGesture(val prefKey: String, val label: String, val dotTitle: String) {
    SINGLE_PRESS("gesture_single", "Single Press", "SINGLE"),
    DOUBLE_PRESS("gesture_double", "Double Press", "DOUBLE"),
    LONG_PRESS("gesture_long", "Long Press", "LONG")
}

enum class KeyAction(val label: String) {
    NONE("DO NOTHING"),
    TOGGLE_FLASHLIGHT("TOGGLE FLASHLIGHT"),
    OPEN_CAMERA("OPEN CAMERA"),
    TOGGLE_RINGER("CYCLE RINGER MODE"),
    MEDIA_PLAY_PAUSE("PLAY / PAUSE MEDIA"),
    TAKE_SCREENSHOT("TAKE SCREENSHOT"),
    LAUNCH_APP("LAUNCH APP")
}

object KeyDetectionBridge {
    private val _isCapturing = MutableStateFlow(false)
    val isCapturing = _isCapturing.asStateFlow()

    private val _lastDetectedScanCode = MutableStateFlow<Int?>(null)
    val lastDetectedScanCode = _lastDetectedScanCode.asStateFlow()

    fun startCapture() {
        _lastDetectedScanCode.value = null
        _isCapturing.value = true
    }

    fun stopCapture() {
        _isCapturing.value = false
    }

    fun onScanCodeCaptured(scanCode: Int) {
        _lastDetectedScanCode.value = scanCode
        _isCapturing.value = false
    }
}

class RemapPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("essential_remap_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_SCAN_CODE = "target_scan_code"
        private const val KEY_THEME_MODE = "nothing_theme_mode"
        const val DEFAULT_SCAN_CODE = 250
    }

    var targetScanCode: Int
        get() = prefs.getInt(KEY_SCAN_CODE, DEFAULT_SCAN_CODE)
        set(value) = prefs.edit().putInt(KEY_SCAN_CODE, value).apply()

    var themeMode: NothingThemeMode
        get() {
            val saved = prefs.getString(KEY_THEME_MODE, NothingThemeMode.BLACK_RED.name)
            return runCatching { NothingThemeMode.valueOf(saved ?: NothingThemeMode.BLACK_RED.name) }
                .getOrDefault(NothingThemeMode.BLACK_RED)
        }
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    fun getAction(gesture: KeyGesture): KeyAction {
        val saved = prefs.getString(gesture.prefKey, KeyAction.NONE.name)
        return runCatching { KeyAction.valueOf(saved ?: KeyAction.NONE.name) }
            .getOrDefault(KeyAction.NONE)
    }

    fun setAction(gesture: KeyGesture, action: KeyAction) {
        prefs.edit().putString(gesture.prefKey, action.name).apply()
    }

    fun getAppPackage(gesture: KeyGesture): String? {
        return prefs.getString("${gesture.prefKey}_pkg", null)
    }

    fun setAppPackage(gesture: KeyGesture, packageName: String?) {
        prefs.edit().putString("${gesture.prefKey}_pkg", packageName).apply()
    }
}
