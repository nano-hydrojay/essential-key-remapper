package com.example.essentialremapper

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class NothingPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val accent: Color,
    val accentSwatch: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val unlitDot: Color
)

fun paletteFor(mode: NothingThemeMode): NothingPalette = when (mode) {
    NothingThemeMode.BLACK_BLACK -> NothingPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF0A0A0A),
        surfaceElevated = Color(0xFF141414),
        border = Color(0xFF262626),
        accent = Color(0xFF1C1C1C),
        accentSwatch = Color(0xFF1A1A1A),
        onAccent = Color(0xFFFFFFFF),
        textPrimary = Color(0xFFF2F2F2),
        textSecondary = Color(0xFF6B6B6B),
        unlitDot = Color(0xFF171717)
    )

    NothingThemeMode.BLACK_RED -> NothingPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF0D0D0D),
        surfaceElevated = Color(0xFF161616),
        border = Color(0xFF282828),
        accent = Color(0xFFD71921),
        accentSwatch = Color(0xFFD71921),
        onAccent = Color(0xFFFFFFFF),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF888888),
        unlitDot = Color(0xFF1E1E1E)
    )

    NothingThemeMode.BLACK_YELLOW -> NothingPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF0D0D0D),
        surfaceElevated = Color(0xFF161616),
        border = Color(0xFF282828),
        accent = Color(0xFFF5D000),
        accentSwatch = Color(0xFFF5D000),
        onAccent = Color(0xFF000000),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF8C8C8C),
        unlitDot = Color(0xFF1E1E1E)
    )

    NothingThemeMode.BLACK_GRAY -> NothingPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF101010),
        surfaceElevated = Color(0xFF1B1B1B),
        border = Color(0xFF333333),
        accent = Color(0xFF8E8E93),
        accentSwatch = Color(0xFF8E8E93),
        onAccent = Color(0xFF000000),
        textPrimary = Color(0xFFEAEAEA),
        textSecondary = Color(0xFF7A7A80),
        unlitDot = Color(0xFF202020)
    )
}

/**
 * Renders crisp Nothing-style 5x7 LED dot-matrix typography directly on Canvas.
 * Automatically scales down cleanly if the container width is narrower than naturalWidth.
 */
@Composable
fun DotMatrixText(
    text: String,
    color: Color,
    unlitColor: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 2.6.dp,
    dotSpacing: Dp = 1.4.dp,
    charSpacingDots: Int = 1,
    showUnlitGrid: Boolean = true
) {
    val clean = text.uppercase()
    val colsPerChar = 5
    val rows = 7
    val totalCols = if (clean.isEmpty()) 0 else clean.length * colsPerChar + (clean.length - 1) * charSpacingDots
    val pitch = dotSize + dotSpacing
    val naturalWidth = if (totalCols == 0) 0.dp else pitch * totalCols - dotSpacing

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val scale = if (totalCols > 0 && maxWidth != Dp.Infinity && naturalWidth > maxWidth) {
            (maxWidth / naturalWidth).coerceIn(0.45f, 1f)
        } else {
            1f
        }

        val effDotSize = dotSize * scale
        val effDotSpacing = dotSpacing * scale
        val effPitch = effDotSize + effDotSpacing
        val effWidth = if (totalCols == 0) 0.dp else effPitch * totalCols - effDotSpacing
        val effHeight = effPitch * rows - effDotSpacing

        Canvas(modifier = Modifier.size(width = effWidth, height = effHeight)) {
            val r = effDotSize.toPx() / 2f
            val step = effPitch.toPx()

            clean.forEachIndexed { charIndex, ch ->
                val glyph = DotGlyphs.map[ch] ?: DotGlyphs.space
                val xOffsetCols = charIndex * (colsPerChar + charSpacingDots)

                for (row in 0 until rows) {
                    val line = glyph[row]
                    for (col in 0 until colsPerChar) {
                        val lit = line[col] == '1'
                        if (lit || showUnlitGrid) {
                            val cx = (xOffsetCols + col) * step + r
                            val cy = row * step + r
                            drawCircle(
                                color = if (lit) color else unlitColor,
                                radius = r,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GearIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension / 2f
        val strokeWidth = (radius * 0.28f).coerceAtLeast(1.4.dp.toPx())
        val ringRadius = radius * 0.54f
        val toothInner = radius * 0.68f
        val toothOuter = radius * 0.94f

        drawCircle(
            color = color,
            radius = ringRadius,
            center = Offset(cx, cy),
            style = Stroke(width = strokeWidth)
        )

        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = color,
                start = Offset(cx + cosA * toothInner, cy + sinA * toothInner),
                end = Offset(cx + cosA * toothOuter, cy + sinA * toothOuter),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun DotMatrixDivider(
    color: Color,
    modifier: Modifier = Modifier,
    dotRadius: Dp = 1.2.dp,
    gap: Dp = 5.dp
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(dotRadius * 2)
    ) {
        val r = dotRadius.toPx()
        val step = (dotRadius * 2 + gap).toPx()
        var x = r
        while (x < size.width) {
            drawCircle(color = color, radius = r, center = Offset(x, size.height / 2f))
            x += step
        }
    }
}

@Composable
fun DotStatusBeacon(
    active: Boolean,
    pulsing: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "beacon")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val displayColor = when {
        pulsing -> activeColor.copy(alpha = pulseAlpha)
        active -> activeColor
        else -> inactiveColor
    }

    Canvas(modifier = modifier.size(16.dp)) {
        val r = 2.dp.toPx()
        val step = size.width / 3f
        for (row in 0..2) {
            for (col in 0..2) {
                val isCorner = (row == 0 || row == 2) && (col == 0 || col == 2)
                val dotColor = if (isCorner) inactiveColor else displayColor
                drawCircle(
                    color = dotColor,
                    radius = r,
                    center = Offset(col * step + step / 2f, row * step + step / 2f)
                )
            }
        }
    }
}

@Composable
fun ThemeSwitcherBar(
    current: NothingThemeMode,
    palette: NothingPalette,
    onSelect: (NothingThemeMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(50))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        NothingThemeMode.entries.forEach { mode ->
            val selected = mode == current
            val modePalette = paletteFor(mode)

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) palette.surfaceElevated else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (selected) {
                            if (mode == NothingThemeMode.BLACK_BLACK) Color(0xFF555555) else modePalette.accentSwatch
                        } else Color.Transparent,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable { onSelect(mode) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(modePalette.accentSwatch)
                        .border(
                            width = 1.dp,
                            color = if (mode == NothingThemeMode.BLACK_BLACK) Color(0xFF666666) else Color.Transparent,
                            shape = CircleShape
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = mode.shortLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    letterSpacing = 1.sp,
                    color = if (selected) palette.textPrimary else palette.textSecondary
                )
            }
        }
    }
}

private object DotGlyphs {
    val space = listOf("00000", "00000", "00000", "00000", "00000", "00000", "00000")

    val map: Map<Char, List<String>> = mapOf(
        ' ' to space,
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to listOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'C' to listOf("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'G' to listOf("01110", "10001", "10000", "10111", "10001", "10001", "01110"),
        'H' to listOf("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        'I' to listOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        'J' to listOf("00111", "00010", "00010", "00010", "10010", "10010", "01100"),
        'K' to listOf("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        'L' to listOf("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        'M' to listOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'N' to listOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to listOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'Q' to listOf("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to listOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'V' to listOf("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        'W' to listOf("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Y' to listOf("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
        'Z' to listOf("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        '0' to listOf("01110", "10011", "10101", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '3' to listOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("01110", "10000", "11110", "10001", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
        ':' to listOf("00000", "00100", "00100", "00000", "00100", "00100", "00000"),
        '-' to listOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        '/' to listOf("00001", "00010", "00010", "00100", "01000", "01000", "10000"),
        '.' to listOf("00000", "00000", "00000", "00000", "00000", "01100", "01100")
    )
}
