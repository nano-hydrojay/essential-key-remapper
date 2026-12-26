package com.example.essentialremapper

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class EssentialKeyService : AccessibilityService() {

	private lateinit var prefs: RemapPrefs
	private lateinit var cameraManager: CameraManager
	private val handler = Handler(Looper.getMainLooper())

	private var backCameraId: String? = null
	private var isTorchOn = false

	// Gesture detection state
	private var tapCount = 0
	private var longPressTriggered = false

	private val longPressTimeoutMs = 500L
	private val doubleTapWindowMs = 300L

	private val longPressRunnable = Runnable {
		longPressTriggered = true
		tapCount = 0
		executeGesture(KeyGesture.LONG_PRESS)
	}

	private val singleTapRunnable = Runnable {
		if (tapCount == 1) {
			tapCount = 0
			executeGesture(KeyGesture.SINGLE_PRESS)
		}
	}

	private val torchCallback = object : CameraManager.TorchCallback() {
		override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
			if (cameraId == backCameraId) {
				isTorchOn = enabled
			}
		}
	}

	override fun onServiceConnected() {
		super.onServiceConnected()
		prefs = RemapPrefs(this)
		cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
		backCameraId = findFlashCameraId()
		cameraManager.registerTorchCallback(torchCallback, handler)
	}

	override fun onAccessibilityEvent(event: AccessibilityEvent?) {
		// Not needed; this service only handles hardware KeyEvents
	}

	override fun onInterrupt() {
		handler.removeCallbacksAndMessages(null)
	}

	override fun onDestroy() {
		super.onDestroy()
		handler.removeCallbacksAndMessages(null)
		if (::cameraManager.isInitialized) {
			cameraManager.unregisterTorchCallback(torchCallback)
		}
	}

	override fun onKeyEvent(event: KeyEvent): Boolean {
		// 1. If the user tapped "Detect Key" in the UI, capture any unknown hardware key
		if (KeyDetectionBridge.isCapturing.value && event.action == KeyEvent.ACTION_DOWN) {
			if (event.keyCode == KeyEvent.KEYCODE_UNKNOWN && event.scanCode > 0) {
				prefs.targetScanCode = event.scanCode
				KeyDetectionBridge.onScanCodeCaptured(event.scanCode)
				return true
			}
		}

		// 2. Filter specifically for the Essential Key
		val isEssentialKey =
			event.keyCode == KeyEvent.KEYCODE_UNKNOWN &&
				event.scanCode == prefs.targetScanCode

		if (!isEssentialKey) return false

		when (event.action) {
			KeyEvent.ACTION_DOWN -> {
				if (event.repeatCount == 0) {
					longPressTriggered = false
					handler.removeCallbacks(singleTapRunnable)
					handler.postDelayed(longPressRunnable, longPressTimeoutMs)
				}
				return true
			}

			KeyEvent.ACTION_UP -> {
				handler.removeCallbacks(longPressRunnable)
				if (longPressTriggered) {
					longPressTriggered = false
					return true
				}

				tapCount++
				if (tapCount == 2) {
					handler.removeCallbacks(singleTapRunnable)
					tapCount = 0
					executeGesture(KeyGesture.DOUBLE_PRESS)
				} else {
					handler.postDelayed(singleTapRunnable, doubleTapWindowMs)
				}
				return true
			}
		}

		return false
	}

	private fun executeGesture(gesture: KeyGesture) {
		val action = prefs.getAction(gesture)
		when (action) {
			KeyAction.NONE -> Unit
			KeyAction.TOGGLE_FLASHLIGHT -> toggleFlashlight()
			KeyAction.OPEN_CAMERA -> openCamera()
			KeyAction.TOGGLE_RINGER -> cycleRingerMode()
			KeyAction.MEDIA_PLAY_PAUSE -> dispatchMediaPlayPause()
			KeyAction.TAKE_SCREENSHOT -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
			KeyAction.LAUNCH_APP -> {
				prefs.getAppPackage(gesture)?.let { launchApp(it) }
			}
		}
	}

	private fun findFlashCameraId(): String? {
		return runCatching {
			cameraManager.cameraIdList.firstOrNull { id ->
				val chars = cameraManager.getCameraCharacteristics(id)
				val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
				val facing = chars.get(CameraCharacteristics.LENS_FACING)
				hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
			}
		}.getOrNull()
	}

	private fun toggleFlashlight() {
		val camId = backCameraId ?: return
		runCatching {
			cameraManager.setTorchMode(camId, !isTorchOn)
		}
	}

	private fun openCamera() {
		val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
			addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		}
		runCatching { startActivity(intent) }
	}

	private fun cycleRingerMode() {
		val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
		val notifManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
		val hasDndAccess = notifManager.isNotificationPolicyAccessGranted

		val nextMode = when (audio.ringerMode) {
			AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
			AudioManager.RINGER_MODE_VIBRATE ->
				if (hasDndAccess) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
			else -> AudioManager.RINGER_MODE_NORMAL
		}
		runCatching { audio.ringerMode = nextMode }
	}

	private fun dispatchMediaPlayPause() {
		val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
		audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
		audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
	}

	private fun launchApp(packageName: String) {
		val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
			addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		}
		if (intent != null) {
			runCatching { startActivity(intent) }
		}
	}
}
