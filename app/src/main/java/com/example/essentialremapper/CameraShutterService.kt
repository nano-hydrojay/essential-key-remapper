package com.example.essentialremapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object CameraShutterBridge {
    @Volatile
    private var activeService: CameraShutterService? = null

    val isConnected: Boolean
        get() = activeService != null

    internal fun attach(service: CameraShutterService) {
        activeService = service
    }

    internal fun detach(service: CameraShutterService) {
        if (activeService === service) {
            activeService = null
        }
    }

    fun isCameraForeground(): Boolean {
        return activeService?.isCameraForeground() == true
    }

    fun triggerViewfinderShutter() {
        activeService?.triggerViewfinderShutter()
    }
}

class CameraShutterService : AccessibilityService() {

    private lateinit var prefs: RemapPrefs
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var currentCameraPackage: String? = null
    @Volatile private var currentClassName: String? = null

    private data class ShutterCandidate(
        val node: AccessibilityNodeInfo,
        val rect: Rect,
        val score: Int
    )

    private data class ShutterScanResult(
        val best: ShutterCandidate?,
        val looksLikeSubMenuOrReview: Boolean
    )

    private data class ShutterTarget(
        val x: Float,
        val y: Float,
        val node: AccessibilityNodeInfo
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = RemapPrefs(this)
        CameraShutterBridge.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && pkg != "com.android.systemui") {
                currentCameraPackage = if (isCameraPackage(pkg)) pkg else null
                currentClassName = event.className?.toString()
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        CameraShutterBridge.detach(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        CameraShutterBridge.detach(this)
        super.onDestroy()
    }

    internal fun isCameraForeground(): Boolean {
        val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (isCameraPackage(activePkg)) return true
        if (activePkg.isNullOrBlank() || activePkg == "com.android.systemui") {
            if (isCameraPackage(currentCameraPackage)) return true
        }
        return runCatching {
            windows?.any { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    isCameraPackage(w.root?.packageName?.toString())
            } == true
        }.getOrDefault(false)
    }

    internal fun triggerViewfinderShutter() {
        if (!::prefs.isInitialized) prefs = RemapPrefs(this)
        val target = resolveCameraShutterTarget() ?: return

        handler.post {
            val dispatched = dispatchTap(target.x, target.y) { completed ->
                if (completed) performShutterHaptic()
            }
            if (!dispatched) {
                val clicked = runCatching {
                    target.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }.getOrDefault(false)
                if (clicked) performShutterHaptic()
            }
        }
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

    private fun isNonViewfinderClass(className: String?): Boolean {
        val cls = className?.lowercase() ?: return false
        val blocked = listOf(
            "setting", "preference", "gallery", "review", "viewer",
            "album", "picker", "crop", "editor", "dialog", "alert",
            "bottomsheet", "sheet", "popup", "menu", "about", "license",
            "watermark", "permission"
        )
        return blocked.any { cls.contains(it) }
    }

    private fun getRealScreenSize(): Pair<Float, Float> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = runCatching { wm.maximumWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width().toFloat() to bounds.height().toFloat()
            }
        }
        val dm = resources.displayMetrics
        return dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
    }

    private fun resolveCameraShutterTarget(): ShutterTarget? {
        if (isNonViewfinderClass(currentClassName)) return null

        val (screenW, screenH) = getRealScreenSize()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)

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

        var best: ShutterCandidate? = null
        var subMenuDetected = false

        for (root in roots) {
            val scan = scanCameraTree(root, screenW, screenH, density)
            if (scan.looksLikeSubMenuOrReview) subMenuDetected = true
            if (scan.best != null && (best == null || scan.best.score > best.score)) {
                best = scan.best
            }
        }

        if (subMenuDetected || best == null || best.rect.isEmpty) {
            return null
        }

        return ShutterTarget(
            x = best.rect.exactCenterX(),
            y = best.rect.exactCenterY(),
            node = best.node
        )
    }

    private fun scanCameraTree(
        root: AccessibilityNodeInfo?,
        screenW: Float,
        screenH: Float,
        density: Float
    ): ShutterScanResult {
        if (root == null) return ShutterScanResult(null, false)

        val includeHints = listOf(
            "shutter", "capture", "take photo", "take picture",
            "take_photo", "photo_button", "btn_shutter", "camera_shutter",
            "capture_button", "shutter_button", "shutter_btn", "capture_btn",
            "iv_shutter", "record_button", "start video", "snap", "shoot"
        )
        val excludeHints = listOf(
            "switch", "flip", "front", "rear", "gallery", "thumbnail", "review",
            "timer", "flash", "setting", "hdr", "zoom", "macro", "filter",
            "preset", "lens", "close", "beauty", "motion", "more", "ratio",
            "portrait", "slow", "pano", "night", "expert", "mode"
        )
        val subMenuHints = listOf(
            "watermark", "shutter sound", "save location", "mirror front",
            "grid", "leveler", "restore defaults", "delete", "trash", "share"
        )

        val isPortrait = screenH >= screenW
        var best: ShutterCandidate? = null
        var subMenuSignalCount = 0

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24) return

            if (node.isVisibleToUser) {
                val cls = node.className?.toString().orEmpty().lowercase()
                val id = node.viewIdResourceName.orEmpty().lowercase()
                val desc = node.contentDescription?.toString().orEmpty().lowercase()
                val text = node.text?.toString().orEmpty().lowercase()
                val combined = "$id $desc $text"

                if (cls.endsWith(".switch") || cls.endsWith(".checkbox") || cls.contains("switchcompat")) {
                    subMenuSignalCount += 2
                }
                if (subMenuHints.any { combined.contains(it) }) {
                    subMenuSignalCount += 1
                }

                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    val wDp = rect.width() / density
                    val hDp = rect.height() / density
                    val minDp = min(wDp, hDp)
                    val maxDp = max(wDp, hDp)
                    val compactShape = minDp >= 36f && maxDp <= 145f && (maxDp / minDp) <= 1.8f

                    if (compactShape) {
                        val cx = rect.exactCenterX()
                        val cy = rect.exactCenterY()

                        val inShutterZone = if (isPortrait) {
                            cx in (screenW * 0.28f)..(screenW * 0.72f) &&
                                cy in (screenH * 0.66f)..(screenH * 0.94f)
                        } else {
                            cy in (screenH * 0.25f)..(screenH * 0.75f) &&
                                (cx >= screenW * 0.72f || cx <= screenW * 0.28f)
                        }

                        if (inShutterZone && excludeHints.none { combined.contains(it) }) {
                            var score = 40
                            if (includeHints.any { combined.contains(it) }) score += 100
                            val centered = if (isPortrait) {
                                abs(cx - screenW * 0.50f) <= screenW * 0.11f
                            } else {
                                abs(cy - screenH * 0.50f) <= screenH * 0.11f
                            }
                            if (centered) score += 25
                            if (node.isClickable) score += 15
                            if (minDp in 52f..110f && maxDp in 52f..110f) score += 15
                            if (node.childCount > 2) score -= 30

                            if (score >= 55 && (best == null || score > best!!.score)) {
                                best = ShutterCandidate(node = node, rect = rect, score = score)
                            }
                        }
                    }
                }
            }

            for (i in 0 until node.childCount) {
                visit(node.getChild(i), depth + 1)
            }
        }

        visit(root, 0)
        return ShutterScanResult(
            best = best,
            looksLikeSubMenuOrReview = subMenuSignalCount >= 2
        )
    }

    private fun dispatchTap(x: Float, y: Float, onResult: (Boolean) -> Unit): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = onResult(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = onResult(false)
        }
        return dispatchGesture(gesture, callback, handler)
    }

    private fun performShutterHaptic() {
        if (!prefs.hapticsEnabled) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        runCatching {
            vibrator.vibrate(VibrationEffect.createOneShot(14L, 190))
        }
    }
}
