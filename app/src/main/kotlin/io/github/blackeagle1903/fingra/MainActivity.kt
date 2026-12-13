package io.github.blackeagle1903.fingra

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import io.github.blackeagle1903.fingra.model.Document
import io.github.blackeagle1903.fingra.storage.DocumentCodec
import io.github.blackeagle1903.fingra.storage.NoteStore
import io.github.blackeagle1903.fingra.storage.Settings
import io.github.blackeagle1903.fingra.storage.StorageManager
import io.github.blackeagle1903.fingra.ui.DrawingView
import io.github.blackeagle1903.fingra.ui.EdgeHandle
import io.github.blackeagle1903.fingra.ui.ToolbarView
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Single screen of the app. Wires together the drawing surface, the toolbar and storage.
 *
 * Autosave rules:
 *  - a save is scheduled shortly after every change to the strokes;
 *  - pan/zoom changes are saved when the app leaves the foreground;
 *  - onPause/onStop always flush unsaved changes, so going to the background never loses work.
 */
class MainActivity : Activity(), DrawingView.Listener, ToolbarView.Callbacks {

    private lateinit var storage: StorageManager
    private lateinit var root: LinearLayout
    private lateinit var drawingView: DrawingView
    private lateinit var toolbar: ToolbarView
    private lateinit var handle: EdgeHandle
    private lateinit var content: FrameLayout
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView

    private var settings = Settings()
    private var settingsRoot: File? = null
    private var store: NoteStore? = null
    private var documentLoaded = false
    private var bannerKind = BANNER_NONE
    private var toolbarShown = true

    // Change tracking: unsaved changes exist while changeSeq != savedSeq.
    private var changeSeq = 0L
    private var savedSeq = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val saveRunnable = Runnable { saveAsync() }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = StorageManager(this)
        buildUi()
        refreshStorage()
    }

    override fun onResume() {
        super.onResume()
        // The SD card may have been removed or inserted while the app was in the background.
        refreshStorage()
    }

    override fun onPause() {
        super.onPause()
        drawingView.flushPendingStroke()
        saveNowBlocking()
    }

    override fun onStop() {
        super.onStop()
        saveNowBlocking()
    }

    override fun onDestroy() {
        super.onDestroy()
        saveNowBlocking()
        io.shutdown()
    }

    // ---------------------------------------------------------------- UI construction

    private fun buildUi() {
        drawingView = DrawingView(this)
        drawingView.listener = this
        toolbar = ToolbarView(this, this)
        handle = EdgeHandle(this).apply { setOnClickListener { showToolbar() } }

        bannerText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
        }
        val retry = Button(this).apply {
            setText(R.string.btn_retry)
            isAllCaps = false
            setOnClickListener { refreshStorage() }
        }
        val storageButton = Button(this).apply {
            setText(R.string.btn_storage)
            isAllCaps = false
            setOnClickListener { showStorageDialog() }
        }
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFFB71C1C.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            addView(bannerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(retry)
            addView(storageButton)
        }

        content = FrameLayout(this).apply {
            addView(
                drawingView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            addView(
                banner,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP
                )
            )
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ToolbarView.BACKGROUND)
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { v, insets ->
                // Keep content clear of the system bars on devices that draw edge-to-edge.
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
                insets
            }
        }
        placeToolbar()
        setContentView(root)
    }

    private fun placeToolbar() {
        (toolbar.parent as? ViewGroup)?.removeView(toolbar)
        (handle.parent as? ViewGroup)?.removeView(handle)
        root.removeAllViews()
        val width = dp(ToolbarView.WIDTH_DP)
        val side = if (settings.toolbarOnRight) Gravity.RIGHT else Gravity.LEFT
        val contentParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)

        if (settings.toolbarAutoHide) {
            // Overlay mode: the canvas keeps its size, so nothing jumps when the toolbar slides away.
            root.addView(content, contentParams)
            content.addView(toolbar, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, side))
            content.addView(
                handle,
                FrameLayout.LayoutParams(dp(HANDLE_WIDTH_DP), dp(HANDLE_HEIGHT_DP), side or Gravity.CENTER_VERTICAL)
            )
            handle.onRight = settings.toolbarOnRight
            banner.bringToFront()
            applyToolbarVisibility(animate = false)
        } else {
            // Docked mode: the toolbar sits beside the canvas and is always visible.
            toolbar.animate().cancel()
            toolbar.translationX = 0f
            toolbar.visibility = View.VISIBLE
            handle.visibility = View.GONE
            val toolbarParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT)
            if (settings.toolbarOnRight) {
                root.addView(content, contentParams)
                root.addView(toolbar, toolbarParams)
            } else {
                root.addView(toolbar, toolbarParams)
                root.addView(content, contentParams)
            }
        }
    }

    private fun showToolbar() {
        toolbarShown = true
        applyToolbarVisibility(animate = true)
    }

    private fun hideToolbar() {
        if (!settings.toolbarAutoHide || !toolbarShown) return
        toolbarShown = false
        applyToolbarVisibility(animate = true)
    }

    private fun applyToolbarVisibility(animate: Boolean) {
        if (!settings.toolbarAutoHide) return
        val w = if (toolbar.width > 0) toolbar.width.toFloat() else dp(ToolbarView.WIDTH_DP).toFloat()
        val hiddenX = if (settings.toolbarOnRight) w else -w
        toolbar.animate().cancel()
        if (toolbarShown) {
            toolbar.visibility = View.VISIBLE
            handle.visibility = View.GONE
            if (animate) toolbar.animate().translationX(0f).setDuration(ANIMATION_MS).start()
            else toolbar.translationX = 0f
        } else {
            handle.visibility = View.VISIBLE
            if (animate) {
                toolbar.animate().translationX(hiddenX).setDuration(ANIMATION_MS)
                    .withEndAction { if (!toolbarShown) toolbar.visibility = View.INVISIBLE }
                    .start()
            } else {
                toolbar.translationX = hiddenX
                toolbar.visibility = View.INVISIBLE
            }
        }
    }

    private fun applySettings() {
        drawingView.gridEnabled = settings.gridEnabled
        drawingView.palmRejection = settings.palmRejection
        drawingView.penWidthPx = settings.penWidthDp * resources.displayMetrics.density
        drawingView.smoothingAlpha = SMOOTHING_ALPHA[settings.smoothing.coerceIn(0, 2)]
        drawingView.penOffsetPx = PEN_OFFSET_DP[settings.penOffset.coerceIn(0, 2)] * resources.displayMetrics.density
        val color = settings.colorIndex.coerceIn(0, ToolbarView.COLORS.size - 1)
        drawingView.penColor = ToolbarView.COLORS[color]
        toolbar.setColorIndex(color)
        placeToolbar()
    }

    // ---------------------------------------------------------------- storage

    private fun refreshStorage() {
        when (val state = storage.resolve()) {
            is StorageManager.State.Ready -> onStorageReady(state)
            is StorageManager.State.Unavailable -> onStorageUnavailable(state)
        }
    }

    private fun onStorageReady(state: StorageManager.State.Ready) {
        store = NoteStore(state.root)
        if (settingsRoot != state.root) {
            settingsRoot = state.root
            settings = Settings().also { it.load(settingsFile(state.root)) }
            applySettings()
        }
        if (!documentLoaded) loadDocument()
        drawingView.inputEnabled = true
        if (bannerKind == BANNER_BLOCKED) hideBanner()
        if (changeSeq != savedSeq) scheduleSave(0)
    }

    private fun onStorageUnavailable(state: StorageManager.State.Unavailable) {
        store = null
        val reason = getString(state.reasonRes)
        if (!documentLoaded) {
            // Nothing has been loaded yet: drawing now could later overwrite the real note.
            drawingView.inputEnabled = false
            showBanner(BANNER_BLOCKED, getString(R.string.banner_blocked_fmt, reason))
        } else {
            showBanner(BANNER_SAVE_FAILED, getString(R.string.banner_save_failed_fmt, reason))
        }
    }

    private fun loadDocument() {
        val st = store ?: return
        val doc: Document = try {
            st.load() ?: Document()
        } catch (e: IOException) {
            Toast.makeText(this, R.string.load_failed, Toast.LENGTH_LONG).show()
            Document()
        }
        drawingView.document = doc
        documentLoaded = true
        onHistoryChanged()
    }

    private fun settingsFile(rootDir: File) = File(rootDir, "config/settings.properties")

    private fun persistSettings() {
        val dir = settingsRoot ?: return
        try {
            settings.save(settingsFile(dir))
        } catch (e: IOException) {
            // Settings are a convenience; a failure must never interrupt drawing.
        }
    }

    private fun switchMode(mode: StorageManager.Mode) {
        storage.mode = mode
        settingsRoot = null
        // The drawing currently on screen is written to the new location.
        if (documentLoaded) changeSeq++
        refreshStorage()
    }

    // ---------------------------------------------------------------- autosave

    override fun onDocumentChanged() {
        changeSeq++
        scheduleSave(SAVE_DELAY_MS)
    }

    override fun onViewChanged() {
        // Saved when the app leaves the foreground; no timed write for pan/zoom (less SD wear).
        changeSeq++
    }

    override fun onHistoryChanged() {
        toolbar.setHistoryState(drawingView.document.canUndo, drawingView.document.canRedo)
    }

    override fun onDrawStarted() = hideToolbar()

    override fun onZoomChanged(percent: Int) = toolbar.setZoomPercent(percent)

    private fun scheduleSave(delayMs: Long) {
        mainHandler.removeCallbacks(saveRunnable)
        mainHandler.postDelayed(saveRunnable, delayMs)
    }

    private fun saveAsync() {
        val st = store
        if (st == null) {
            refreshStorage()
            return
        }
        if (!documentLoaded || changeSeq == savedSeq) return
        val seq = changeSeq
        val bytes = DocumentCodec.encode(drawingView.document)
        io.execute {
            try {
                st.write(bytes)
                mainHandler.post { onSaved(seq) }
            } catch (e: Exception) {
                mainHandler.post { onSaveFailed(e) }
            }
        }
    }

    /** Synchronous save used when the app is going away. Small files, so this is quick. */
    private fun saveNowBlocking() {
        mainHandler.removeCallbacks(saveRunnable)
        val st = store ?: return
        if (!documentLoaded || changeSeq == savedSeq) return
        val seq = changeSeq
        val bytes = DocumentCodec.encode(drawingView.document)
        val result = try {
            io.submit(Callable { try { st.write(bytes); true } catch (e: Exception) { false } })
                .get(3, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        }
        if (result) savedSeq = max(savedSeq, seq)
    }

    private fun onSaved(seq: Long) {
        savedSeq = max(savedSeq, seq)
        if (bannerKind == BANNER_SAVE_FAILED) hideBanner()
    }

    private fun onSaveFailed(e: Exception) {
        val reason = e.message ?: e.javaClass.simpleName
        showBanner(BANNER_SAVE_FAILED, getString(R.string.banner_save_failed_fmt, reason))
        // Keep trying: the card may be re-inserted.
        scheduleSave(RETRY_DELAY_MS)
    }

    // ---------------------------------------------------------------- banner

    private fun showBanner(kind: Int, text: String) {
        bannerKind = kind
        bannerText.text = text
        banner.visibility = View.VISIBLE
    }

    private fun hideBanner() {
        bannerKind = BANNER_NONE
        banner.visibility = View.GONE
    }

    // ---------------------------------------------------------------- toolbar callbacks

    override fun onToolSelected(tool: DrawingView.Tool) {
        drawingView.tool = tool
        toolbar.setTool(tool)
    }

    override fun onColorSelected(index: Int) {
        settings.colorIndex = index
        drawingView.penColor = ToolbarView.COLORS[index]
        toolbar.setColorIndex(index)
        onToolSelected(DrawingView.Tool.PEN)
        persistSettings()
    }

    override fun onSizeClicked() = showSizeDialog()

    override fun onUndo() = drawingView.undo()

    override fun onRedo() = drawingView.redo()

    override fun onFit() = drawingView.fitToContent()

    override fun onZoomCycle() {
        val current = drawingView.currentScale()
        val next = ZOOM_PRESETS.firstOrNull { it > current * 1.02f } ?: ZOOM_PRESETS[0]
        drawingView.zoomTo(next)
    }

    override fun onMenu() = showMenu()

    // ---------------------------------------------------------------- dialogs

    private fun showMenu() {
        val levels = arrayOf(R.string.level_off, R.string.level_light, R.string.level_strong)
        val offsets = arrayOf(R.string.level_off, R.string.offset_small, R.string.offset_large)
        val items = arrayOf(
            getString(R.string.menu_clear),
            getString(if (settings.toolbarOnRight) R.string.menu_toolbar_left else R.string.menu_toolbar_right),
            getString(if (settings.toolbarAutoHide) R.string.menu_autohide_is_on else R.string.menu_autohide_is_off),
            getString(if (settings.gridEnabled) R.string.menu_grid_is_on else R.string.menu_grid_is_off),
            getString(if (settings.palmRejection) R.string.menu_palm_is_on else R.string.menu_palm_is_off),
            getString(R.string.menu_smoothing_fmt, getString(levels[settings.smoothing.coerceIn(0, 2)])),
            getString(R.string.menu_offset_fmt, getString(offsets[settings.penOffset.coerceIn(0, 2)])),
            getString(R.string.menu_storage),
            getString(R.string.menu_about)
        )
        AlertDialog.Builder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> confirmClear()
                    1 -> {
                        settings.toolbarOnRight = !settings.toolbarOnRight
                        placeToolbar()
                        persistSettings()
                    }
                    2 -> {
                        settings.toolbarAutoHide = !settings.toolbarAutoHide
                        toolbarShown = true
                        placeToolbar()
                        persistSettings()
                    }
                    3 -> {
                        settings.gridEnabled = !settings.gridEnabled
                        drawingView.gridEnabled = settings.gridEnabled
                        persistSettings()
                    }
                    4 -> {
                        settings.palmRejection = !settings.palmRejection
                        drawingView.palmRejection = settings.palmRejection
                        persistSettings()
                    }
                    5 -> {
                        settings.smoothing = (settings.smoothing + 1) % 3
                        applySettings()
                        persistSettings()
                    }
                    6 -> {
                        settings.penOffset = (settings.penOffset + 1) % 3
                        applySettings()
                        persistSettings()
                    }
                    7 -> showStorageDialog()
                    8 -> showAbout()
                }
            }
            .show()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_clear_title)
            .setMessage(R.string.dialog_clear_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_clear) { _, _ -> drawingView.clearPage() }
            .show()
    }

    private fun showSizeDialog() {
        val density = resources.displayMetrics.density
        var widthDp = settings.penWidthDp
        val penColor = ToolbarView.COLORS[settings.colorIndex.coerceIn(0, ToolbarView.COLORS.size - 1)]

        val preview = object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                color = penColor
            }

            override fun onDraw(canvas: Canvas) {
                paint.strokeWidth = widthDp * density
                val inset = height.toFloat()
                canvas.drawLine(inset, height / 2f, width - inset, height / 2f, paint)
            }
        }
        val label = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            text = getString(R.string.size_value_fmt, widthDp)
        }
        val seekBar = SeekBar(this).apply {
            max = ((Settings.MAX_PEN_WIDTH_DP - Settings.MIN_PEN_WIDTH_DP) / WIDTH_STEP_DP).roundToInt()
            progress = ((widthDp - Settings.MIN_PEN_WIDTH_DP) / WIDTH_STEP_DP).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    widthDp = Settings.MIN_PEN_WIDTH_DP + value * WIDTH_STEP_DP
                    label.text = getString(R.string.size_value_fmt, widthDp)
                    preview.invalidate()
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(label)
            addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))
            addView(seekBar)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.size_title)
            .setView(layout)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_ok) { _, _ ->
                settings.penWidthDp = widthDp
                drawingView.penWidthPx = widthDp * density
                persistSettings()
            }
            .show()
    }

    private fun showStorageDialog() {
        val message = StringBuilder()
        when (val state = storage.resolve()) {
            is StorageManager.State.Ready -> {
                message.append(
                    getString(
                        if (state.mode == StorageManager.Mode.SD_CARD) R.string.storage_location_sd
                        else R.string.storage_location_internal
                    )
                ).append('\n')
                message.append(getString(R.string.storage_path_fmt, state.root.absolutePath)).append('\n')
                message.append(
                    getString(R.string.storage_free_fmt, Formatter.formatFileSize(this, state.root.usableSpace))
                )
            }
            is StorageManager.State.Unavailable ->
                message.append(getString(R.string.storage_unavailable_fmt, getString(state.reasonRes)))
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.storage_title)
            .setMessage(message.toString())
            .setNegativeButton(R.string.btn_close, null)
        if (storage.mode == StorageManager.Mode.INTERNAL) {
            builder.setPositiveButton(R.string.btn_use_sd) { _, _ -> confirmSwitch(StorageManager.Mode.SD_CARD) }
        } else {
            builder.setPositiveButton(R.string.btn_use_internal) { _, _ -> confirmSwitch(StorageManager.Mode.INTERNAL) }
        }
        builder.show()
    }

    private fun confirmSwitch(target: StorageManager.Mode) {
        val internal = target == StorageManager.Mode.INTERNAL
        AlertDialog.Builder(this)
            .setTitle(if (internal) R.string.internal_warn_title else R.string.sd_switch_title)
            .setMessage(if (internal) R.string.internal_warn_message else R.string.sd_switch_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_continue) { _, _ -> switchMode(target) }
            .show()
    }

    private fun showAbout() {
        val version = try {
            @Suppress("DEPRECATION") // The replacement overload needs API 33; minSdk is 26.
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.about_message_fmt, version))
            .setPositiveButton(R.string.btn_ok, null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val SAVE_DELAY_MS = 1200L
        const val RETRY_DELAY_MS = 15_000L
        const val WIDTH_STEP_DP = 0.25f
        const val ANIMATION_MS = 160L
        const val HANDLE_WIDTH_DP = 30
        const val HANDLE_HEIGHT_DP = 110
        val ZOOM_PRESETS = floatArrayOf(1f, 1.5f, 2f, 3f)
        val SMOOTHING_ALPHA = floatArrayOf(1f, 0.5f, 0.25f)
        val PEN_OFFSET_DP = floatArrayOf(0f, 20f, 40f)
        const val BANNER_NONE = 0
        const val BANNER_BLOCKED = 1
        const val BANNER_SAVE_FAILED = 2
    }
}
