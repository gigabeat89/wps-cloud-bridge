package th.gigabeat.wpscloudbridge.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

// Keep one live list so focus, scroll anchors and drag targets survive layout changes.
@Composable
internal fun Modifier.revealOnChange(layout: Any): Modifier {
    val progress = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(layout) }
    LaunchedEffect(layout) {
        if (previous != layout) {
            previous = layout
            progress.snapTo(0f)
            progress.animateTo(1f, tween(190))
        }
    }
    return graphicsLayer {
        alpha = .52f + .48f * progress.value
        translationY = 6f * density * (1f - progress.value)
    }
}
