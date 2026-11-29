package com.badshah.ai.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

object BColors {
    val Saffron = Color(0xFFF59E0B)
    val Sky = Color(0xFF123D68)
    val SkyLight = Color(0xFF2B7FD4)
    val Navy = Color(0xFF07111F)
    val Soft = Color(0xFFA9BCD0)
}

@Composable
fun BadshahTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = BColors.Saffron, onPrimary = Color.Black,
            secondary = BColors.Sky, background = BColors.Navy, surface = Color(0xFF0C1B2E),
            onBackground = Color.White, onSurface = Color.White
        ),
        content = content
    )
}

/** Liquid-glass surface: frosted gradient fill, bright specular edge, soft corner highlight. */
fun Modifier.glass(radius: Dp = 24.dp): Modifier {
    val s = RoundedCornerShape(radius)
    return this
        .clip(s)
        .background(Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color(0x10FFFFFF))))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x14FFFFFF), Color(0x66FFFFFF))),
            s
        )
        .drawBehind {
            val c = Offset(size.width * 0.15f, 0f)
            drawCircle(
                Brush.radialGradient(listOf(Color(0x40FFFFFF), Color.Transparent), center = c, radius = size.minDimension),
                radius = size.minDimension, center = c
            )
        }
}

/** Slowly drifting coloured light behind the glass, so the glass has something to refract. */
@Composable
fun LiquidBackground() {
    val t = rememberInfiniteTransition(label = "bg")
    val p by t.animateFloat(
        initialValue = 0f, targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart),
        label = "p"
    )
    Canvas(Modifier.fillMaxSize().background(BColors.Navy)) {
        val w = size.width
        val h = size.height
        fun blob(color: Color, cx: Float, cy: Float, r: Float) {
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center = Offset(cx, cy), radius = r), radius = r, center = Offset(cx, cy))
        }
        blob(Color(0x77F59E0B), w * (0.20f + 0.15f * sin(p)), h * (0.16f + 0.06f * cos(p * 1.3f)), w * 0.80f)
        blob(Color(0x882B7FD4), w * (0.88f + 0.10f * cos(p * 0.8f)), h * (0.42f + 0.08f * sin(p)), w * 0.90f)
        blob(Color(0x66123D68), w * (0.10f + 0.10f * sin(p * 0.6f)), h * (0.60f + 0.06f * cos(p)), w * 0.85f)
        blob(Color(0x55FF7A18), w * (0.35f + 0.20f * sin(p * 0.7f)), h * (0.92f + 0.04f * cos(p)), w * 0.85f)
    }
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.glass(20.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.White, fontSize = 14.sp) }
}

@Composable
fun glassFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BColors.Saffron, unfocusedBorderColor = Color(0x44FFFFFF),
    focusedContainerColor = Color(0x14FFFFFF), unfocusedContainerColor = Color(0x0DFFFFFF),
    cursorColor = BColors.Saffron, focusedLabelColor = BColors.Saffron, unfocusedLabelColor = BColors.Soft,
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
    focusedPlaceholderColor = BColors.Soft, unfocusedPlaceholderColor = BColors.Soft
)

@Composable
fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White, checkedTrackColor = BColors.Saffron,
    uncheckedThumbColor = Color(0xFFCBD5E1), uncheckedTrackColor = Color(0x33FFFFFF), uncheckedBorderColor = Color(0x44FFFFFF)
)
