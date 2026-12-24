package th.gigabeat.wpscloudbridge.ui.settings

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.provider.MediaStore.Images.Media
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.ui.theme.LocalDark
import java.io.IOException

private const val KOFI_URL = "https://ko-fi.com/gigabeat89"

@Composable
internal fun PenDockSupportCard() {
    val context = LocalContext.current
    val dark = LocalDark.current
    var showQr by rememberSaveable { mutableStateOf(false) }

    PenDockCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(
                painterResource(R.drawable.ic_coffee), null,
                modifier = Modifier.size(48.dp)
                    .background(if (dark) Color(0xFF433323) else Color(0xFFFFF1D9), CircleShape)
                    .padding(11.dp),
                tint = if (dark) Color(0xFFFFC271) else Color(0xFF995014)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                PenDockHeading(stringResource(R.string.support_title))
                Text(stringResource(R.string.support_detail), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        val qrLabel = stringResource(R.string.support_thai_qr)
        val kofiLabel = stringResource(R.string.support_kofi)
        val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold)
        val measurer = rememberTextMeasurer()
        val labelWidth = maxOf(
            measurer.measure(qrLabel, labelStyle).size.width,
            measurer.measure(kofiLabel, labelStyle).size.width
        )
        @Composable
        fun SupportButton(modifier: Modifier, label: String, icon: Int, onClick: () -> Unit) {
            Button(
                onClick = onClick, modifier = modifier.heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (dark) Color(0xFF252F49) else Color(0xFFF3F6FF),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(painterResource(icon), null, Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
                Text(label, style = labelStyle)
            }
        }
        val actions: @Composable (Modifier) -> Unit = { modifier ->
            SupportButton(modifier, qrLabel, R.drawable.ic_qr_code) { showQr = true }
            SupportButton(modifier, kofiLabel, R.drawable.ic_external_link) { context.openSettingsLink(KOFI_URL) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Allow both labels to fit at the user's font scale, including padding, icon and gap.
            val buttonWidth = with(LocalDensity.current) { labelWidth.toDp() } + 14.dp * 2 + 19.dp + 10.dp
            if (maxWidth >= buttonWidth * 2 + 12.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions(Modifier.weight(1f)) }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { actions(Modifier.fillMaxWidth()) }
            }
        }
    }
    if (showQr) PromptPayDialog { showQr = false }
}

@Composable
private fun PromptPayDialog(onDismiss: () -> Unit) {
    val wide = LocalWindowInfo.current.containerSize.width >= with(LocalDensity.current) { 676.dp.roundToPx() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = if (wide) 644.dp else 380.dp).fillMaxWidth(),
            shape = RoundedCornerShape(22.dp)
        ) {
            val panel = Modifier.verticalScroll(rememberScrollState()).padding(if (wide) 22.dp else 18.dp)
            if (wide) {
                Row(panel, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    PromptPayImage()
                    PromptPayDetails(onDismiss)
                }
            } else {
                Column(panel, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    PromptPayImage()
                    PromptPayDetails(onDismiss)
                }
            }
        }
    }
}

@Composable
private fun PromptPayImage() {
    val context = LocalContext.current
    val qr = remember(context) {
        context.resources.openRawResource(R.raw.support_promptpay_qr).use {
            BitmapFactory.decodeStream(it).asImageBitmap()
        }
    }
    Image(
        bitmap = qr,
        contentDescription = stringResource(R.string.support_thai_qr),
        modifier = Modifier.width(304.dp).clip(RoundedCornerShape(13.dp))
    )
}

@Composable
private fun PromptPayDetails(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.support_title), color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.support_qr_title), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.support_qr_hint), color = c.onSurfaceVariant, fontSize = 15.sp)
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.support_qr_local), color = c.onSurfaceVariant, fontSize = 15.sp)
        Spacer(Modifier.height(24.dp))
        PenDockActionButton(
            label = stringResource(R.string.support_qr_save), primary = true,
            modifier = Modifier.fillMaxWidth(), enabled = !saving,
            onClick = {
                saving = true
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { savePromptPayQr(context) }
                    saving = false
                    val message = if (saved) R.string.support_qr_saved else R.string.support_qr_save_failed
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        )
        Spacer(Modifier.height(4.dp))
        PenDockActionButton(
            label = stringResource(R.string.close), primary = false, borderless = true,
            modifier = Modifier.fillMaxWidth(), onClick = onDismiss
        )
    }
}

private fun savePromptPayQr(context: Context): Boolean {
    val resolver = context.contentResolver
    val metadata = ContentValues().apply {
        put(Media.DISPLAY_NAME, "WPS-Cloud-Bridge-PromptPay-QR.jpg")
        put(Media.MIME_TYPE, "image/jpeg")
        put(Media.RELATIVE_PATH, "Pictures/WPS Cloud Bridge")
        put(Media.IS_PENDING, 1)
    }
    return try {
        val uri = resolver.insert(Media.EXTERNAL_CONTENT_URI, metadata) ?: return false
        var published = false
        try {
            context.resources.openRawResource(R.raw.support_promptpay_qr).use { input ->
                val output = resolver.openOutputStream(uri) ?: return false
                output.use { input.copyTo(it) }
            }
            published = resolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null) > 0
            published
        } finally {
            if (!published) resolver.delete(uri, null, null)
        }
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}
