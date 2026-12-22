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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
 * "เชื่อมไฟล์ในเครื่องกับคลาวด์" scanner for /sdcard/PCEngine/Documents/, and recent 5 Sync Logs.
 */
@SuppressLint("ViewConstructor")
class SlideOverDrawerView(
    context: Context,
    dark: Boolean,
    private val onClose: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onForceSync: (TrackedFileEntity) -> Unit,
    private val onResolveConflict: (TrackedFileEntity, ConflictResolutionChoice) -> Unit,
    private val onOpenTrackedFile: (TrackedFileEntity) -> Unit,
    private val onLinkLocalFile: (File, AccountEntity) -> Unit
) : FrameLayout(context) {

    private val palette = OverlayStyle(dark)
    private val contentContainer: LinearLayout
    private var showLocalPicker = false

    init {
        setBackgroundColor(Color.parseColor("#550F172A"))
        isFocusableInTouchMode = true
        setOnClickListener { onClose() }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(dp(410).coerceAtMost(resources.displayMetrics.widthPixels), LayoutParams.MATCH_PARENT, Gravity.END)
            background = GradientDrawable().apply {
                setColor(palette.canvas)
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

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            panel.setPadding(dp(16), dp(20) + bars.top, dp(16) + bars.right, dp(16) + bars.bottom)
            insets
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
            setText(th.gigabeat.wpscloudbridge.R.string.app_name)
            val mark = androidx.core.content.ContextCompat.getDrawable(context, th.gigabeat.wpscloudbridge.R.drawable.ic_launcher_foreground)
            mark?.setBounds(0, 0, dp(34), dp(34))
            setCompoundDrawables(mark, null, null, null)
            compoundDrawablePadding = dp(10)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.text)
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
        val openAppBtn = primaryButton("เปิดไฟล์ทั้งหมด") {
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
            card.addView(textLine(activeFile.fileName, 14f, true, palette.text))
            card.addView(
                textLine(
                    "${activeFile.provider.displayName} • ${activeFile.syncStatus.label}",
                    12f,
                    false,
                    palette.color(activeFile.syncStatus)
                )
            )
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            actions.addView(styledChipButton("ซิงก์ตอนนี้") { onForceSync(activeFile) })
            card.addView(actions)

            if (activeFile.syncStatus == SyncStatus.CONFLICT) {
                card.addView(textLine("ไฟล์บนคลาวด์มีการแก้ไขจากเครื่องอื่น", 12f, true, palette.warning).apply {
                    setPadding(0, dp(10), 0, dp(6))
                })
                card.addView(primaryButton("เก็บทั้งสองเวอร์ชัน (แนะนำ)") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.SAFE_COPY)
                })
                card.addView(secondaryRowButton("ใช้ไฟล์ในเครื่องเขียนทับคลาวด์") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.OVERWRITE_CLOUD)
                })
                card.addView(secondaryRowButton("ทิ้งการแก้ไขในเครื่องแล้วโหลดจากคลาวด์") {
                    onResolveConflict(activeFile, ConflictResolutionChoice.DOWNLOAD_REMOTE)
                })
            }
            contentContainer.addView(card)
        } else {
            val emptyCard = cardLayout()
            emptyCard.addView(textLine("ยังไม่มีไฟล์ Cloud ที่ถูกติดตามในรอบนี้", 12f, false, palette.secondary))
            contentContainer.addView(emptyCard)
        }

        // Link local file section
        sectionTitle("เชื่อมไฟล์ในเครื่องกับคลาวด์")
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
                linkCard.addView(textLine("ยังไม่ได้เชื่อมต่อบัญชี Cloud กรุณาเพิ่มบัญชีในแอปก่อน", 12f, false, palette.error))
            } else if (localUnlinkedFiles.isEmpty()) {
                linkCard.addView(textLine("ไม่พบไฟล์เอกสารล่าสุดใน /sdcard/PCEngine/Documents/", 12f, false, palette.secondary))
            } else {
                val targetAccount = accounts.first()
                linkCard.addView(
                    textLine("ปลายทาง: ${targetAccount.provider.displayName} (${targetAccount.email})", 11f, false, palette.secondary)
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
                    info.addView(textLine(file.name, 12f, true, palette.text))
                    info.addView(textLine(FileUtils.formatBytes(file.length()), 11f, false, palette.secondary))
                    row.addView(info)
                    row.addView(styledChipButton("เชื่อม") {
                        onLinkLocalFile(file, targetAccount)
                        showLocalPicker = false
                    })
                    linkCard.addView(row)
                }
            }
        }
        contentContainer.addView(linkCard)

        // Quick switch recent files
        sectionTitle("เปิดล่าสุด")
        val recentCard = cardLayout()
        if (recentFiles.isEmpty()) {
            recentCard.addView(textLine("ยังไม่มีประวัติไฟล์ที่เปิดผ่าน WPS Cloud Bridge", 12f, false, palette.secondary))
        } else {
            recentFiles.take(6).forEach { item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply {
                        setColor(if (item.syncStatus == SyncStatus.CONFLICT) palette.warningTint else palette.surface)
                        cornerRadius = dp(13).toFloat()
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
                row.addView(textLine(item.fileName, 13f, true, palette.text))
                row.addView(
                    textLine(
                        "${item.provider.displayName} • ${item.syncStatus.label}${if (item.isPinned) " • ปักหมุด" else ""}",
                        11f,
                        false,
                        palette.color(item.syncStatus)
                    )
                )
                recentCard.addView(row)
            }
        }
        contentContainer.addView(recentCard)

        // Recent 5 sync logs
        sectionTitle("ประวัติการซิงก์")
        val logCard = cardLayout()
        if (recentLogs.isEmpty()) {
            logCard.addView(textLine("ยังไม่มีกิจกรรม", 12f, false, palette.secondary))
        } else {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            recentLogs.take(5).forEach { log ->
                logCard.addView(
                    textLine(
                        "[${fmt.format(Date(log.timestamp))}] ${log.fileName}: ${log.message}",
                        11f,
                        false,
                        if (log.success) palette.secondary else palette.error
                    ).apply { setPadding(0, dp(3), 0, dp(3)) }
                )
            }
        }
        contentContainer.addView(logCard)
    }

    private fun sectionTitle(text: String) {
        contentContainer.addView(
            textLine(text, 15f, true, palette.text).apply {
                setPadding(dp(4), dp(17), dp(4), dp(10))
            }
        )
    }

    private fun cardLayout(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = dp(18).toFloat()
        }
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) }
    }

    private fun textLine(value: String, sizeSp: Float, bold: Boolean, color: Int): TextView =
        TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp + 2f)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextColor(color)
        }

    private fun primaryButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#0068E9"))
            cornerRadius = dp(24).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun secondaryRowButton(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(palette.blue)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = GradientDrawable().apply {
            setColor(palette.tint)
            cornerRadius = dp(24).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun styledChipButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(palette.blue)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = GradientDrawable().apply {
            setColor(palette.tint)
            cornerRadius = dp(24).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
