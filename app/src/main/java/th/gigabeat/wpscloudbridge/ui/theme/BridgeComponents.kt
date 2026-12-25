package th.gigabeat.wpscloudbridge.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import androidx.compose.ui.res.stringResource
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType

@Composable
fun BridgeMark(size: Dp = 44.dp) {
    Image(
        painterResource(R.drawable.ic_bridge_symbol),
        contentDescription = null,
        modifier = Modifier.size(size)
            .shadow(4.dp, RoundedCornerShape(22), ambientColor = RoyalBlue, spotColor = RoyalBlue)
            .background(
                Brush.linearGradient(
                    listOf(
                        colorResource(R.color.bridge_icon_blue_start),
                        colorResource(R.color.bridge_icon_blue_end)
                    )
                )
            )
    )
}

@Composable
fun ProviderIcon(provider: CloudProviderType) {
    when (provider) {
        CloudProviderType.ONEDRIVE -> Image(painterResource(R.drawable.ic_onedrive), null, Modifier.size(25.dp))
        CloudProviderType.GOOGLE_DRIVE -> Image(painterResource(R.drawable.ic_gdrive), null, Modifier.size(25.dp))
        CloudProviderType.LOCAL_STORAGE -> Icon(
            imageVector = Icons.Outlined.TabletAndroid,
            contentDescription = null,
            modifier = Modifier.size(25.dp),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun CloudProviderType.localizedDisplayName(): String = when (this) {
    CloudProviderType.LOCAL_STORAGE -> stringResource(R.string.local_storage)
    else -> displayName
}

@Composable
fun sideGradient(): Brush = Brush.verticalGradient(
    if (LocalDark.current) listOf(Color(0xFF21242B), Color(0xFF191D25))
    else listOf(Color(0xFFF6F8FC), Color(0xFFEAF0FA))
)

@Composable
fun <T> Segments(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = true,
    label: @Composable (T) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.selectableGroup().background(colors.surfaceVariant, CircleShape).padding(4.dp)) {
        options.forEach { value ->
            val active = value == selected
            val fill = if (LocalDark.current) colors.surfaceContainerHighest else colors.surface
            Box(
                (if (equalWidth) Modifier.weight(1f) else Modifier.widthIn(min = 48.dp))
                    .heightIn(min = 40.dp)
                    .then(if (active) Modifier.shadow(3.dp, CircleShape).background(fill, CircleShape) else Modifier)
                    .clip(CircleShape).selectable(active, role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalContentColor provides if (active) colors.primary else colors.onSurfaceVariant
                ) { label(value) }
            }
        }
    }
}

@Composable
fun LanguagePicker(language: AppLanguage, onLanguage: (AppLanguage) -> Unit) {
    Segments(AppLanguage.entries, language, onLanguage, Modifier.fillMaxWidth()) {
        val label = when (it) {
            AppLanguage.SYSTEM -> stringResource(R.string.system)
            AppLanguage.ENGLISH -> "English"
            AppLanguage.THAI -> "ไทย"
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
