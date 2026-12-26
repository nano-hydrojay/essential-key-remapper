package com.example.essentialremapper

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EssentialKeyService : AccessibilityService() {

    private lateinit var prefs: RemapPrefs
    private val handler = Handler(Looper.getMainLooper())

    private var currentForegroundPackage: String? = null
    private var isKeyDown = false
    private var longPressTriggered = false
    private var consumedByShutter = false
    private var clickCount = 0

    // Torch tracking
    private var cameraManager: CameraManager? = null
    private var backCameraId: String? = null
    private var isTorchOn = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == backCameraId) {
                isTorchOn = enabled
            }
        }
    }

    // On-demand Pocket Guard (samples proximity only during locked key presses -> zero idle drain)
    private var sensorManager: SensorManager? = null
    private var proximitySensor: Sensor? = null
    @Volatile private var proximityNear = false
    private var proximityListening = false
    private val proximityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val maxRange = proximitySensor?.maximumRange ?: 5f
            val dist = event.values.firstOrNull() ?: maxRange
            proximityNear = dist < maxRange && dist < 3f
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    private val stopProximityRunnable = Runnable { disarmProximitySample() }

    // Offline Quick Voice Note recorder (only used if user explicitly grants RECORD_AUDIO)
    private var mediaRecorder: MediaRecorder? = null
    private var activeVoiceUri: Uri? = null
    private var activeVoicePfd: ParcelFileDescriptor? = null
    private var isRecordingVoiceNote = false

    private val longPressRunnable = Runnable {
        if (!isKeyDown) return@Runnable
        longPressTriggered = true
        clickCount = 0
        handler.removeCallbacks(singleClickRunnable)

        val locked = isScreenLockedOrOff()
        if (locked && prefs.lockScreenDoubleOnly) {
            disarmProximitySample()
            return@Runnable
        }
        if (locked && isBlockedByPocketGuard()) {
            disarmProximitySample()
            return@Runnable
        }
        disarmProximitySample()

        val action = if (locked) prefs.lockLongAction else prefs.getAction(KeyGesture.LONG)
        executeAction(action, KeyGesture.LONG, fromLockScreen = locked)
    }

    private val singleClickRunnable = Runnable {
        val count = clickCount
        clickCount = 0
        if (count != 1) return@Runnable

        val locked = isScreenLockedOrOff()
        if (locked && prefs.lockScreenDoubleOnly) {
            disarmProximitySample()
            return@Runnable
        }
        if (locked && isBlockedByPocketGuard()) {
            disarmProximitySample()
            return@Runnable
        }
        disarmProximitySample()

        if (!locked && prefs.mediaModeEnabled && isMediaContextActive()) {
            executeAction(KeyAction.MEDIA_PLAY_PAUSE, KeyGesture.SINGLE, fromLockScreen = false)
        } else {
            executeAction(prefs.getAction(KeyGesture.SINGLE), KeyGesture.SINGLE, fromLockScreen = locked)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = RemapPrefs(this)

        cameraManager = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        backCameraId = runCatching {
            cameraManager?.cameraIdList?.firstOrNull { id ->
                val chars = cameraManager?.getCameraCharacteristics(id)
                val hasFlash = chars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars?.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cameraManager?.cameraIdList?.firstOrNull { id ->
                cameraManager?.getCameraCharacteristics(id)?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
        runCatching { cameraManager?.registerTorchCallback(torchCallback, handler) }

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    }

    // Only records the foreground package name on window switches; never reads event text or screen content.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && pkg != "com.android.systemui") {
                currentForegroundPackage = pkg
            }
        }
    }

    override fun onInterrupt() {
        cancelPendingGestures()
        disarmProximitySample()
    }

    override fun onDestroy() {
        cancelPendingGestures()
        disarmProximitySample()
        if (isRecordingVoiceNote) stopVoiceNote(silent = true)
        runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!::prefs.isInitialized) prefs = RemapPrefs(this)

        // Calibration mode: capture the physical key's scanCode only while user explicitly taps DETECT
        if (KeyDetectionBridge.isCapturing.value) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && event.scanCode > 0) {
                prefs.targetScanCode = event.scanCode
                KeyDetectionBridge.reportDetected(event.scanCode)
                performHaptic(HapticStyle.TICK)
            }
            return true
        }

        // Immediately ignore every other hardware key on the device
        if (event.scanCode != prefs.targetScanCode) {
            return super.onKeyEvent(event)
        }

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) return true

                // Priority 1: Zero-lag iPhone-style Camera Shutter (works even over lock screen)
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (pm.isInteractive && prefs.cameraShutterEnabled && isCameraForeground()) {
                    consumedByShutter = true
                    cancelPendingGestures()
                    triggerCameraShutter()
                    return true
                }

                consumedByShutter = false
                if (isScreenLockedOrOff() && prefs.pocketGuardEnabled) {
                    armProximitySample()
                }

                isKeyDown = true
                longPressTriggered = false
                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, prefs.longPressTimeoutMs.toLong())
                return true
            }

            KeyEvent.ACTION_UP -> {
                if (consumedByShutter) {
                    consumedByShutter = false
                    return true
                }

                isKeyDown = false
                handler.removeCallbacks(longPressRunnable)

                if (longPressTriggered) {
                    longPressTriggered = false
                    return true
                }

                clickCount++
                val locked = isScreenLockedOrOff()

                if (clickCount == 1) {
                    handler.removeCallbacks(singleClickRunnable)
                    handler.postDelayed(singleClickRunnable, prefs.doublePressWindowMs.toLong())
                } else if (clickCount >= 2) {
                    handler.removeCallbacks(singleClickRunnable)
                    clickCount = 0

                    if (locked && isBlockedByPocketGuard()) {
                        disarmProximitySample()
                        return true
                    }
                    disarmProximitySample()

                    if (locked) {
                        executeAction(prefs.lockDoubleAction, KeyGesture.DOUBLE, fromLockScreen = true)
                    } else if (prefs.mediaModeEnabled && isMediaContextActive()) {
                        executeAction(KeyAction.MEDIA_NEXT, KeyGesture.DOUBLE, fromLockScreen = false)
                    } else {
                        executeAction(prefs.getAction(KeyGesture.DOUBLE), KeyGesture.DOUBLE, fromLockScreen = false)
                    }
                }
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    private fun cancelPendingGestures() {
        isKeyDown = false
        longPressTriggered = false
        clickCount = 0
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(singleClickRunnable)
    }

    private fun isScreenLockedOrOff(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return !pm.isInteractive || km.isKeyguardLocked
    }

    private fun armProximitySample() {
        val sm = sensorManager ?: return
        val sensor = proximitySensor ?: return
        handler.removeCallbacks(stopProximityRunnable)
        if (!proximityListening) {
            proximityNear = false
            proximityListening = sm.registerListener(proximityListener, sensor, SensorManager.SENSOR_DELAY_FASTEST)
        }
        handler.postDelayed(stopProximityRunnable, 1500L)
    }

    private fun disarmProximitySample() {
        handler.removeCallbacks(stopProximityRunnable)
        if (proximityListening) {
            runCatching { sensorManager?.unregisterListener(proximityListener) }
            proximityListening = false
        }
    }

    private fun isBlockedByPocketGuard(): Boolean {
        return prefs.pocketGuardEnabled && proximityNear
    }

    private fun isCameraPackage(pkg: String?): Boolean {
        val p = pkg?.lowercase() ?: return false
        return p == "com.nothing.camera" ||
            p == "com.google.android.googlecamera" ||
            p == "com.android.camera" ||
            p == "com.android.camera2" ||
            p == "net.sourceforge.opencamera" ||
            p.contains("camera") ||
            p.contains("gcam") ||
            p.contains("mgc")
    }

    private fun isCameraForeground(): Boolean {
        val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (isCameraPackage(activePkg)) return true
        if (activePkg.isNullOrBlank() || activePkg == "com.android.systemui") {
            if (isCameraPackage(currentForegroundPackage)) return true
        }
        return runCatching {
            windows?.any { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    isCameraPackage(w.root?.packageName?.toString())
            } == true
        }.getOrDefault(false)
    }

    private fun isMediaContextActive(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am?.isMusicActive == true) return true
        val pkg = currentForegroundPackage?.lowercase() ?: return false
        val mediaHints = listOf(
            "spotify", "youtube", "music", "soundcloud", "tidal",
            "podcast", "vlc", "mxtech", "netflix", "primevideo",
            "hotstar", "jiosaavn", "gaana", "wynk", "audible", "plex"
        )
        return mediaHints.any { pkg.contains(it) }
    }

    // --- Zero-Lag Camera Shutter (ONLY invoked when verified camera package is active) ---
    private fun triggerCameraShutter() {
        performHaptic(HapticStyle.SHUTTER)

        val roots = buildList {
            rootInActiveWindow?.takeIf { isCameraPackage(it.packageName?.toString()) }?.let { add(it) }
            runCatching {
                windows?.forEach { w ->
                    if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        w.root?.takeIf { isCameraPackage(it.packageName?.toString()) }?.let { add(it) }
                    }
                }
            }
        }

        for (root in roots) {
            val shutterNode = findShutterNode(root)
            if (shutterNode != null) {
                val clicked = shutterNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return
                val rect = Rect()
                shutterNode.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    dispatchTap(rect.exactCenterX(), rect.exactCenterY())
                    return
                }
            }
        }

        // Coordinate fallback if camera UI hides accessibility nodes
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        if (h >= w) {
            dispatchTap(w * 0.50f, h * 0.845f)
        } else {
            dispatchTap(w * 0.88f, h * 0.50f)
        }
    }

    private fun findShutterNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        val id = node.viewIdResourceName.orEmpty().lowercase()
        val desc = node.contentDescription?.toString().orEmpty().lowercase()
        val text = node.text?.toString().orEmpty().lowercase()
        val combined = "$id $desc $text"

        val includeHints = listOf(
            "shutter", "capture", "take photo", "take picture",
            "take_photo", "photo_button", "btn_shutter", "camera_shutter",
            "capture_button", "shutter_button", "record_button", "start video"
        )
        val excludeHints = listOf(
            "switch", "flip", "front", "rear", "gallery", "thumbnail",
            "timer", "flash", "setting", "hdr", "zoom", "macro",
            "filter", "preset", "lens", "close", "beauty", "motion"
        )

        val looksLikeShutter = includeHints.any { combined.contains(it) } &&
            excludeHints.none { combined.contains(it) }

        if (looksLikeShutter && node.isVisibleToUser) {
            if (node.isClickable) return node
            var p = node.parent
            while (p != null) {
                if (p.isClickable && p.isVisibleToUser) return p
                p = p.parent
            }
            return node
        }

        for (i in 0 until node.childCount) {
            val found = findShutterNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun dispatchTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 45L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    // --- Action Executor ---
    private fun executeAction(action: KeyAction, gesture: KeyGesture, fromLockScreen: Boolean) {
        if (action == KeyAction.NONE) return

        when (action) {
            KeyAction.NONE -> Unit
            KeyAction.OPEN_CAMERA -> {
                performHaptic(HapticStyle.TICK)
                openCamera(fromLockScreen)
            }
            KeyAction.TOGGLE_FLASHLIGHT -> {
                toggleFlashlight()
                performHaptic(HapticStyle.TICK)
            }
            KeyAction.TOGGLE_RINGER -> toggleRinger()
            KeyAction.TAKE_SCREENSHOT -> {
                performHaptic(HapticStyle.TICK)
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
            KeyAction.NOTIFICATION_SHADE -> {
                performHaptic(HapticStyle.TICK)
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            }
            KeyAction.QUICK_SETTINGS -> {
                performHaptic(HapticStyle.TICK)
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            }
            KeyAction.TOGGLE_AUTO_ROTATE -> {
                performHaptic(HapticStyle.TICK)
                toggleAutoRotate()
            }
            KeyAction.QUICK_VOICE_NOTE -> toggleVoiceNote()
            KeyAction.OPEN_UPI_SCANNER -> {
                performHaptic(HapticStyle.TICK)
                openUpiScanner()
            }
            KeyAction.MEDIA_PLAY_PAUSE -> {
                performHaptic(HapticStyle.TICK)
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
            KeyAction.MEDIA_NEXT -> {
                performHaptic(HapticStyle.DOUBLE_TICK)
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            }
            KeyAction.SPLIT_SCREEN -> {
                performHaptic(HapticStyle.TICK)
                performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            }
            KeyAction.LAUNCH_APP -> {
                performHaptic(HapticStyle.TICK)
                val pkg = prefs.getAppPackage(gesture) ?: return
                launchPackage(pkg)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenBriefly() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isInteractive) return
        runCatching {
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "EssentialRemapper:WakeCamera"
            )
            wl.acquire(2000L)
        }
    }

    private fun openCamera(fromLockScreen: Boolean) {
        if (fromLockScreen) wakeScreenBriefly()
        val action = if (fromLockScreen) {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE
        } else {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        }
        val intent = Intent(action).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        val started = runCatching { startActivity(intent) }.isSuccess
        if (!started) {
            val fallback = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(fallback) }
        }
    }

    private fun toggleFlashlight() {
        val cm = cameraManager ?: return
        val id = backCameraId ?: return
        runCatching {
            val next = !isTorchOn
            cm.setTorchMode(id, next)
            isTorchOn = next
        }
    }

    private fun toggleRinger() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            performHaptic(HapticStyle.DOUBLE_TICK)
            showToast("Ringer: Vibrate")
        } else {
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
            performHaptic(HapticStyle.FIRM)
            showToast("Ringer: Normal")
        }
    }

    private fun toggleAutoRotate() {
        if (!Settings.System.canWrite(this)) {
            showToast("Allow Modify System Settings in Launchpad")
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(intent) }
            return
        }
        val current = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        val next = if (current == 1) 0 else 1
        Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, next)
        showToast(if (next == 1) "Auto-Rotate: ON" else "Auto-Rotate: LOCKED")
    }

    private fun toggleVoiceNote() {
        if (isRecordingVoiceNote) {
            stopVoiceNote(silent = false)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showToast("Grant Mic permission in Essentials Launchpad")
            val openApp = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(openApp) }
            return
        }
        startVoiceNote()
    }

    private fun startVoiceNote() {
        runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "EssentialNote_$stamp.m4a")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/EssentialVoiceNotes")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create audio file")
            val pfd = contentResolver.openFileDescriptor(uri, "w")
                ?: error("Could not open audio stream")

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                setOutputFile(pfd.fileDescriptor)
                prepare()
                start()
            }
            mediaRecorder = recorder
            activeVoiceUri = uri
            activeVoicePfd = pfd
            isRecordingVoiceNote = true
            performHaptic(HapticStyle.DOUBLE_TICK)
            showToast("Recording voice note... Press again to save")
        }.onFailure {
            stopVoiceNote(silent = true)
            showToast("Voice note failed")
        }
    }

    private fun stopVoiceNote(silent: Boolean) {
        val recorder = mediaRecorder
        val pfd = activeVoicePfd
        val uri = activeVoiceUri
        mediaRecorder = null
        activeVoicePfd = null
        activeVoiceUri = null
        isRecordingVoiceNote = false

        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        runCatching { pfd?.close() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri != null) {
            val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            runCatching { contentResolver.update(uri, done, null, null) }
        }
        if (!silent) {
            performHaptic(HapticStyle.FIRM)
            showToast("Voice note saved to Music/EssentialVoiceNotes")
        }
    }

    private fun openUpiScanner() {
        val chosen = prefs.upiScannerPackage
        if (!chosen.isNullOrBlank() && launchPackage(chosen)) return

        val knownUpiApps = listOf(
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "in.amazon.mShop.android.shopping"
        )
        for (pkg in knownUpiApps) {
            if (launchPackage(pkg)) return
        }
        showToast("Pick your UPI/QR app in Essentials Launchpad")
    }

    private fun sendMediaKey(keyCode: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun launchPackage(pkg: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { startActivity(intent) }.isSuccess
    }

    private fun showToast(message: String) {
        handler.post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private enum class HapticStyle { TICK, DOUBLE_TICK, FIRM, SHUTTER }

    private fun performHaptic(style: HapticStyle) {
        if (!prefs.hapticsEnabled) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        runCatching {
            val effect = when (style) {
                HapticStyle.TICK -> VibrationEffect.createOneShot(18L, 140)
                HapticStyle.SHUTTER -> VibrationEffect.createOneShot(14L, 190)
                HapticStyle.FIRM -> VibrationEffect.createOneShot(38L, 220)
                HapticStyle.DOUBLE_TICK -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 18L, 45L, 22L),
                    intArrayOf(0, 160, 0, 200),
                    -1
                )
            }
            vibrator.vibrate(effect)
        }
    }
}
