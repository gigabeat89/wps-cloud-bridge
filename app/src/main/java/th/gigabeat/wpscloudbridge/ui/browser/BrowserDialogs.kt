package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*
import th.gigabeat.wpscloudbridge.util.FileUtils

@Composable
internal fun AddAccountProviderDialog(onDismiss: () -> Unit, onSelectProvider: (CloudProviderType) -> Unit) {
    AlertDialog(onDismiss, title = { Text("เพิ่มบัญชีคลาวด์") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CloudProviderType.entries.forEach { provider ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onSelectProvider(provider) }.padding(17.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ProviderIcon(provider)
                    Text(provider.displayName, Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Outlined.ChevronRight, null)
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("ยกเลิก") } })
}

@Composable
internal fun CreateNewFileDialog(type: NewDocumentType, onDismiss: () -> Unit, onCreate: (NewDocumentType, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("เอกสารใหม่") }
    AlertDialog(onDismiss, icon = { Paper(type.extension, large = true) }, title = { Text("สร้าง ${type.label}") },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("ชื่อไฟล์") }, suffix = { Text(".${type.extension}") })
        }, confirmButton = {
            Button({ onCreate(type, name.trim()) }, enabled = name.isNotBlank()) { Text("สร้างและเปิดใน WPS") }
        }, dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } })
}

@Composable
internal fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by rememberSaveable { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value.trim()) },
                enabled = value.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก")
            }
        }
    )
}

@Composable
internal fun ConflictResolutionDialog(
    prompt: ConflictPrompt,
    onResolve: (ConflictResolutionChoice) -> Unit,
    onDismiss: () -> Unit
) {
    val tracked = prompt.trackedFile
    val remote = prompt.remoteItem

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = warningColor,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "เลือกเวอร์ชันที่จะใช้",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "ไฟล์ \"${tracked.fileName}\" บน ${tracked.provider.displayName} มีการเปลี่ยนแปลงตั้งแต่เปิดใช้งานล่าสุด โปรดเลือกวิธีจัดการ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("เวอร์ชันบน MatePad", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${FileUtils.formatBytes(tracked.fileSizeBytes)} • ${formatTimestamp(tracked.lastOpenedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (remote != null) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("เวอร์ชันบน Cloud", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "${FileUtils.formatBytes(remote.sizeBytes)} • ${formatTimestamp(remote.modifiedTimeMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onResolve(ConflictResolutionChoice.SAFE_COPY) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue, contentColor = Color.White)
                    ) {
                        Text("เก็บทั้งสองเวอร์ชัน (แนะนำ)")
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.OVERWRITE_CLOUD) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, warningColor)
                    ) {
                        Text("ใช้ไฟล์ในเครื่องเขียนทับคลาวด์", color = warningColor)
                    }
                    OutlinedButton(
                        onClick = { onResolve(ConflictResolutionChoice.DOWNLOAD_REMOTE) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ทิ้งการแก้ไขในเครื่องแล้วโหลดจากคลาวด์")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ตัดสินใจภายหลัง")
            }
        }
    )
}

internal fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("th-TH")).format(Date(millis))
}
