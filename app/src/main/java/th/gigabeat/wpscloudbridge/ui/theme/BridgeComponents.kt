package th.gigabeat.wpscloudbridge.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import androidx.compose.ui.res.stringResource
import th.gigabeat.wpscloudbridge.data.auth.TokenExpiryDisplay
import th.gigabeat.wpscloudbridge.data.auth.TokenExpiryFormatter
import th.gigabeat.wpscloudbridge.data.auth.TokenExpirySeverity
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleTokenExpiryBadge(
    provider: CloudProviderType,
    expiresAtMillis: Long?,
    isMarkedExpired: Boolean,
    modifier: Modifier = Modifier
) {
    if (provider != CloudProviderType.GOOGLE_DRIVE) return
    var nowMillis by remember(expiresAtMillis, isMarkedExpired) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(expiresAtMillis, isMarkedExpired) {
        if (expiresAtMillis != null && !isMarkedExpired) {
            while (true) {
                delay(60_000L)
                nowMillis = System.currentTimeMillis()
            }
        }
    }
    val display = TokenExpiryFormatter.compute(
        expiresAtMillis = expiresAtMillis,
        isMarkedExpired = isMarkedExpired,
        nowMillis = nowMillis
    ) ?: return

    val dark = LocalDark.current
    val (bgColor, borderColor, textColor) = when (display.severity) {
        TokenExpirySeverity.NORMAL -> if (dark) {
            Triple(Color(0xFF23382E), Color(0xFF3E6352), Color(0xFF9AD0B5))
        } else {
            Triple(Color(0xFFE2F1EA), Color(0xFFB5D8C7), Color(0xFF2B5E46))
        }
        TokenExpirySeverity.WARNING -> if (dark) {
            Triple(Color(0xFF3A2C1B), Color(0xFF6B4F2C), Color(0xFFE5BA80))
        } else {
            Triple(Color(0xFFF8EBD7), Color(0xFFE2C396), Color(0xFF8F530E))
        }
        TokenExpirySeverity.EXPIRED -> if (dark) {
            Triple(Color(0xFF3D2226), Color(0xFF6E3B42), Color(0xFFE89CA1))
        } else {
            Triple(Color(0xFFF9E2E4), Color(0xFFE3B1B6), Color(0xFF9E3037))
        }
    }

    val compactLabel = when (display.compactUnit) {
        TokenExpiryDisplay.CompactUnit.DAYS -> stringResource(R.string.token_expiry_badge_days, display.compactValue)
        TokenExpiryDisplay.CompactUnit.HOURS -> stringResource(R.string.token_expiry_badge_hours, display.compactValue)
        TokenExpiryDisplay.CompactUnit.MINUTES -> stringResource(R.string.token_expiry_badge_minutes, display.compactValue)
        TokenExpiryDisplay.CompactUnit.EXPIRED -> stringResource(R.string.token_expiry_badge_expired)
    }

    val fullLabel = when {
        display.severity == TokenExpirySeverity.EXPIRED ->
            stringResource(R.string.token_expiry_full_expired)
        display.days >= 1L && display.hours > 0L ->
            stringResource(R.string.token_expiry_full_days_hours, display.days, display.hours)
        display.days >= 1L ->
            stringResource(R.string.token_expiry_full_days, display.days)
        display.hours >= 1L && display.minutes > 0L ->
            stringResource(R.string.token_expiry_full_hours_minutes, display.hours, display.minutes)
        display.hours >= 1L ->
            stringResource(R.string.token_expiry_full_hours, display.hours)
        else ->
            stringResource(R.string.token_expiry_full_minutes, display.minutes.coerceAtLeast(1L))
    }

    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    var tapTooltipVisible by remember { mutableStateOf(false) }
    LaunchedEffect(tapTooltipVisible) {
        if (tapTooltipVisible) {
            delay(3_000L)
            tapTooltipVisible = false
        }
    }
    val showTooltip = isHovered || tapTooltipVisible
    val tooltipOffsetY = with(LocalDensity.current) { (-34).dp.roundToPx() }
    val tooltipBg = if (dark) Color(0xFF2B2F38) else Color(0xFF1F242D)
    val tooltipBorder = if (dark) Color(0xFF424856) else Color(0xFF343B48)

    Box(
        modifier = modifier
            .hoverable(hoverSource)
            .clickable(
                interactionSource = hoverSource,
                indication = null
            ) { tapTooltipVisible = !tapTooltipVisible }
    ) {
        Surface(
            color = bgColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Text(
                text = compactLabel,
                color = textColor,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        if (showTooltip) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, tooltipOffsetY),
                properties = PopupProperties(
                    focusable = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                Surface(
                    color = tooltipBg,
                    shape = RoundedCornerShape(8.dp),
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, tooltipBorder)
                ) {
                    Text(
                        text = fullLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
