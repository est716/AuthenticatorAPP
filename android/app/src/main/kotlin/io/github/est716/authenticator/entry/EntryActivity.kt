package io.github.est716.authenticator.entry

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.core.view.WindowCompat
import io.github.est716.authenticator.R
import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.account.AccountService
import io.github.est716.authenticator.account.Decision
import io.github.est716.authenticator.account.Kind
import io.github.est716.authenticator.scanner.Scanner
import io.github.est716.authenticator.AuthenticatorApplication
import io.github.est716.authenticator.totp.Algorithm
import java.util.concurrent.Executors

class EntryActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val security get() = (application as AuthenticatorApplication).security
    private val service by lazy { AccountService(security.vault.store()) }
    private lateinit var root: FrameLayout
    private var scanner: Scanner? = null
    private var pending: Account? = null
    private var password: EditText? = null
    private val active get() = !isFinishing && !isDestroyed
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (active) {
            if (it) scan() else fallback(R.string.entry_denied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this).apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            setOnApplyWindowInsetsListener { view, insets ->
                val edges = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout(),
                )
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(root)
        when {
            intent.getBooleanExtra("manual", false) -> manual()
            checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> scan()
            savedInstanceState == null -> permission.launch(Manifest.permission.CAMERA)
            else -> fallback(R.string.entry_denied)
        }
    }

    private fun clear() {
        scanner?.stop()
        scanner = null
        pending?.close()
        pending = null
        password?.text?.clear()
        password = null
        root.removeAllViews()
    }

    override fun onResume() {
        super.onResume()
        root.visibility = View.INVISIBLE
        worker.execute {
            val allowed = runCatching { security.allowed() }.getOrDefault(false)
            runOnUiThread {
                if (active && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    if (allowed && security.foreground()) root.visibility = View.VISIBLE else finish()
                }
            }
        }
    }

    override fun onPause() {
        root.visibility = View.INVISIBLE
        super.onPause()
    }

    override fun onDestroy() {
        clear()
        worker.shutdown()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun page(title: Int): LinearLayout {
        clear()
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
        }
        root.addView(ScrollView(this).apply { addView(body) })
        body.label(getString(title), 24f)
        return body
    }

    private fun LinearLayout.label(value: String, size: Float = 16f) =
        TextView(this@EntryActivity).apply {
            text = value
            textSize = size
            setPadding(0, dp(10), 0, dp(8))
            this@label.addView(this, -1, -2)
        }

    private fun LinearLayout.action(title: Int, click: () -> Unit) =
        Button(this@EntryActivity).apply {
            setText(title)
            isAllCaps = false
            minHeight = dp(48)
            setOnClickListener { click() }
            this@action.addView(this, -1, -2)
        }

    private fun fallback(message: Int) = with(page(R.string.entry_scan)) {
        label(getString(message))
        action(R.string.entry_manual) { manual() }
        action(android.R.string.cancel) { finish() }
        Unit
    }

    private fun scan() {
        val body = page(R.string.entry_scan)
        val view = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        body.addView(view, -1, (resources.displayMetrics.heightPixels * 0.42).toInt())
        val torch = body.action(R.string.entry_light) {}
        body.action(R.string.entry_manual) { manual() }
        body.action(android.R.string.cancel) { finish() }
        try {
            scanner = Scanner(this, worker, { fallback(R.string.entry_camera_error) }) { text ->
                val account = try {
                    AccountService.fromUri(text)
                } catch (_: Exception) {
                    with(page(R.string.entry_invalid_qr)) {
                        action(R.string.entry_scan) { scan() }
                        action(R.string.entry_manual) { manual() }
                        action(android.R.string.cancel) { finish() }
                    }
                    return@Scanner
                }
                preview(account)
            }
            scanner?.start(view, torch)
        } catch (_: Exception) {
            fallback(R.string.entry_camera_error)
        }
    }

    private fun LinearLayout.field(title: Int, secret: Boolean = false) =
        EditText(this@EntryActivity).apply {
            id = View.generateViewId()
            isSingleLine = true
            hint = getString(title)
            inputType = InputType.TYPE_CLASS_TEXT or if (secret) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSaveEnabled = false
            filters = arrayOf(InputFilter.LengthFilter(4096))
            minHeight = dp(48)
            this@field.addView(this, -1, -2)
        }

    private fun LinearLayout.options(title: Int, values: List<String>): Spinner {
        val heading = label(getString(title))
        return Spinner(this@EntryActivity).apply {
            id = View.generateViewId()
            heading.labelFor = id
            isSaveEnabled = false
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, values)
            this@options.addView(this, -1, dp(48))
        }
    }

    private fun manual() {
        with(page(R.string.entry_manual)) {
            val issuer = field(R.string.entry_issuer)
            val name = field(R.string.entry_name)
            val secret = field(R.string.entry_secret, true)
            password = secret
            val settings = LinearLayout(this@EntryActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            action(R.string.entry_advanced) {
                settings.visibility = if (settings.visibility == View.GONE) View.VISIBLE else View.GONE
            }
            addView(settings, -1, -2)
            val algorithm = settings.options(R.string.entry_algorithm, Algorithm.values().map { it.name })
            val digits = settings.options(R.string.entry_digits, listOf("6", "8"))
            val period = settings.options(R.string.entry_period, listOf("30", "60"))
            val error = label("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
            action(R.string.entry_review) {
                val account = try {
                    manualAccount(
                        issuer.text.toString(), name.text.toString(), secret.text.toString(),
                        Algorithm.valueOf(algorithm.selectedItem.toString()),
                        digits.selectedItem.toString().toInt(), period.selectedItem.toString().toInt(),
                    )
                } catch (_: IllegalArgumentException) {
                    error.setText(R.string.entry_invalid)
                    return@action
                }
                window.insetsController?.hide(WindowInsets.Type.ime())
                preview(account)
            }
            action(android.R.string.cancel) { finish() }
        }
    }

    private fun storageError() {
        page(R.string.entry_unavailable).action(android.R.string.ok) { finish() }
    }

    private fun preview(account: Account) {
        page(R.string.entry_checking)
        worker.execute {
            val decision = try {
                check(security.allowed())
                service.preview(account)
            } catch (_: Exception) {
                account.close()
                runOnUiThread { if (active) storageError() }
                return@execute
            }
            runOnUiThread {
                if (!active) account.close() else review(account, decision)
            }
        }
    }

    private fun review(account: Account, decision: Decision) {
        val body = page(R.string.entry_review)
        val kind = decision.kind
        if (kind == Kind.DUPLICATE || kind == Kind.FULL) {
            account.close()
            body.label(getString(if (kind == Kind.FULL) R.string.entry_full else R.string.entry_duplicate))
            body.action(android.R.string.ok) { finish() }
            return
        }
        pending = account
        body.label(account.issuer, 22f)
        body.label(account.accountName)
        body.label(getString(R.string.entry_parameters, account.algorithm.name, account.digits, account.period))
        if (kind == Kind.CONFLICT) body.label(getString(R.string.entry_conflict))
        if (decision.replaces) body.label(getString(R.string.entry_replacement))
        body.action(if (decision.replaces) R.string.entry_replace else R.string.entry_add) {
            if (pending !== account) return@action
            pending = null
            page(R.string.entry_saving)
            worker.execute {
                val saved = try {
                    account.use {
                        check(security.allowed())
                        service.confirm(it, decision)
                    }
                    true
                } catch (_: Exception) {
                    false
                }
                runOnUiThread {
                    if (!active) return@runOnUiThread
                    if (saved) {
                        setResult(RESULT_OK)
                        finish()
                    } else {
                        storageError()
                    }
                }
            }
        }
        body.action(android.R.string.cancel) { finish() }
    }
}
