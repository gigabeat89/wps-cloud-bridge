package th.gigabeat.wpscloudbridge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val light = lightColorScheme(
    primary = RoyalBlue, onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFF), onPrimaryContainer = Color(0xFF005DCC),
    background = Color(0xFFF4F6FA), onBackground = Color(0xFF181B21),
    surface = Color.White, onSurface = Color(0xFF181B21),
    surfaceVariant = Color(0xFFF1F3F7), onSurfaceVariant = Color(0xFF60697A),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE9EDF4),
    secondaryContainer = Color(0xFFDEF1E8), onSecondaryContainer = Color(0xFF087948),
    outline = Color(0xFF858D9C), outlineVariant = Color(0xFFE1E5ED),
    error = SyncErrorRose
)

private val dark = darkColorScheme(
    primary = Color(0xFF67B3FF), onPrimary = Color(0xFF00254D),
    primaryContainer = Color(0xFF183861), onPrimaryContainer = Color(0xFF82C2FF),
    background = Color(0xFF0D0F13), onBackground = Color(0xFFF4F6FB),
    surface = Color(0xFF16181D), onSurface = Color(0xFFF4F6FB),
    surfaceVariant = Color(0xFF262930), onSurfaceVariant = Color(0xFFACB4C4),
    surfaceContainer = Color(0xFF24272F), surfaceContainerHigh = Color(0xFF24272F),
    surfaceContainerHighest = Color(0xFF323640),
    secondaryContainer = Color(0xFF173F32), onSecondaryContainer = Color(0xFF5BDDA0),
    outline = Color(0xFF878E9B), outlineVariant = Color(0xFF323640),
    error = Color(0xFFFF868A)
)

val LocalDark = staticCompositionLocalOf { false }
val LocalToggleTheme = staticCompositionLocalOf<() -> Unit> { {} }
val warningColor: Color
    @Composable get() = if (LocalDark.current) Color(0xFFFFB967) else SyncConflictAmberDark
val starColor: Color
    @Composable get() = if (LocalDark.current) Color(0xFFFFCA3A) else Color(0xFFE09F00)

@Composable
fun WpsCloudBridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    toggle: () -> Unit = {},
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalDark provides darkTheme, LocalToggleTheme provides toggle) {
        MaterialTheme(
            colorScheme = if (darkTheme) dark else light,
            typography = AppTypography,
            shapes = Shapes(
                small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(26.dp)
            ),
            content = content
        )
    }
}
