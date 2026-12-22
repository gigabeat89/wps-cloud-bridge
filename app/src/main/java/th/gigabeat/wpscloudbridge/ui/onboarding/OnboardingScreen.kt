package th.gigabeat.wpscloudbridge.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import th.gigabeat.wpscloudbridge.ui.theme.RoyalBlue
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmber
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberDark
import th.gigabeat.wpscloudbridge.ui.theme.SyncConflictAmberSoft
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmerald
import th.gigabeat.wpscloudbridge.ui.theme.SyncSyncedEmeraldSoft

@Composable
fun OnboardingScreen(
    hasAllFilesAccess: Boolean,
    hasOverlayPermission: Boolean,
    hasAccessibilityEnabled: Boolean,
    hasNotificationPermission: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onContinue: () -> Unit
) {
    val allGranted = hasAllFilesAccess &&
        hasOverlayPermission &&
        hasAccessibilityEnabled &&
        hasNotificationPermission

    val grantedCount = listOf(
        hasAllFilesAccess,
        hasOverlayPermission,
        hasAccessibilityEnabled,
        hasNotificationPermission
    ).count { it }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Header
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(RoyalBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WPS Cloud Bridge",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "เชื่อมต่อ OneDrive & Google Drive เข้ากับ WPS Office PC บน MatePad พร้อม Auto-Sync เมื่อกด Ctrl+S",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (allGranted) SyncSyncedEmeraldSoft else MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "$grantedCount / 4 สิทธิ์",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (allGranted) Color(0xFF065F46) else MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Permission Checklist
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PermissionRow(
                            icon = Icons.Rounded.FolderOpen,
                            title = "สิทธิ์เข้าถึงไฟล์ทั้งหมด (All Files Access)",
                            description = "จำเป็นสำหรับดาวน์โหลดและเฝ้าดูไฟล์ใน /sdcard/PCEngine/Documents/.cloud_work เพื่อเปิดแบบ Read-Write ใน WPS PC",
                            isGranted = hasAllFilesAccess,
                            buttonText = "เปิดสิทธิ์ไฟล์",
                            onClick = onRequestAllFilesAccess
                        )
                        PermissionRow(
                            icon = Icons.Rounded.Layers,
                            title = "สิทธิ์แสดงปุ่มลอยทับแอป (Display over other apps)",
                            description = "ใช้แสดง Floating Sync Pill และ Quick Drawer เหนือหน้าต่าง WPS PC เพื่อดูสถานะและ Force Sync ได้ทันที",
                            isGranted = hasOverlayPermission,
                            buttonText = "เปิดปุ่มลอย",
                            onClick = onRequestOverlayPermission
                        )
                        PermissionRow(
                            icon = Icons.Rounded.AccessibilityNew,
                            title = "บริการช่วยเหลือ (Accessibility Detector)",
                            description = "ตรวจจับเมื่อคุณเปิดหรือสลับออกจาก WPS PC เพื่อแสดง/ซ่อน Floating Pill อัตโนมัติ (ข้ามไปก่อนได้)",
                            isGranted = hasAccessibilityEnabled,
                            buttonText = "เปิดการตั้งค่า",
                            onClick = onOpenAccessibilitySettings
                        )
                        PermissionRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "สิทธิ์การแจ้งเตือน (Notifications)",
                            description = "แจ้งเตือนเมื่ออัปโหลดเสร็จ ล้มเหลว หรือพบ Conflict ที่ต้องการการตัดสินใจ",
                            isGranted = hasNotificationPermission,
                            buttonText = "อนุญาต",
                            onClick = onRequestNotificationPermission
                        )
                    }

                    // HarmonyOS 4.3 Tip Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = SyncConflictAmberSoft,
                        border = BorderStroke(1.dp, SyncConflictAmber.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TipsAndUpdates,
                                contentDescription = null,
                                tint = SyncConflictAmberDark,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(22.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "คำแนะนำสำหรับ HarmonyOS 4.3 (Huawei MatePad)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFF78350F),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "ตั้งค่า App Launch เป็น Manage manually เพื่อให้ตัวตรวจจับ WPS ทำงานต่อเนื่อง และปิดการประหยัดแบตเตอรี่สำหรับแอปนี้",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF92400E)
                                )
                                TextButton(
                                    onClick = onOpenBatteryOptimizationSettings,
                                    contentPadding = ButtonDefaults.TextButtonContentPadding
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = Color(0xFF92400E),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "เปิดหน้าตั้งค่าแบตเตอรี่ / App Launch",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color(0xFF92400E)
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Action
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!allGranted) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = SyncConflictAmberDark,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "สิทธิ์ยังไม่ครบทุกข้อ แต่สามารถเริ่มใช้งานและกลับมาตั้งค่าภายหลังได้ที่หน้า Settings",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = onContinue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RoyalBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = "เริ่มใช้งาน",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String,
    isGranted: Boolean,
    buttonText: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (isGranted) SyncSyncedEmeraldSoft.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isGranted) SyncSyncedEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (isGranted) SyncSyncedEmeraldSoft else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isGranted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isGranted) SyncSyncedEmerald else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isGranted) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SyncSyncedEmeraldSoft
                ) {
                    Text(
                        text = "พร้อมใช้งาน",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF065F46),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = buttonText,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
