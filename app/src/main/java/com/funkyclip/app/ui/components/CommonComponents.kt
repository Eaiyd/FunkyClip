package com.funkyclip.app.ui.components
import com.funkyclip.app.BuildConfig

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background; import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.funkyclip.app.ui.theme.FunkyColors

@Composable
fun StickyPillCtaBar(
    ctaText: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
        color = FunkyColors.Background.copy(alpha = 0.96f),
        tonalElevation = 0.dp
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(FunkyColors.Divider.copy(alpha = 0.7f))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (leadingContent != null) {
                    Box(modifier = Modifier.weight(1f)) {
                        leadingContent()
                    }
                }
                Button(
                    onClick = onClick,
                    enabled = enabled && !isLoading,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FunkyColors.Ember,
                        contentColor = Color.White,
                        disabledContainerColor = FunkyColors.SurfaceVariant,
                        disabledContentColor = FunkyColors.TextSecondary
                    ),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                    modifier = if (leadingContent == null) {
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    } else {
                        Modifier.height(52.dp)
                    }
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = ctaText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = accentColor.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            color = accentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun VideoPreviewShimmerCard(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerOffset"
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            FunkyColors.SurfaceVariant,
            Color(0xFF2D3140),
            FunkyColors.SurfaceVariant
        ),
        start = Offset(translate - 300f, 0f),
        end = Offset(translate, 200f)
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = FunkyColors.Surface
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(brush)
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush)
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush)
            )
        }
    }
}


@Composable
fun FrogLogo(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(modifier = Modifier.size(30.dp)) {
        val w = size.width
        val h = size.height
        val frogGreen = Color(0xFF2ECC71)
        val bellyGreen = Color(0xFF58D68D)
        val eyeWhite = Color(0xFFF4F5F7)
        val dark = Color(0xFF0D0E12)
        val ember = Color(0xFFFF6D3F)

        // Eye bumps
        drawCircle(color = frogGreen, radius = w * 0.19f, center = Offset(w * 0.27f, h * 0.30f))
        drawCircle(color = frogGreen, radius = w * 0.19f, center = Offset(w * 0.73f, h * 0.30f))

        // Head oval
        drawOval(
            color = frogGreen,
            topLeft = Offset(w * 0.06f, h * 0.28f),
            size = Size(w * 0.88f, h * 0.62f)
        )

        // Lighter chin
        drawOval(
            color = bellyGreen,
            topLeft = Offset(w * 0.18f, h * 0.56f),
            size = Size(w * 0.64f, h * 0.30f)
        )

        // Eyes
        drawCircle(color = eyeWhite, radius = w * 0.11f, center = Offset(w * 0.27f, h * 0.30f))
        drawCircle(color = eyeWhite, radius = w * 0.11f, center = Offset(w * 0.73f, h * 0.30f))
        drawCircle(color = dark, radius = w * 0.058f, center = Offset(w * 0.27f, h * 0.31f))
        drawCircle(color = dark, radius = w * 0.058f, center = Offset(w * 0.73f, h * 0.31f))
        drawCircle(color = Color.White, radius = w * 0.022f, center = Offset(w * 0.25f, h * 0.28f))
        drawCircle(color = Color.White, radius = w * 0.022f, center = Offset(w * 0.71f, h * 0.28f))

        // Cheeks
        drawCircle(color = ember.copy(alpha = 0.65f), radius = w * 0.065f, center = Offset(w * 0.20f, h * 0.62f))
        drawCircle(color = ember.copy(alpha = 0.65f), radius = w * 0.065f, center = Offset(w * 0.80f, h * 0.62f))

        // Play-clip triangle mouth badge
        val play = Path().apply {
            moveTo(w * 0.42f, h * 0.60f)
            lineTo(w * 0.63f, h * 0.71f)
            lineTo(w * 0.42f, h * 0.82f)
            close()
        }
        drawPath(path = play, color = ember)
    }
    Text(text = "v${BuildConfig.VERSION_NAME}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF7A45), maxLines = 1, modifier = Modifier.background(Color(0xE60D0E12), RoundedCornerShape(999.dp)).border(1.dp, Color(0xFFFF5722), RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) }
}
