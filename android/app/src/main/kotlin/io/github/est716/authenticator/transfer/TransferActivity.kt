package io.github.est716.authenticator.transfer

import android.Manifest
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock.elapsedRealtime
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import com.google.zxing.common.BitMatrix
import io.github.est716.authenticator.AuthenticatorApplication
import io.github.est716.authenticator.R
import io.github.est716.authenticator.scanner.Scanner
import java.io.Closeable
import java.util.concurrent.Executors

class TransferActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val security get() = (application as AuthenticatorApplication).security
    private val exporting by lazy { intent.getBooleanExtra("export", false) }
    private val titleId get() = if (exporting) R.string.transfer_export else R.string.transfer_import
    private val secure get() = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    private val service by lazy { TransferService(security.vault.store()) { live() && security.allowed() } }

    // 暫存金鑰和帳號由單一工作執行緒管理，結束時排在進行中的作業後清除。
    private var session: Closeable? = null
    @Volatile private var ended = false
    @Volatile private var deadline = Long.MAX_VALUE
    private var started = false
    private var requesting = false
    private var authenticating = false
    private var saving = false
    private var replacement: AlertDialog? = null
    private var scanner: Scanner? = null
    private var matrix: BitMatrix? = null
    private lateinit var root: FrameLayout
    private lateinit var timer: TextView

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            finish()
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        requesting = false
        if (!granted) {
            complete(R.string.transfer_permission)
        } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            begin()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this).apply {
            isSaveFromParentEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { if (!saving) finish() }
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        when {
            savedInstanceState != null -> finish()
            exporting && !secure -> complete(R.string.transfer_secure)
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED -> {
                requesting = true
                permission.launch(Manifest.permission.CAMERA)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        root.visibility = View.VISIBLE
        begin()
    }

    private fun begin() {
        if (requesting || ended || authenticating || saving || isFinishing) return
        if (!live() || !security.foreground()) {
            finish()
        } else if (!started) {
            started = true
            deadline = elapsedRealtime() + 120_000L
            if (exporting) {
                runWork({ Unit }) { scanRequest() }
            } else {
                runWork({
                    val receiver = service.receive()
                    session = receiver
                    receiver to TransferQr.matrix(receiver.qr)
                }, discard = { it.second.clear() }) { (receiver, code) -> showRequest(receiver, code) }
            }
            tick()
        }
    }

    override fun onPause() {
        replacement?.dismiss()
        root.visibility = View.INVISIBLE
        super.onPause()
    }

    override fun onStop() {
        if (!authenticating && !requesting) finish()
        super.onStop()
    }

    override fun finish() {
        endSession()
        super.finish()
    }

    override fun onDestroy() {
        endSession()
        unregisterReceiver(screenOff)
        worker.shutdown()
        super.onDestroy()
    }

    private fun live() = !ended && elapsedRealtime() < deadline

    private fun endSession() {
        if (ended) return
        ended = true
        handler.removeCallbacksAndMessages(null)
        clearPage()
        worker.execute {
            session?.close()
            session = null
        }
    }

    private fun complete(message: Int) {
        if (ended) return
        endSession()
        val body = page()
        body.label(getString(message))
        body.button(R.string.transfer_done) { finish() }
    }

    private fun tick() {
        if (ended || saving) return
        val remaining = deadline - elapsedRealtime()
        if (remaining <= 0) {
            if (authenticating) finish() else complete(R.string.transfer_expired)
            return
        }
        timer.text = getString(R.string.transfer_seconds, (remaining + 999) / 1000)
        handler.postDelayed({ tick() }, minOf(remaining, 1000L))
    }

    private fun <T> runWork(
        task: () -> T,
        commit: Boolean = false,
        discard: (T) -> Unit = {},
        next: (T) -> Unit,
    ) {
        if (!live()) return complete(R.string.transfer_expired)
        saving = commit
        if (saving) handler.removeCallbacksAndMessages(null)
        page().label(getString(if (saving) R.string.transfer_saving else R.string.transfer_preparing))
        worker.execute {
            val result = runCatching {
                check(live() && security.allowed() && live())
                task()
            }
            runOnUiThread {
                saving = false
                val expired = !live() && !(commit && result.isSuccess)
                if (ended || expired || !security.foreground()) {
                    result.onSuccess(discard)
                    if (!ended) {
                        if (expired) complete(R.string.transfer_expired) else finish()
                    }
                    return@runOnUiThread
                }
                result.fold(next) {
                    complete(if (it is TransferTooLarge) R.string.transfer_oversize else R.string.transfer_error)
                }
            }
        }
    }

    private fun clearPage() {
        replacement?.dismiss()
        replacement = null
        scanner?.stop()
        scanner = null
        root.removeAllViews()
        matrix?.clear()
        matrix = null
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private fun page(): LinearLayout {
        clearPage()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        root.addView(column)
        column.label(getString(titleId), 23f)
        if (!ended && !saving) {
            timer = column.label("", 14f)
            timer.text = getString(R.string.transfer_seconds, (deadline - elapsedRealtime() + 999) / 1000)
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (!ended && !saving) column.button(android.R.string.cancel) { finish() }
        return body
    }

    private fun LinearLayout.label(value: String, size: Float = 16f) =
        TextView(this@TransferActivity).apply {
            text = value
            textSize = size
            setPadding(0, dp(6), 0, dp(6))
            this@label.addView(this, -1, -2)
        }

    private fun LinearLayout.button(title: Int, click: () -> Unit) =
        Button(this@TransferActivity).apply {
            setText(title)
            minHeight = dp(48)
            isAllCaps = false
            setOnClickListener { if (isAttachedToWindow) click() }
            this@button.addView(this, -1, -2)
        }

    private fun LinearLayout.check(value: String) =
        CheckBox(this@TransferActivity).apply {
            text = value
            isSaveEnabled = false
            minHeight = dp(48)
            this@check.addView(this, -1, -2)
        }

    private fun LinearLayout.comparison(title: Int, code: String) {
        label(getString(title))
        label(code, 21f).apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LTR
        }
    }

    private fun LinearLayout.qr(code: BitMatrix) {
        this@TransferActivity.matrix = code
        val view = object : View(this@TransferActivity) {
            private val ink = Paint().apply { color = Color.BLACK }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val side = MeasureSpec.getSize(widthMeasureSpec)
                setMeasuredDimension(side, side)
            }

            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(Color.WHITE)
                val scale = width / code.width
                if (scale < 1) {
                    post { if (this@TransferActivity.matrix === code) complete(R.string.transfer_oversize) }
                    return
                }
                val offset = ((width - scale * code.width) / 2).toFloat()
                canvas.translate(offset, offset)
                canvas.scale(scale.toFloat(), scale.toFloat())
                for (y in 0 until code.height) {
                    for (x in 0 until code.width) {
                        if (code[x, y]) canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, ink)
                    }
                }
            }
        }
        addView(view, -1, -2)
    }

    private fun scan(instruction: Int, detected: (String) -> Unit) {
        val body = page()
        body.label(getString(instruction))
        val preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        body.addView(preview, -1, (resources.displayMetrics.heightPixels * 0.46).toInt())
        val torch = body.button(R.string.entry_light) {}
        try {
            scanner = Scanner(this, worker, { complete(R.string.transfer_camera) }, detected)
            scanner?.start(preview, torch)
        } catch (_: Exception) {
            complete(R.string.transfer_camera)
        }
    }

    private fun scanRequest() {
        scan(R.string.transfer_scan_request) { text ->
            runWork({
                service.sender(text).also { session = it }
            }) { sender ->
                with(page()) {
                    comparison(R.string.transfer_fingerprint, sender.fingerprint)
                    label(getString(R.string.transfer_match))
                    val match = check(getString(R.string.transfer_matched))
                    val choose = button(R.string.transfer_select_action) {
                        choose(sender.rows, sender.rows.size, null) { indices -> authenticateExport(sender, indices) }
                    }
                    choose.isEnabled = false
                    match.setOnCheckedChangeListener { _, checked -> choose.isEnabled = checked }
                }
            }
        }
    }

    private fun authenticateExport(sender: Sender, indices: List<Int>) {
        if (!live()) return complete(R.string.transfer_expired)
        if (!secure) return complete(R.string.transfer_secure)
        page().label(getString(R.string.transfer_preparing))
        authenticating = true
        security.authenticate(this, "export") { ok ->
            authenticating = false
            if (ended) return@authenticate
            if (!ok || !secure || !security.foreground()) {
                complete(R.string.transfer_auth_error)
            } else {
                runWork({
                    val sent = sender.use { it.send(indices) }
                    session = null
                    sent.confirmation to TransferQr.matrix(sent.qr)
                }, discard = { it.second.clear() }) { (confirmation, code) ->
                    deadline = elapsedRealtime() + 60_000L
                    handler.removeCallbacksAndMessages(null)
                    with(page()) {
                        label(getString(R.string.transfer_response))
                        comparison(R.string.transfer_compare, confirmation)
                        qr(code)
                        val match = check(getString(R.string.transfer_confirmed))
                        val done = button(R.string.transfer_done) { finish() }
                        done.isEnabled = false
                        match.setOnCheckedChangeListener { _, checked -> done.isEnabled = checked }
                    }
                    tick()
                }
            }
        }
    }

    private fun showRequest(receiver: Receiver, code: BitMatrix) {
        with(page()) {
            label(getString(R.string.transfer_request))
            comparison(R.string.transfer_fingerprint, receiver.fingerprint)
            qr(code)
            val match = check(getString(R.string.transfer_matched))
            val proceed = button(R.string.transfer_scan) {
                scan(R.string.transfer_scan_response) { text ->
                    runWork({
                        receiver.use { it.open(text) }.also { session = it }
                    }) { incoming ->
                        choose(incoming.rows, incoming.remaining, incoming.confirmation) { indices ->
                            runWork({
                                incoming.commit(indices)
                            }, commit = true) {
                                setResult(RESULT_OK)
                                complete(R.string.transfer_success)
                            }
                        }
                    }
                }
            }
            proceed.isEnabled = false
            match.setOnCheckedChangeListener { _, checked -> proceed.isEnabled = checked }
        }
    }

    private fun confirmReplacement(rows: List<Row>, submit: () -> Unit) {
        if (!live()) return complete(R.string.transfer_expired)
        if (replacement != null || !security.foreground()) return
        val names = rows.joinToString("\n\n") { "${it.issuer}\n${it.accountName}" }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.transfer_replace_title)
            .setMessage(getString(R.string.transfer_replace_warning, names))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.transfer_replace_action) { current, _ ->
                if (replacement === current && security.foreground()) submit()
            }
            .create()
        replacement = dialog
        dialog.setOnDismissListener { if (replacement === it) replacement = null }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private fun choose(rows: List<Row>, capacity: Int, confirmation: String?, submit: (List<Int>) -> Unit) {
        if (rows.isEmpty()) return complete(R.string.transfer_none)
        val body = page()
        val match = if (confirmation != null) {
            body.comparison(R.string.transfer_compare, confirmation)
            body.label(getString(R.string.transfer_compare_hint))
            body.label(getString(R.string.transfer_capacity, capacity))
            body.check(getString(R.string.transfer_confirmed))
        } else {
            body.label(getString(R.string.transfer_select))
            null
        }
        val boxes = rows.map { row ->
            val status = when {
                row.duplicate -> getString(R.string.transfer_duplicate)
                row.replace -> getString(R.string.transfer_replace_label)
                row.conflict -> getString(R.string.transfer_conflict)
                else -> ""
            }
            body.check(listOf(row.issuer, row.accountName, status).filter { it.isNotEmpty() }.joinToString("\n"))
        }
        fun selected() = boxes.indices.filter { boxes[it].isChecked }
        val submitButton = body.button(if (exporting) R.string.transfer_verify else R.string.transfer_save) {
            val indices = selected()
            val replacements = indices.map { rows[it] }.filter { it.replace }
            if (replacements.isEmpty()) {
                submit(indices)
            } else {
                confirmReplacement(replacements) { submit(indices) }
            }
        }
        fun refresh() {
            val indices = selected()
            val added = indices.count { !rows[it].replace }
            boxes.forEachIndexed { i, box ->
                box.isEnabled = !rows[i].duplicate && (rows[i].replace || box.isChecked || added < capacity)
            }
            submitButton.isEnabled = indices.isNotEmpty() && added <= capacity && match?.isChecked != false
        }
        boxes.forEach { it.setOnCheckedChangeListener { _, _ -> refresh() } }
        match?.setOnCheckedChangeListener { _, _ -> refresh() }
        refresh()
    }
}
