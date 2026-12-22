package th.gigabeat.wpscloudbridge.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncLogEntity
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.ConflictResolutionChoice
import th.gigabeat.wpscloudbridge.util.FileUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Right-hand Slide-Over Drawer rendered inside WindowManager over WPS Office PC.
 * Provides active file Force Sync, 3-option Conflict resolution, quick Cloud file switcher,
 * "ผูกไฟล์ Local ขึ้น Cloud" scanner for /sdcard/PCEngine/Documents/, and recent 5 Sync Logs.
 */
@SuppressLint("ViewConstructor")
class SlideOverDrawerView(
    context: Context,
    private val onClose: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onForceSync: (TrackedFileEntity) -> Unit,
    private val onResolveConflict: (TrackedFileEntity, ConflictResolutionChoice) -> Unit,
    private val onOpenTrackedFile: (TrackedFileEntity) -> Unit,
    private val onLinkLocalFile: (File, AccountEntity) -> Unit
) : FrameLayout(context) {

    private val contentContainer: LinearLayout
    private var showLocalPicker = false

    init {
        setBackgroundColor(Color.parseColor("#550F172A"))
        isFocusableInTouchMode = true
        setOnClickListener { onClose() }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(dp(380), LayoutParams.MATCH_PARENT, Gravity.END)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadii = floatArrayOf(
                    dp(20).toFloat(), dp(20).toFloat(),
                    0f, 0f,
                    0f, 0f,
                    dp(20).toFloat(), dp(20).toFloat()
                )
            }
            elevation = dp(16).toFloat()
            isClickable = true
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val title = TextView(context).apply {
            text = "☁ WPS Cloud Bridge"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = styledChipButton("ปิด") { onClose() }
        header.addView(title)
        header.addView(closeBtn)
        panel.addView(header)

        // Scrollable body
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(contentContainer)
        panel.addView(scroll)

        // Footer button to open full Companion App
        val openAppBtn = primaryButton("เปิด Cloud Browser เต็มหน้าจอ") {
            onClose()
            onOpenApp()
        }
        (openAppBtn.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(12)
        panel.addView(openAppBtn)

        addView(panel)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            onClose()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    fun render(
        activeFile: TrackedFileEntity?,
        recentFiles: List<TrackedFileEntity>,
        recentLogs: List<SyncLogEntity>,
        accounts: List<AccountEntity>,
        localUnlinkedFiles: List<File>
    ) {
        contentContainer.removeAllViews()

        // Active file card
        sectionTitle("ไฟล์ที่กำลังเปิด")
        if (activeFile != null) {
            val card = cardLayout()
            card.addView(textLine(activeFile.fileName, 14f, true, "#0F172A"))
            card.addView(
                textLine(
                    "${activeFile.provider.displayName} • ${statusLabel(activeFile.syncStatus)}",
                    12f,
                    false,
                    statusColorHex(activeFile.syncStatus)
                )
            )
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            actions.addView(styledChipButton("Force Sync") { onForceSync(activeFile) })
            card.addView(actions)

            if (activeFile.syncStatus == SyncStatus.CONFLICT) {
                card.addView(textLine("⚠ ไฟล์บน Cloud ถูกแก้ไขจากเครื่องอื่น เลือกวิธีจัดการ:", 12f, true, "#B45309").apply {
                    setPadding(0, dp(10), 0, dp(6))
                })
                card.addView(primaryButton("บันทึกแยกเป็นไฟล์ใหม่ (แนะนำ)") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.SAFE_COPY)
                })
                card.addView(secondaryRowButton("เขียนทับไฟล์บน Cloud") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.OVERWRITE_CLOUD)
                })
                card.addView(secondaryRowButton("โหลดเวอร์ชัน Cloud มาเปิดใหม่") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.DOWNLOAD_REMOTE)
                })
            }
            contentContainer.addView(card)
        } else {
            val emptyCard = cardLayout()
            emptyCard.addView(textLine("ยังไม่มีไฟล์ Cloud ที่ถูกติดตามในรอบนี้", 12f, false, "#64748B"))
            contentContainer.addView(emptyCard)
        }

        // Link local file section
        sectionTitle("ผูกไฟล์ Local ขึ้น Cloud")
        val linkCard = cardLayout()
        linkCard.addView(
            secondaryRowButton(
                if (showLocalPicker) "ซ่อนรายการไฟล์ในเครื่อง" else "สแกนไฟล์ใน PCEngine/Documents/"
            ) {
                showLocalPicker = !showLocalPicker
                render(activeFile, recentFiles, recentLogs, accounts, localUnlinkedFiles)
            }
        )
        if (showLocalPicker) {
            if (accounts.isEmpty()) {
                linkCard.addView(textLine("ยังไม่ได้เชื่อมต่อบัญชี Cloud กรุณาเพิ่มบัญชีในแอปก่อน", 12f, false, "#B91C1C"))
            } else if (localUnlinkedFiles.isEmpty()) {
                linkCard.addView(textLine("ไม่พบไฟล์เอกสารล่าสุดใน /sdcard/PCEngine/Documents/", 12f, false, "#64748B"))
            } else {
                val targetAccount = accounts.first()
                linkCard.addView(
                    textLine("ปลายทาง: ${targetAccount.provider.displayName} (${targetAccount.email})", 11f, false, "#475569")
                        .apply { setPadding(0, dp(4), 0, dp(4)) }
                )
                localUnlinkedFiles.take(6).forEach { file ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(6), 0, dp(6))
                    }
                    val info = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    info.addView(textLine(file.name, 12f, true, "#0F172A"))
                    info.addView(textLine(FileUtils.formatBytes(file.length()), 11f, false, "#64748B"))
                    row.addView(info)
                    row.addView(styledChipButton("ผูก") {
                        onLinkLocalFile(file, targetAccount)
                        showLocalPicker = false
                    })
                    linkCard.addView(row)
                }
            }
        }
        contentContainer.addView(linkCard)

        // Quick switch recent files
        sectionTitle("สลับไฟล์ Cloud ล่าสุด")
        val recentCard = cardLayout()
        if (recentFiles.isEmpty()) {
            recentCard.addView(textLine("ยังไม่มีประวัติไฟล์ที่เปิดผ่าน WPS Cloud Bridge", 12f, false, "#64748B"))
        } else {
            recentFiles.take(6).forEach { item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(if (item.syncStatus == SyncStatus.CONFLICT) "#FEF3C7" else "#F8FAFC"))
                        cornerRadius = dp(10).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        onClose()
                        onOpenTrackedFile(item)
                    }
                }
                row.addView(textLine(item.fileName, 13f, true, "#0F172A"))
                row.addView(
                    textLine(
                        "${item.provider.displayName} • ${statusLabel(item.syncStatus)}${if (item.isPinned) " • ปักหมุด" else ""}",
                        11f,
                        false,
                        statusColorHex(item.syncStatus)
                    )
                )
                recentCard.addView(row)
            }
        }
        contentContainer.addView(recentCard)

        // Recent 5 sync logs
        sectionTitle("ประวัติ Sync ล่าสุด")
        val logCard = cardLayout()
        if (recentLogs.isEmpty()) {
            logCard.addView(textLine("ยังไม่มีกิจกรรม Sync", 12f, false, "#64748B"))
        } else {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            recentLogs.take(5).forEach { log ->
                logCard.addView(
                    textLine(
                        "[${fmt.format(Date(log.timestamp))}] ${log.fileName}: ${log.message}",
                        11f,
                        false,
                        if (log.success) "#334155" else "#B91C1C"
                    ).apply { setPadding(0, dp(3), 0, dp(3)) }
                )
            }
        }
        contentContainer.addView(logCard)
    }

    private fun sectionTitle(text: String) {
        contentContainer.addView(
            textLine(text, 12f, true, "#475569").apply {
                setPadding(dp(2), dp(10), dp(2), dp(6))
            }
        )
    }

    private fun cardLayout(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.parseColor("#E2E8F0"))
        }
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) }
    }

    private fun textLine(value: String, sizeSp: Float, bold: Boolean, colorHex: String): TextView =
        TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(colorHex))
        }

    private fun primaryButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#2563EB"))
            cornerRadius = dp(10).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(40)
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun secondaryRowButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.parseColor("#1E293B"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#F1F5F9"))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor("#CBD5E1"))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(38)
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun styledChipButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#2563EB"))
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#EFF6FF"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#BFDBFE"))
        }
        setOnClickListener { onClick() }
    }

    private fun statusLabel(status: SyncStatus): String = when (status) {
        SyncStatus.SYNCED -> "ซิงค์แล้ว"
        SyncStatus.UPLOADING -> "กำลังอัปโหลด..."
        SyncStatus.PENDING_UPLOAD -> "รอซิงค์ (Offline)"
        SyncStatus.CONFLICT -> "Conflict ⚠"
        SyncStatus.ERROR -> "ผิดพลาด"
    }

    private fun statusColorHex(status: SyncStatus): String = when (status) {
        SyncStatus.SYNCED -> "#059669"
        SyncStatus.UPLOADING -> "#0284C7"
        SyncStatus.PENDING_UPLOAD -> "#64748B"
        SyncStatus.CONFLICT -> "#B45309"
        SyncStatus.ERROR -> "#B91C1C"
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
