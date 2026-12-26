package com.example.essentialremapper

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val DEVELOPER_HANDLE = "@NANO-HYDROJAY"

data class AppEntry(val label: String, val packageName: String)

private data class GuideSlide(
    val stepCode: String,
    val tag: String,
    val dotTitle: String,
    val summary: String,
    val bullets: List<String>,
    val codeBlock: String? = null
)

private val GUIDE_SLIDES = listOf(
    GuideSlide(
        stepCode = "01 / 05",
        tag = "ARCHITECTURE // ZERO-INTERNET",
        dotTitle = "PRIVACY FIRST",
        summary = "Built to be provably offline. Neither a third party nor the developer can access your data.",
        bullets = listOf(
            "NO INTERNET PERMISSION: Android's kernel blocks all network access.",
            "NO CAMERA PERMISSION: Cannot open the sensor or read your photos.",
            "NO CLOUD BACKUP OR LOGS: Settings stay private and local on-device.",
            "REPRODUCIBLE CI BUILDS: Every release APK matches public source + SHA-256."
        )
    ),
    GuideSlide(
        stepCode = "02 / 05",
        tag = "SETUP // PERMISSIONS",
        dotTitle = "ACCESSIBILITY",
        summary = "Grant the local key listener permission once so your Essential Key responds instantly.",
        bullets = listOf(
            "Tap ENABLE on the home screen, then select Essential Key Remapper.",
            "If blocked: App Info -> three dots (top-right) -> Allow restricted settings.",
            "In App Info -> App battery usage -> choose Unrestricted.",
            "Return to Accessibility and toggle Essential Key Remapper ON."
        )
    ),
    GuideSlide(
        stepCode = "03 / 05",
        tag = "ONE-TIME // USB SETUP",
        dotTitle = "SILENCE STOCK",
        summary = "To free all 3 presses without any background debugging, run this once via USB ADB from a PC, then turn Developer Options OFF.",
        bullets = listOf(
            "Reversible anytime via: adb shell pm enable com.nothing.ntessentialspace",
            "Persists across reboots; does not affect warranty, OTA updates, or battery."
        ),
        codeBlock = "adb shell pm disable-user --user 0 com.nothing.ntessentialspace\nadb shell pm disable-user --user 0 com.nothing.ntessentialrecorder"
    ),
    GuideSlide(
        stepCode = "04 / 05",
        tag = "CAMERA SHUTTER // PERMISSIONS & RISK",
        dotTitle = "CAMERA SHUTTER",
        summary = "OFF by default. Activate it as the first option inside Essentials Launchpad to snap photos with the Essential Key inside Camera apps.",
        bullets = listOf(
            "PERMISSION USED: Android Accessibility Service (foreground app check + on-screen shutter tap). Never requests CAMERA or gallery access.",
            "WHAT IT DOES: On a key press, checks only if a Camera app is open and taps its shutter button. Never reads messages, passwords, or photos.",
            "SECURITY RISK: Accessibility is a high-trust permission that could read or tap UI in a malicious app.",
            "WHY IT IS SAFE HERE: Zero INTERNET permission blocks all network sockets at the OS level, so nothing can leave your phone."
        )
    ),
    GuideSlide(
        stepCode = "05 / 05",
        tag = "READY // DEFAULTS & HUBS",
        dotTitle = "LAUNCHPAD",
        summary = "Starts with Toggle Ringer (1x), Open Camera (2x), and Take Screenshot (Hold). Customize everything in two clean hubs.",
        bullets = listOf(
            "ESSENTIALS LAUNCHPAD: Opt-in Camera Shutter, Locked 2x Open Camera, Pocket Guard, Media Mode, haptics & timing sliders.",
            "TOP-RIGHT SETTINGS: Switch palettes (YLW / RED / BLK / GRY), calibrate scan code, or reopen this README anytime.",
            "Optional Voice Note Mic & Auto-Rotate Write permissions stay OFF unless you explicitly grant them."
        )
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK)
        )
        setContent {
            NothingRemapperApp()
        }
    }
}

@Composable
fun NothingRemapperApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { RemapPrefs(context) }
    val deviceLabel = remember { detectDeviceLabel(context) }

    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    val palette = remember(themeMode) { paletteFor(themeMode) }

    var serviceEnabled by remember { mutableStateOf(isServiceEnabled(context)) }
    var stockStatus by remember { mutableStateOf(inspectStockEssentialStatus(context)) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showLaunchpadDialog by remember { mutableStateOf(false) }
    var showShutterPermDialog by remember { mutableStateOf(false) }
    var showGuideDialog by remember { mutableStateOf(!prefs.hasSeenOnboarding) }
    var guideStartPage by remember { mutableIntStateOf(0) }

    // Launchpad reactive state
    var cameraShutter by remember { mutableStateOf(prefs.cameraShutterEnabled) }
    var lockDoubleOnly by remember { mutableStateOf(prefs.lockScreenDoubleOnly) }
    var lockDoubleAction by remember { mutableStateOf(prefs.lockDoubleAction) }
    var lockLongAction by remember { mutableStateOf(prefs.lockLongAction) }
    var pocketGuard by remember { mutableStateOf(prefs.pocketGuardEnabled) }
    var mediaMode by remember { mutableStateOf(prefs.mediaModeEnabled) }
    var doubleWindowMs by remember { mutableIntStateOf(prefs.doublePressWindowMs) }
    var longTimeoutMs by remember { mutableIntStateOf(prefs.longPressTimeoutMs) }
    var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
    var upiPkg by remember { mutableStateOf(prefs.upiScannerPackage) }

    var micGranted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var writeSettingsGranted by remember { mutableStateOf(Settings.System.canWrite(context)) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
    }

    var scanCode by remember { mutableIntStateOf(prefs.targetScanCode) }
    val isCapturing by KeyDetectionBridge.isCapturing.collectAsState()
    val detectedCode by KeyDetectionBridge.lastDetectedScanCode.collectAsState()

    var appPickerGesture by remember { mutableStateOf<KeyGesture?>(null) }
    var pickingUpiApp by remember { mutableStateOf(false) }
    val installedApps = remember { loadLaunchableApps(context) }

    fun refreshSystemStates() {
        serviceEnabled = isServiceEnabled(context)
        stockStatus = inspectStockEssentialStatus(context)
        micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        writeSettingsGranted = Settings.System.canWrite(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(detectedCode) {
        detectedCode?.let { scanCode = it }
    }

    val accentDisplay = if (themeMode == NothingThemeMode.BLACK_BLACK) Color.White else palette.accent

    val colorScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        background = palette.background,
        surface = palette.surface,
        onSurface = palette.textPrimary
    )

    MaterialTheme(colorScheme = colorScheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact Top Metadata Row + Clearly Visible Outlined Settings Button
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$deviceLabel // OFFLINE REMAPPER",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        letterSpacing = 1.2.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    NothingSettingsButton(
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onClick = { showSettingsDialog = true }
                    )
                }

                // Full-width Colored ESSENTIAL KEY Header (never overlapped)
                DotMatrixText(
                    text = "ESSENTIAL KEY",
                    color = accentDisplay,
                    unlitColor = palette.unlitDot,
                    dotSize = 2.75.dp,
                    dotSpacing = 1.25.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            DotMatrixDivider(color = palette.border)

            // Accessibility Service Status Tile
            NothingTile(
                palette = palette,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DotStatusBeacon(
                            active = serviceEnabled,
                            pulsing = isCapturing,
                            activeColor = accentDisplay,
                            inactiveColor = palette.border
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DotMatrixText(
                                text = if (serviceEnabled) "ACTIVE" else "OFFLINE",
                                color = if (serviceEnabled) palette.textPrimary else palette.textSecondary,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.2.dp,
                                dotSpacing = 1.1.dp
                            )
                            Text(
                                text = if (serviceEnabled) {
                                    if (!stockStatus.isStockActive) "ZERO-NET // STOCK SILENCED"
                                    else "LISTENING // USB GUIDE IN SETTINGS"
                                } else {
                                    "ACCESSIBILITY PERMISSION REQUIRED"
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                letterSpacing = 0.8.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    NothingPillButton(
                        label = if (serviceEnabled) "CONFIG" else "ENABLE",
                        palette = palette,
                        emphasized = !serviceEnabled,
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    )
                }
            }

            // ESSENTIALS LAUNCHPAD Action Bar (auto-fits cleanly beside OPEN)
            val activeTags = buildList {
                if (cameraShutter) add("SHUTTER")
                if (lockDoubleOnly) add("LOCK 2X")
                if (pocketGuard) add("POCKET")
                if (mediaMode) add("MEDIA")
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.surface)
                    .border(
                        width = 1.dp,
                        color = if (themeMode == NothingThemeMode.BLACK_BLACK) Color(0xFF444444) else palette.accent.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(22.dp)
                    )
                    .clickable { showLaunchpadDialog = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "ACTION BAR // SMART MODES & TUNING",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            letterSpacing = 1.4.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        DotMatrixText(
                            text = "ESSENTIALS LAUNCHPAD",
                            color = accentDisplay,
                            unlitColor = palette.unlitDot,
                            dotSize = 1.85.dp,
                            dotSpacing = 0.85.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (activeTags.isEmpty()) "ALL SMART MODES OFF // TAP TO CONFIGURE"
                            else activeTags.joinToString(" \u00B7 "),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            letterSpacing = 0.9.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    NothingPillButton(
                        label = "OPEN",
                        palette = palette,
                        emphasized = true,
                        onClick = { showLaunchpadDialog = true }
                    )
                }
            }

            DotMatrixDivider(color = palette.border)

            Text(
                text = "TRIGGER MAPPINGS (UNLOCKED)",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.8.sp,
                color = palette.textSecondary
            )

            // Compact Unlocked Gesture Cards (fits full Home screen without scrolling)
            KeyGesture.entries.forEach { gesture ->
                var selectedAction by remember { mutableStateOf(prefs.getAction(gesture)) }
                var selectedPkg by remember { mutableStateOf(prefs.getAppPackage(gesture)) }

                val appName = installedApps.firstOrNull { it.packageName == selectedPkg }?.label

                LaunchedEffect(appPickerGesture) {
                    if (appPickerGesture == null) {
                        selectedPkg = prefs.getAppPackage(gesture)
                    }
                }

                NothingTile(
                    palette = palette,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DotMatrixText(
                                text = gesture.dotTitle,
                                color = palette.textPrimary,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.0.dp,
                                dotSpacing = 1.0.dp
                            )
                            Text(
                                text = "PRESS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                letterSpacing = 1.6.sp,
                                color = palette.textSecondary
                            )
                        }

                        ActionDropdownSelector(
                            selectedAction = selectedAction,
                            customLabel = if (selectedAction == KeyAction.LAUNCH_APP && appName != null) {
                                "APP // ${appName.uppercase()}"
                            } else null,
                            palette = palette,
                            themeMode = themeMode,
                            compact = true,
                            onSelect = { action ->
                                selectedAction = action
                                prefs.setAction(gesture, action)
                                if (action == KeyAction.LAUNCH_APP) {
                                    appPickerGesture = gesture
                                }
                            }
                        )
                    }
                }
            }

            DotMatrixDivider(color = palette.border)

            // Compact Footer (stays visible on single screen)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "THANKS FOR REFUSING TO LET A GOOD BUTTON GO TO WASTE.",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 1.0.sp,
                    textAlign = TextAlign.Center,
                    color = palette.textSecondary.copy(alpha = 0.85f)
                )
                Text(
                    text = "CRAFTED BY $DEVELOPER_HANDLE",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp,
                    textAlign = TextAlign.Center,
                    color = palette.textPrimary.copy(alpha = 0.72f)
                )
            }
        }

        // Horizontal Stepwise Nothing-Style README / Onboarding Guide
        if (showGuideDialog) {
            HorizontalReadmeDialog(
                palette = palette,
                accentDisplay = accentDisplay,
                initialPage = guideStartPage,
                onClose = {
                    prefs.hasSeenOnboarding = true
                    showGuideDialog = false
                }
            )
        }

        // Settings Dialog (Theme Colors, Stock Status, Scan Calibration, Reopen Guide)
        if (showSettingsDialog) {
            Dialog(
                onDismissRequest = { showSettingsDialog = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.93f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(24.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DotMatrixText(
                            text = "SETTINGS",
                            color = accentDisplay,
                            unlitColor = palette.unlitDot,
                            dotSize = 2.4.dp,
                            dotSpacing = 1.2.dp
                        )
                        NothingPillButton(
                            label = "DONE",
                            palette = palette,
                            emphasized = false,
                            onClick = { showSettingsDialog = false }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "INTERFACE PALETTE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                            color = palette.textSecondary
                        )
                        ThemeSwitcherBar(
                            current = themeMode,
                            palette = palette,
                            onSelect = { selected ->
                                themeMode = selected
                                prefs.themeMode = selected
                            }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "STOCK ESSENTIAL SPACE",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.5.sp,
                                color = palette.textSecondary
                            )
                            DotMatrixText(
                                text = when {
                                    stockStatus.installedCount == 0 -> "NOT FOUND"
                                    stockStatus.isStockActive -> "STOCK ON"
                                    else -> "STOCK OFF"
                                },
                                color = if (!stockStatus.isStockActive && stockStatus.installedCount > 0) {
                                    accentDisplay
                                } else {
                                    palette.textPrimary
                                },
                                unlitColor = palette.unlitDot,
                                dotSize = 2.1.dp,
                                dotSpacing = 1.0.dp
                            )
                            Text(
                                text = when {
                                    stockStatus.installedCount == 0 -> "NO STOCK PACKAGES DETECTED"
                                    stockStatus.isStockActive -> "USE ONE-TIME USB ADB COMMAND"
                                    else -> "SILENCED // ALL 3 PRESSES READY"
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.textSecondary
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        NothingPillButton(
                            label = "USB GUIDE",
                            palette = palette,
                            emphasized = stockStatus.isStockActive,
                            onClick = {
                                showSettingsDialog = false
                                guideStartPage = 2
                                showGuideDialog = true
                            }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "KEY HARDWARE ID",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.5.sp,
                                color = palette.textSecondary
                            )
                            DotMatrixText(
                                text = "SCAN $scanCode",
                                color = accentDisplay,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.2.dp,
                                dotSpacing = 1.1.dp
                            )
                            Text(
                                text = if (isCapturing) "PRESS ESSENTIAL KEY NOW..." else "DEFAULT 250 // TAP TO RECALIBRATE",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.textSecondary
                            )
                        }

                        NothingPillButton(
                            label = if (isCapturing) "CANCEL" else "DETECT",
                            palette = palette,
                            emphasized = isCapturing,
                            enabled = serviceEnabled,
                            onClick = {
                                if (isCapturing) KeyDetectionBridge.stopCapture()
                                else KeyDetectionBridge.startCapture()
                            }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "SETUP & PRIVACY README",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.3.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "ZERO INTERNET \u00B7 ZERO CAMERA \u00B7 100% LOCAL",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = palette.textSecondary
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        NothingPillButton(
                            label = "OPEN",
                            palette = palette,
                            emphasized = false,
                            onClick = {
                                showSettingsDialog = false
                                guideStartPage = 0
                                showGuideDialog = true
                            }
                        )
                    }
                }
            }
        }

        // ESSENTIALS LAUNCHPAD Modal
        if (showLaunchpadDialog) {
            val upiAppName = installedApps.firstOrNull { it.packageName == upiPkg }?.label
            Dialog(
                onDismissRequest = { showLaunchpadDialog = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .heightIn(max = 680.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(24.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DotMatrixText(
                                text = "LAUNCHPAD",
                                color = accentDisplay,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.4.dp,
                                dotSpacing = 1.2.dp
                            )
                            Text(
                                text = "SMART MODES & FINE-TUNING",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                letterSpacing = 1.5.sp,
                                color = palette.textSecondary
                            )
                        }
                        NothingPillButton(
                            label = "DONE",
                            palette = palette,
                            emphasized = false,
                            onClick = { showLaunchpadDialog = false }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    // FIRST OPTION: Opt-in Camera Shutter (OFF by default, opens permissions disclosure)
                    LaunchpadToggleRow(
                        title = "CAMERA SHUTTER (ZERO-LAG)",
                        subtitle = if (cameraShutter) {
                            if (serviceEnabled) "Active \u00B7 Press Essential Key inside Camera apps to snap"
                            else "Enabled \u00B7 Accessibility permission required to snap"
                        } else {
                            "Off by default \u00B7 Tap to review permissions & activate"
                        },
                        checked = cameraShutter,
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onCheckedChange = { enable ->
                            if (enable) {
                                showShutterPermDialog = true
                            } else {
                                cameraShutter = false
                                prefs.cameraShutterEnabled = false
                            }
                        }
                    )

                    DotMatrixDivider(color = palette.border)

                    LaunchpadToggleRow(
                        title = "LOCKED: DOUBLE-PRESS ONLY",
                        subtitle = "Blocks Single & Long presses while locked to stop misfires",
                        checked = lockDoubleOnly,
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onCheckedChange = {
                            lockDoubleOnly = it
                            prefs.lockScreenDoubleOnly = it
                        }
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "LOCKED DOUBLE-PRESS ACTION",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.4.sp,
                            color = palette.textSecondary
                        )
                        ActionDropdownSelector(
                            selectedAction = lockDoubleAction,
                            customLabel = null,
                            palette = palette,
                            themeMode = themeMode,
                            excludeLaunchApp = true,
                            onSelect = {
                                lockDoubleAction = it
                                prefs.lockDoubleAction = it
                            }
                        )
                    }

                    if (!lockDoubleOnly) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "LOCKED LONG-PRESS OVERRIDE",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                                color = palette.textSecondary
                            )
                            ActionDropdownSelector(
                                selectedAction = lockLongAction,
                                customLabel = null,
                                palette = palette,
                                themeMode = themeMode,
                                excludeLaunchApp = true,
                                onSelect = {
                                    lockLongAction = it
                                    prefs.lockLongAction = it
                                }
                            )
                        }
                    }

                    DotMatrixDivider(color = palette.border)

                    LaunchpadToggleRow(
                        title = "POCKET GUARD",
                        subtitle = "Ignores locked presses when proximity sensor is covered",
                        checked = pocketGuard,
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onCheckedChange = {
                            pocketGuard = it
                            prefs.pocketGuardEnabled = it
                        }
                    )

                    LaunchpadToggleRow(
                        title = "MEDIA MODE",
                        subtitle = "While audio plays: 1x Play/Pause, 2x Next Track",
                        checked = mediaMode,
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onCheckedChange = {
                            mediaMode = it
                            prefs.mediaModeEnabled = it
                        }
                    )

                    DotMatrixDivider(color = palette.border)

                    Text(
                        text = "ONE-THUMB ACTION SETUP",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        color = palette.textSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VOICE NOTE MICROPHONE",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (micGranted) "READY // SAVES TO MUSIC FOLDER" else "OPTIONAL // OFF BY DEFAULT",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = palette.textSecondary
                            )
                        }
                        NothingPillButton(
                            label = if (micGranted) "READY" else "GRANT",
                            palette = palette,
                            emphasized = !micGranted,
                            enabled = !micGranted,
                            onClick = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AUTO-ROTATE WRITE ACCESS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (writeSettingsGranted) "READY // SYSTEM SETTING UNLOCKED" else "OPTIONAL // OFF BY DEFAULT",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = palette.textSecondary
                            )
                        }
                        NothingPillButton(
                            label = if (writeSettingsGranted) "READY" else "GRANT",
                            palette = palette,
                            emphasized = !writeSettingsGranted,
                            enabled = !writeSettingsGranted,
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "UPI / QR SCANNER APP",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = upiAppName?.uppercase() ?: "AUTO (GPAY / PHONEPE / PAYTM)",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = palette.textSecondary
                            )
                        }
                        NothingPillButton(
                            label = "PICK",
                            palette = palette,
                            emphasized = false,
                            onClick = { pickingUpiApp = true }
                        )
                    }

                    DotMatrixDivider(color = palette.border)

                    Text(
                        text = "FINE-TUNING CONTROLS",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        color = palette.textSecondary
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "DOUBLE-PRESS WINDOW",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${doubleWindowMs} MS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentDisplay
                            )
                        }
                        Slider(
                            value = doubleWindowMs.toFloat(),
                            onValueChange = {
                                val snapped = (it / 25f).roundToInt() * 25
                                doubleWindowMs = snapped
                                prefs.doublePressWindowMs = snapped
                            },
                            valueRange = 150f..500f,
                            colors = SliderDefaults.colors(
                                thumbColor = accentDisplay,
                                activeTrackColor = accentDisplay,
                                inactiveTrackColor = palette.border
                            )
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "LONG-PRESS HOLD",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${longTimeoutMs} MS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentDisplay
                            )
                        }
                        Slider(
                            value = longTimeoutMs.toFloat(),
                            onValueChange = {
                                val snapped = (it / 25f).roundToInt() * 25
                                longTimeoutMs = snapped
                                prefs.longPressTimeoutMs = snapped
                            },
                            valueRange = 300f..850f,
                            colors = SliderDefaults.colors(
                                thumbColor = accentDisplay,
                                activeTrackColor = accentDisplay,
                                inactiveTrackColor = palette.border
                            )
                        )
                    }

                    LaunchpadToggleRow(
                        title = "HAPTIC FEEDBACK",
                        subtitle = "Crisp vibration ticks on shutter, ringer, and gestures",
                        checked = hapticsEnabled,
                        palette = palette,
                        accentDisplay = accentDisplay,
                        onCheckedChange = {
                            hapticsEnabled = it
                            prefs.hapticsEnabled = it
                        }
                    )
                }
            }
        }

        // Camera Shutter Permission & Security Disclosure Dialog
        if (showShutterPermDialog) {
            CameraShutterPermissionDialog(
                palette = palette,
                accentDisplay = accentDisplay,
                serviceEnabled = serviceEnabled,
                onDismiss = { showShutterPermDialog = false },
                onEnableNow = {
                    cameraShutter = true
                    prefs.cameraShutterEnabled = true
                    showShutterPermDialog = false
                },
                onEnableAndOpenPermissions = {
                    cameraShutter = true
                    prefs.cameraShutterEnabled = true
                    showShutterPermDialog = false
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )
        }

        // App Picker Dialog (Gesture Launch App or UPI Scanner App)
        if (appPickerGesture != null || pickingUpiApp) {
            val subtitle = if (pickingUpiApp) "FOR UPI / QR SCANNER"
            else "FOR ${appPickerGesture!!.label.uppercase()}"

            Dialog(onDismissRequest = {
                appPickerGesture = null
                pickingUpiApp = false
            }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(24.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    DotMatrixText(
                        text = "SELECT APP",
                        color = palette.textPrimary,
                        unlitColor = palette.unlitDot,
                        dotSize = 2.4.dp,
                        dotSpacing = 1.2.dp
                    )
                    Text(
                        text = subtitle,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.5.sp,
                        color = palette.textSecondary
                    )
                    DotMatrixDivider(color = palette.border)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(installedApps) { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.surfaceElevated)
                                    .clickable {
                                        if (pickingUpiApp) {
                                            prefs.upiScannerPackage = app.packageName
                                            upiPkg = app.packageName
                                            pickingUpiApp = false
                                        } else {
                                            appPickerGesture?.let { prefs.setAppPackage(it, app.packageName) }
                                            appPickerGesture = null
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = app.label.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    letterSpacing = 0.8.sp,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        NothingPillButton(
                            label = "CLOSE",
                            palette = palette,
                            emphasized = false,
                            onClick = {
                                appPickerGesture = null
                                pickingUpiApp = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NothingSettingsButton(
    palette: NothingPalette,
    accentDisplay: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(palette.surfaceElevated)
            .border(1.dp, accentDisplay.copy(alpha = 0.85f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GearIcon(
            color = accentDisplay,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = "SETTINGS",
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            color = palette.textPrimary
        )
    }
}

@Composable
private fun CameraShutterPermissionDialog(
    palette: NothingPalette,
    accentDisplay: Color,
    serviceEnabled: Boolean,
    onDismiss: () -> Unit,
    onEnableNow: () -> Unit,
    onEnableAndOpenPermissions: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(palette.surface)
                .border(1.dp, accentDisplay.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERMISSIONS // SECURITY",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = accentDisplay
                )
                Text(
                    text = "CANCEL",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.4.sp,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            DotMatrixText(
                text = "CAMERA SHUTTER",
                color = palette.textPrimary,
                unlitColor = palette.unlitDot,
                dotSize = 2.2.dp,
                dotSpacing = 1.05.dp,
                modifier = Modifier.fillMaxWidth()
            )

            DotMatrixDivider(color = palette.border)

            val notes = listOf(
                "PERMISSION USED: Android Accessibility Service (foreground app detection + shutter tap). Does NOT request CAMERA or gallery permissions.",
                "WHAT IT DOES: When you press the Essential Key inside a Camera app, it locates and clicks the on-screen shutter button.",
                "SECURITY RISK: Accessibility is a high-trust permission. Here it is locked down by zero INTERNET permission (OS-blocked network) and open-source builds."
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                notes.forEach { note ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(accentDisplay)
                        )
                        Text(
                            text = note,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            lineHeight = 14.sp,
                            color = palette.textPrimary.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                if (serviceEnabled) {
                    NothingPillButton(
                        label = "PERMISSIONS",
                        palette = palette,
                        emphasized = false,
                        onClick = onEnableAndOpenPermissions
                    )
                    NothingPillButton(
                        label = "ENABLE",
                        palette = palette,
                        emphasized = true,
                        onClick = onEnableNow
                    )
                } else {
                    NothingPillButton(
                        label = "OPEN PERMISSIONS",
                        palette = palette,
                        emphasized = true,
                        onClick = onEnableAndOpenPermissions
                    )
                }
            }
        }
    }
}

@Composable
private fun HorizontalReadmeDialog(
    palette: NothingPalette,
    accentDisplay: Color,
    initialPage: Int,
    onClose: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, GUIDE_SLIDES.lastIndex),
        pageCount = { GUIDE_SLIDES.size }
    )
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(min = 470.dp, max = 590.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(28.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "README // ${GUIDE_SLIDES[pagerState.currentPage].stepCode}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp,
                    color = accentDisplay
                )
                Text(
                    text = "SKIP",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.6.sp,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onClose() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val slide = GUIDE_SLIDES[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = slide.tag,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.6.sp,
                        color = palette.textSecondary
                    )
                    DotMatrixText(
                        text = slide.dotTitle,
                        color = palette.textPrimary,
                        unlitColor = palette.unlitDot,
                        dotSize = 2.5.dp,
                        dotSpacing = 1.15.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DotMatrixDivider(color = palette.border)
                    Text(
                        text = slide.summary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = palette.textPrimary.copy(alpha = 0.92f)
                    )

                    slide.codeBlock?.let { code ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.background)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = code,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                lineHeight = 14.sp,
                                color = accentDisplay
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        slide.bullets.forEach { line ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceElevated)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(accentDisplay)
                                )
                                Text(
                                    text = line,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    color = palette.textPrimary.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(GUIDE_SLIDES.size) { index ->
                        val active = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (active) accentDisplay else palette.border)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pagerState.currentPage > 0) {
                        NothingPillButton(
                            label = "BACK",
                            palette = palette,
                            emphasized = false,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            }
                        )
                    }
                    val isLast = pagerState.currentPage == GUIDE_SLIDES.lastIndex
                    NothingPillButton(
                        label = if (isLast) "GET STARTED" else "NEXT",
                        palette = palette,
                        emphasized = true,
                        onClick = {
                            if (isLast) {
                                onClose()
                            } else {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LaunchpadToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    palette: NothingPalette,
    accentDisplay: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                color = palette.textPrimary
            )
            Text(
                text = subtitle,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                color = palette.textSecondary
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.background,
                checkedTrackColor = accentDisplay,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surfaceElevated,
                uncheckedBorderColor = palette.border
            )
        )
    }
}

@Composable
private fun ActionDropdownSelector(
    selectedAction: KeyAction,
    customLabel: String?,
    palette: NothingPalette,
    themeMode: NothingThemeMode,
    excludeLaunchApp: Boolean = false,
    compact: Boolean = false,
    onSelect: (KeyAction) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val options = remember(excludeLaunchApp) {
        if (excludeLaunchApp) KeyAction.entries.filter { it != KeyAction.LAUNCH_APP }
        else KeyAction.entries
    }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.surfaceElevated)
                .border(
                    width = 1.dp,
                    color = if (selectedAction != KeyAction.NONE) {
                        if (themeMode == NothingThemeMode.BLACK_BLACK) Color(0xFF444444)
                        else palette.accent.copy(alpha = 0.7f)
                    } else palette.border,
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = if (compact) 10.dp else 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = customLabel ?: selectedAction.label,
                fontFamily = FontFamily.Monospace,
                fontSize = if (compact) 11.5.sp else 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp,
                color = if (selectedAction == KeyAction.NONE) palette.textSecondary else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "\u25BE",
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = if (themeMode == NothingThemeMode.BLACK_BLACK) palette.textSecondary else palette.accent
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(palette.surfaceElevated)
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
        ) {
            options.forEach { action ->
                val isCurrent = action == selectedAction
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.label,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent && themeMode != NothingThemeMode.BLACK_BLACK) {
                                palette.accent
                            } else {
                                palette.textPrimary
                            }
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(action)
                    }
                )
            }
        }
    }
}

@Composable
private fun NothingTile(
    palette: NothingPalette,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(22.dp))
            .padding(contentPadding)
    ) {
        content()
    }
}

@Composable
private fun NothingPillButton(
    label: String,
    palette: NothingPalette,
    emphasized: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> palette.surfaceElevated.copy(alpha = 0.4f)
        emphasized -> palette.accent
        else -> palette.surfaceElevated
    }
    val borderColor = when {
        !enabled -> palette.border.copy(alpha = 0.4f)
        emphasized -> if (palette.accent == Color(0xFF1C1C1C)) Color(0xFF555555) else palette.accent
        else -> palette.border
    }
    val textColor = when {
        !enabled -> palette.textSecondary.copy(alpha = 0.5f)
        emphasized -> palette.onAccent
        else -> palette.textPrimary
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.3.sp,
            color = textColor
        )
    }
}

private fun isServiceEnabled(context: Context): Boolean {
    val expected = ComponentName(context, EssentialKeyService::class.java).flattenToString()
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
}

private fun loadLaunchableApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}
