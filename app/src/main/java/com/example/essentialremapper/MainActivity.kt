package com.example.essentialremapper

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

data class AppEntry(val label: String, val packageName: String)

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

    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    val palette = remember(themeMode) { paletteFor(themeMode) }

    var serviceEnabled by remember { mutableStateOf(isServiceEnabled(context)) }
    var stockStatus by remember { mutableStateOf(BuiltInAdbController.inspectStockStatus(context)) }
    var stockFeedback by remember { mutableStateOf<String?>(null) }
    var showAdbDialog by remember { mutableStateOf(false) }

    var scanCode by remember { mutableIntStateOf(prefs.targetScanCode) }
    val isCapturing by KeyDetectionBridge.isCapturing.collectAsState()
    val detectedCode by KeyDetectionBridge.lastDetectedScanCode.collectAsState()

    var appPickerGesture by remember { mutableStateOf<KeyGesture?>(null) }
    val installedApps = remember { loadLaunchableApps(context) }

    fun refreshSystemStates() {
        serviceEnabled = isServiceEnabled(context)
        stockStatus = BuiltInAdbController.inspectStockStatus(context)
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
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "NOTHING (3A) // STANDALONE REMAPPER",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp,
                    color = palette.textSecondary
                )
                DotMatrixText(
                    text = "ESSENTIAL KEY",
                    color = palette.textPrimary,
                    unlitColor = palette.unlitDot,
                    dotSize = 3.2.dp,
                    dotSpacing = 1.5.dp
                )
            }

            // Switchable Black/Black, Black/Red, Black/Yellow, Black/Grey bar
            ThemeSwitcherBar(
                current = themeMode,
                palette = palette,
                onSelect = { selected ->
                    themeMode = selected
                    prefs.themeMode = selected
                }
            )

            DotMatrixDivider(color = palette.border)

            // Accessibility Service Status Widget
            NothingTile(palette = palette) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val indicatorColor = if (themeMode == NothingThemeMode.BLACK_BLACK) {
                            Color.White
                        } else {
                            palette.accent
                        }
                        DotStatusBeacon(
                            active = serviceEnabled,
                            pulsing = isCapturing,
                            activeColor = indicatorColor,
                            inactiveColor = palette.border
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            DotMatrixText(
                                text = if (serviceEnabled) "ACTIVE" else "OFFLINE",
                                color = if (serviceEnabled) palette.textPrimary else palette.textSecondary,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.4.dp,
                                dotSpacing = 1.2.dp
                            )
                            Text(
                                text = if (serviceEnabled) "ACCESSIBILITY LISTENING" else "PERMISSION REQUIRED",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.4.sp,
                                color = palette.textSecondary
                            )
                        }
                    }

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

            // Built-in Stock Essential Space Switch (No second app needed)
            NothingTile(palette = palette) {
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
                                if (themeMode == NothingThemeMode.BLACK_BLACK) palette.textPrimary else palette.accent
                            } else {
                                palette.textPrimary
                            },
                            unlitColor = palette.unlitDot,
                            dotSize = 2.4.dp,
                            dotSpacing = 1.2.dp
                        )
                        Text(
                            text = stockFeedback ?: when {
                                stockStatus.installedCount == 0 -> "NO STOCK ESSENTIAL PACKAGES DETECTED"
                                stockStatus.isStockActive -> "ONE-TIME BUILT-IN SETUP TO FREE ALL 3 PRESSES"
                                else -> "SILENCED // ALL 3 PRESSES READY"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                            color = palette.textSecondary
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    NothingPillButton(
                        label = if (stockStatus.isStockActive) "DISABLE" else "RESTORE",
                        palette = palette,
                        emphasized = stockStatus.isStockActive,
                        enabled = stockStatus.installedCount > 0,
                        onClick = { showAdbDialog = true }
                    )
                }
            }

            // Scan Code Calibration Widget
            NothingTile(palette = palette) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "KEY HARDWARE ID",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.5.sp,
                            color = palette.textSecondary
                        )
                        DotMatrixText(
                            text = "SCAN $scanCode",
                            color = if (themeMode == NothingThemeMode.BLACK_BLACK) palette.textPrimary else palette.accent,
                            unlitColor = palette.unlitDot,
                            dotSize = 2.6.dp,
                            dotSpacing = 1.3.dp
                        )
                        Text(
                            text = if (isCapturing) "PRESS ESSENTIAL KEY NOW..." else "DEFAULT 250 // TAP TO RECALIBRATE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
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
            }

            DotMatrixDivider(color = palette.border)

            Text(
                text = "TRIGGER MAPPINGS",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 2.sp,
                color = palette.textSecondary
            )

            // Gesture Cards
            KeyGesture.entries.forEach { gesture ->
                var selectedAction by remember { mutableStateOf(prefs.getAction(gesture)) }
                var selectedPkg by remember { mutableStateOf(prefs.getAppPackage(gesture)) }
                var expanded by remember { mutableStateOf(false) }

                val appName = installedApps.firstOrNull { it.packageName == selectedPkg }?.label

                LaunchedEffect(appPickerGesture) {
                    if (appPickerGesture == null) {
                        selectedPkg = prefs.getAppPackage(gesture)
                    }
                }

                NothingTile(palette = palette) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DotMatrixText(
                                text = gesture.dotTitle,
                                color = palette.textPrimary,
                                unlitColor = palette.unlitDot,
                                dotSize = 2.3.dp,
                                dotSpacing = 1.1.dp
                            )
                            Text(
                                text = "PRESS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.8.sp,
                                color = palette.textSecondary
                            )
                        }

                        Box {
                            val displayValue = if (selectedAction == KeyAction.LAUNCH_APP && appName != null) {
                                "APP // ${appName.uppercase()}"
                            } else {
                                selectedAction.label
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.surfaceElevated)
                                    .border(
                                        width = 1.dp,
                                        color = if (selectedAction != KeyAction.NONE) {
                                            if (themeMode == NothingThemeMode.BLACK_BLACK) Color(0xFF444444) else palette.accent.copy(alpha = 0.7f)
                                        } else palette.border,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable { expanded = true }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = displayValue,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 1.sp,
                                    color = if (selectedAction == KeyAction.NONE) palette.textSecondary else palette.textPrimary
                                )
                                Text(
                                    text = "▾",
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
                                KeyAction.entries.forEach { action ->
                                    val isCurrent = action == selectedAction
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = action.label,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                letterSpacing = 1.sp,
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
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        // Built-In Wireless Debugging Pairing Dialog (No second app needed)
        if (showAdbDialog) {
            BuiltInAdbDialog(
                palette = palette,
                enableStock = !stockStatus.isStockActive,
                onDismiss = { showAdbDialog = false },
                onDone = { msg ->
                    stockFeedback = msg
                    refreshSystemStates()
                    showAdbDialog = false
                }
            )
        }

        // Nothing-styled Dark App Picker Dialog
        appPickerGesture?.let { gesture ->
            Dialog(onDismissRequest = { appPickerGesture = null }) {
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
                        text = "FOR ${gesture.label.uppercase()}",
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
                                        prefs.setAppPackage(gesture, app.packageName)
                                        appPickerGesture = null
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
                            onClick = { appPickerGesture = null }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BuiltInAdbDialog(
    palette: NothingPalette,
    enableStock: Boolean,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit
) {
    val context = LocalContext.current
    var pairingPort by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        focusedBorderColor = if (palette.accent == Color(0xFF1C1C1C)) Color(0xFF666666) else palette.accent,
        unfocusedBorderColor = palette.border,
        focusedLabelColor = palette.textSecondary,
        unfocusedLabelColor = palette.textSecondary,
        cursorColor = palette.textPrimary
    )

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DotMatrixText(
                text = if (enableStock) "RESTORE STOCK" else "ONE-TIME SETUP",
                color = palette.textPrimary,
                unlitColor = palette.unlitDot,
                dotSize = 2.2.dp,
                dotSpacing = 1.1.dp
            )

            Text(
                text = "1. OPEN DEVELOPER OPTIONS IN SPLIT-SCREEN\n2. TURN ON WIRELESS DEBUGGING\n3. TAP PAIR WITH PAIRING CODE & ENTER BELOW\n(LEAVE PAIRING BLANK IF ALREADY PAIRED)",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = palette.textSecondary
            )

            NothingPillButton(
                label = "OPEN DEVELOPER OPTIONS",
                palette = palette,
                emphasized = false,
                onClick = {
                    val opened = runCatching {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }.isSuccess
                    if (!opened) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            )

            DotMatrixDivider(color = palette.border)

            OutlinedTextField(
                value = pairingPort,
                onValueChange = { pairingPort = it.filter(Char::isDigit).take(5) },
                label = { Text("PAIRING PORT (5 DIGITS)", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = pairingCode,
                onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                label = { Text("6-DIGIT PAIRING CODE", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = connectPort,
                onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                label = { Text("CONNECT PORT (OPTIONAL / AUTO)", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            errorMsg?.let {
                Text(
                    text = it,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = Color(0xFFFF5252)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                NothingPillButton(
                    label = "CLOSE",
                    palette = palette,
                    emphasized = false,
                    enabled = !busy,
                    onClick = onDismiss
                )
                NothingPillButton(
                    label = when {
                        busy -> "RUNNING..."
                        enableStock -> "RESTORE"
                        else -> "RUN & DISABLE"
                    },
                    palette = palette,
                    emphasized = true,
                    enabled = !busy,
                    onClick = {
                        busy = true
                        errorMsg = null
                        BuiltInAdbController.applyStockEssentialState(
                            context = context,
                            enable = enableStock,
                            pairingPort = pairingPort.toIntOrNull(),
                            pairingCode = pairingCode.ifBlank { null },
                            connectPort = connectPort.toIntOrNull()
                        ) { success, msg ->
                            busy = false
                            if (success) onDone(msg) else errorMsg = msg
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun NothingTile(
    palette: NothingPalette,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(24.dp))
            .padding(18.dp)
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
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp,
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
