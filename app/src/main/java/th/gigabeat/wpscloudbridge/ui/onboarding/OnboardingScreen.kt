package th.gigabeat.wpscloudbridge.ui.onboarding

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.AppLanguage
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*


data class AccessOption(
    val name: String,
    val note: String,
    val icon: ImageVector,
    val granted: Boolean,
    val open: () -> Unit
)

@Composable
fun AccessList(options: List<AccessOption>, battery: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    options.forEach { option ->
        Row(Modifier.fillMaxWidth().clickable(onClick = option.open).padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(c.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(option.icon, null, tint = c.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(option.name, style = t.titleMedium)
                Text(option.note, style = t.bodySmall, color = c.onSurfaceVariant)
            }
            if (option.granted) Icon(Icons.Outlined.CheckCircle, stringResource(R.string.granted), tint = c.onSecondaryContainer)
            else Text(stringResource(R.string.settings), style = t.labelLarge, color = c.primary)
        }
        HorizontalDivider(Modifier.padding(start = 52.dp))
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = battery).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.BatteryChargingFull, null, Modifier.width(40.dp), c.primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.battery), style = t.titleSmall)
            Text(stringResource(R.string.battery_hint),
                color = c.onSurfaceVariant, style = t.bodySmall)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = c.onSurfaceVariant)
    }
}

@Composable
fun OnboardingScreen(
    options: List<AccessOption>, battery: () -> Unit, language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit, onContinue: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val granted = options.count { it.granted }
    BoxWithConstraints(Modifier.fillMaxSize().background(sideGradient()), contentAlignment = Alignment.Center) {
        val wide = maxWidth > 960.dp
        val intro: @Composable () -> Unit = {
            Column(Modifier.widthIn(max = 395.dp).padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BridgeMark(if (wide) 104.dp else 68.dp)
                Text("WPS Cloud Bridge", Modifier.padding(top = 20.dp), style = t.headlineLarge, textAlign = TextAlign.Center)
                Text(stringResource(R.string.onboarding_description),
                    Modifier.padding(top = 12.dp), color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                LanguagePicker(language, onLanguage)
            }
        }
        val checklist: @Composable () -> Unit = {
            Surface(shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.padding(if (wide) 28.dp else 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.setup), Modifier.weight(1f), style = t.headlineMedium)
                        Text(stringResource(R.string.permission_count, granted, options.size), color = c.primary, style = t.labelLarge)
                    }
                    LinearProgressIndicator(progress = { granted.toFloat() / options.size },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                    AccessList(options, battery)
                    Button(onContinue, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp)) { Text(stringResource(R.string.get_started)) }
                    if (granted < options.size) Text(stringResource(R.string.skip_hint),
                        Modifier.fillMaxWidth().padding(top = 10.dp), c.onSurfaceVariant, style = t.bodySmall, textAlign = TextAlign.Center)
                }
            }
        }
        val container = Modifier.widthIn(max = 1140.dp).verticalScroll(rememberScrollState()).padding(18.dp)
        if (wide) Row(container, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
            intro()
            Box(Modifier.weight(1f)) { checklist() }
        } else Column(container.widthIn(max = 620.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            intro()
            checklist()
        }
    }
}
