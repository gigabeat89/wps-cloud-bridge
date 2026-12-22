package th.gigabeat.wpscloudbridge.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight, letterSpacing = tracking.sp)

val AppTypography = Typography(
    headlineLarge = type(36, 46, FontWeight.Bold, -0.85f),
    headlineMedium = type(25, 34, FontWeight.Bold, -0.35f),
    headlineSmall = type(20, 29, FontWeight.SemiBold),
    titleLarge = type(20, 28, FontWeight.SemiBold),
    titleMedium = type(17, 25, FontWeight.SemiBold),
    titleSmall = type(16, 23, FontWeight.Medium),
    bodyLarge = type(17, 25),
    bodyMedium = type(16, 23),
    bodySmall = type(15, 22),
    labelLarge = type(16, 23, FontWeight.Medium),
    labelMedium = type(15, 21, FontWeight.Medium),
    labelSmall = type(14, 20, FontWeight.Normal)
)
