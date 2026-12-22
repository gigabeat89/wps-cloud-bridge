package th.gigabeat.wpscloudbridge.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.data.local.db.SyncAction
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.ui.theme.RoyalBlue
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberDark
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncErrorRose
import th.gigabeat.wpscloudbridge.ui.theme.SyncErrorRoseSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmerald
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmeraldSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncUploadingSky
import th.gigabeat.wpscloudbridge.ui.theme.SyncUploadingSkySoft
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndLogsScreen(
    state: SettingsUiState,
    isAccessibilityEnabled: Boolean,
    hasOverlayPermission: Boolean,
    onBack: () -> Unit,
    onDebounceSecondsChange: (Float) -> Unit,
    onCacheMaxAgeDaysChange: (Int) -> Unit,
    onCacheMaxSizeMbChange: (Int) -> Unit,
    onClearCacheNow: () -> Unit,
    onRetryUpload: (TrackedFileEntity) -> Unit,
    onSaveCustomOAuthClientIds: (googleClientId: String, oneDriveClientId: String) -> Unit,
    onResetCustomOAuthClientIds: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onCopyText: (label: String, text: String) -> Unit
) {
    var debounceSlider by remember(state.settings.debounceMillis) {
        mutableFloatStateOf((state.settings.debounceMillis / 1000f).coerceIn(1f, 5f))
    }

    var googleClientInput by remember { mutableStateOf("") }
    var oneDriveClientInput by remember { mutableStateOf("") }

    LaunchedEffect(state.oauthConfig) {
        val cfg = state.oauthConfig
        if (cfg != null) {
            googleClientInput = if (cfg.isGoogleCustom) cfg.googleClientId else ""
            oneDriveClientInput = if (cfg.isOneDriveCustom) cfg.oneDriveClientId else ""
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Sync Log & ตั้งค่า",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "ย้อนกลับ"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 980.dp)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Top 2-column grid for System Status & Auto-Sync
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Card 1: System & Permission Status
                    SettingsCard(
                        title = "สถานะระบบ & สิทธิ์",
                        icon = Icons.Rounded.AccessibilityNew,
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusPermissionRow(
                            icon = Icons.Rounded.AccessibilityNew,
                            title = "Accessibility Detector",
                            subtitle = if (isAccessibilityEnabled) "กำลังตรวจจับ WPS PC อัตโนมัติ" else "ยังไม่ได้เปิดใช้งาน (Floating Pill จะไม่ซ่อน/แสดงอัตโนมัติ)",
                            isEnabled = isAccessibilityEnabled,
                            actionLabel = "เปิดการตั้งค่า",
                            onAction = onOpenAccessibilitySettings
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StatusPermissionRow(
                            icon = Icons.Rounded.Layers,
                            title = "Overlay Permission",
                            subtitle = if (hasOverlayPermission) "พร้อมแสดง Floating Pill เหนือ WPS PC" else "ยังไม่ได้รับสิทธิ์แสดงทับแอปอื่น",
                            isEnabled = hasOverlayPermission,
                            actionLabel = "เปิดสิทธิ์",
                            onAction = onOpenOverlaySettings
                        )
                    }

                    // Card 2: Auto-Sync & Local Cache
                    SettingsCard(
                        title = "Auto-Sync & Local Cache",
                        icon = Icons.Rounded.Storage,
                        modifier = Modifier.weight(1f)
                    ) {
                        // Debounce Slider
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Save Debounce Delay",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f วินาที", debounceSlider),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RoyalBlue,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Slider(
                                value = debounceSlider,
                                onValueChange = { debounceSlider = it },
                                onValueChangeFinished = { onDebounceSecondsChange(debounceSlider) },
                                valueRange = 1f..5f,
                                steps = 7
                            )
                            Text(
                                text = "หน่วงเวลารอ WPS Linux เขียนไฟล์เสร็จก่อนอัปโหลดกลับ Cloud",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Cache Max Age Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "เก็บแคชสูงสุด (วัน)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(3, 7, 14, 30).forEach { days ->
                                    FilterChip(
                                        selected = state.settings.cacheMaxAgeDays == days,
                                        onClick = { onCacheMaxAgeDaysChange(days) },
                                        label = { Text("$days วัน") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = RoyalBlue,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                            }
                        }

                        // Cache Max Size Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "ขนาดแคชสูงสุด (MB)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(250, 500, 1024, 2048).forEach { mb ->
                                    FilterChip(
                                        selected = state.settings.cacheMaxSizeMb == mb,
                                        onClick = { onCacheMaxSizeMbChange(mb) },
                                        label = { Text(if (mb >= 1024) "${mb / 1024} GB" else "$mb MB") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = RoyalBlue,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "ขนาดแคชปัจจุบัน",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FileUtils.formatBytes(state.cacheSizeBytes),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            OutlinedButton(
                                onClick = onClearCacheNow,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ล้างแคชตอนนี้")
                            }
                        }
                    }
                }

                // Card 3: Custom OAuth Client ID (BYO)
                val oauthConfig = state.oauthConfig
                SettingsCard(
                    title = "Custom OAuth Client ID (BYO — สำหรับแจก APK ต่อ)",
                    icon = Icons.Rounded.Key,
                    trailingBadge = {
                        val isCustom = (oauthConfig?.isGoogleCustom == true) || (oauthConfig?.isOneDriveCustom == true)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isCustom) SyncConflictAmberSoft else MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (isCustom) "กำลังใช้ Custom ID" else "ค่าเริ่มต้น",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isCustom) Color(0xFF92400E) else MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                ) {
                    Text(
                        text = "ระบุ Client ID ของคุณเองหากต้องการใช้โควต้า Google Cloud / Azure App แยกต่างหาก (เว้นว่างเพื่อใช้ค่าเริ่มต้นของแอป)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = googleClientInput,
                            onValueChange = { googleClientInput = it },
                            modifier = Modifier.weight(1f),
                            label = {
                                Text(
                                    if (oauthConfig?.isGoogleCustom == true) "Google Client ID (Custom)" else "Google Client ID"
                                )
                            },
                            placeholder = { Text("xxxx.apps.googleusercontent.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = oneDriveClientInput,
                            onValueChange = { oneDriveClientInput = it },
                            modifier = Modifier.weight(1f),
                            label = {
                                Text(
                                    if (oauthConfig?.isOneDriveCustom == true) "OneDrive Client ID (Custom)" else "OneDrive Client ID"
                                )
                            },
                            placeholder = { Text("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onSaveCustomOAuthClientIds(googleClientInput, oneDriveClientInput) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                        ) {
                            Icon(Icons.Rounded.Save, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("บันทึก Client ID")
                        }
                        OutlinedButton(
                            onClick = {
                                googleClientInput = ""
                                oneDriveClientInput = ""
                                onResetCustomOAuthClientIds()
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("รีเซ็ตเป็นค่าเริ่มต้น")
                        }
                    }

                    if (oauthConfig != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = "ข้อมูลสำหรับลงทะเบียนใน Google Cloud Console / Azure Entra",
                            style = MaterialTheme.typography.titleSmall
                        )
                        CopyableInfoRow(
                            label = "Package Name",
                            value = oauthConfig.packageName,
                            onCopy = onCopyText
                        )
                        CopyableInfoRow(
                            label = "Signing SHA-1",
                            value = oauthConfig.signingSha1,
                            onCopy = onCopyText
                        )
                        CopyableInfoRow(
                            label = "Google Redirect URI",
                            value = oauthConfig.googleRedirectUri,
                            onCopy = onCopyText
                        )
                        CopyableInfoRow(
                            label = "OneDrive Redirect URI",
                            value = oauthConfig.oneDriveRedirectUri,
                            onCopy = onCopyText
                        )
                    }
                }

                // Card 4: Pending Upload Queue / Conflicts
                SettingsCard(
                    title = "คิวรออัปโหลด / Conflict (${state.pendingQueue.size})",
                    icon = Icons.Rounded.SyncProblem
                ) {
                    if (state.pendingQueue.isEmpty()) {
                        Text(
                            text = "ไม่มีไฟล์ค้างอัปโหลดหรือรอแก้ไข Conflict ในขณะนี้",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.pendingQueue.forEach { item ->
                                PendingQueueRow(item = item, onRetry = { onRetryUpload(item) })
                            }
                        }
                    }
                }

                // Card 5: Sync Activity Log
                SettingsCard(
                    title = "Sync Activity Log (${state.logs.size})",
                    icon = Icons.Rounded.History
                ) {
                    if (state.logs.isEmpty()) {
                        Text(
                            text = "ยังไม่มีประวัติการทำงานของระบบซิงค์",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.logs.forEach { log ->
                                SyncLogRow(log = log)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailingBadge: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = RoyalBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                trailingBadge?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun StatusPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isEnabled: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (isEnabled) Icons.Rounded.CheckCircle else icon,
            contentDescription = null,
            tint = if (isEnabled) SyncSyncedEmerald else SyncConflictAmberDark,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = onAction,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(actionLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CopyableInfoRow(
    label: String,
    value: String,
    onCopy: (label: String, text: String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { onCopy(label, value) }) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "คัดลอก $label",
                    tint = RoyalBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun PendingQueueRow(
    item: TrackedFileEntity,
    onRetry: () -> Unit
) {
    val (bg, fg, label) = when (item.syncStatus) {
        SyncStatus.CONFLICT -> Triple(SyncConflictAmberSoft, Color(0xFF92400E), "Conflict")
        SyncStatus.ERROR -> Triple(SyncErrorRoseSoft, Color(0xFF991B1B), "ผิดพลาด")
        SyncStatus.UPLOADING -> Triple(SyncUploadingSkySoft, SyncUploadingSky, "กำลังอัปโหลด")
        else -> Triple(SyncUploadingSkySoft, Color(0xFF0369A1), "รออัปโหลด")
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (item.syncStatus == SyncStatus.CONFLICT) Icons.Rounded.WarningAmber else Icons.Rounded.Sync,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.lastError?.takeIf { it.isNotBlank() } ?: "${item.provider.displayName} • ${FileUtils.formatBytes(item.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.syncStatus == SyncStatus.ERROR) SyncErrorRose else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = RoundedCornerShape(999.dp), color = bg) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
            OutlinedButton(
                onClick = onRetry,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("ลองใหม่", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SyncLogRow(log: SyncLogEntity) {
    val (bg, fg) = when {
        !log.success || log.action == SyncAction.ERROR -> SyncErrorRoseSoft to Color(0xFF991B1B)
        log.action == SyncAction.CONFLICT -> SyncConflictAmberSoft to Color(0xFF92400E)
        log.action == SyncAction.UPLOAD || log.action == SyncAction.CREATE || log.action == SyncAction.LINK_LOCAL -> SyncSyncedEmeraldSoft to Color(0xFF065F46)
        log.action == SyncAction.DOWNLOAD || log.action == SyncAction.EXPORT -> SyncUploadingSkySoft to Color(0xFF0369A1)
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = bg
        ) {
            Text(
                text = log.action.name,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = log.fileName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = log.message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatLogTime(log.timestamp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatLogTime(millis: Long): String {
    return SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(millis))
}
