package io.github.est716.authenticator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.provider.Settings
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.github.est716.authenticator.account.AccountService
import io.github.est716.authenticator.entry.EntryActivity
import io.github.est716.authenticator.security.SensitiveClipboard
import io.github.est716.authenticator.totp.Snapshot
import io.github.est716.authenticator.transfer.TransferActivity
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : FlutterActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val security get() = (application as AuthenticatorApplication).security
    private val accounts by lazy { AccountService(security.vault.store()) }
    private var generation = 0
    private val invalidate: () -> Unit = {
        generation++
        channel?.invokeMethod("securityChanged", null)
    }
    private val timeChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = invalidate()
    }
    private val prefs by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private var channel: MethodChannel? = null
    private var entry: MethodChannel.Result? = null
    @Volatile private var active = false

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        security.onLocked = invalidate
        registerReceiver(timeChanged, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
    }

    override fun onDestroy() {
        unregisterReceiver(timeChanged)
        if (security.onLocked === invalidate) security.onLocked = null
        super.onDestroy()
    }

    override fun onResume() {
        active = true
        super.onResume()
        entry?.success(null)
        entry = null
    }

    override fun onPause() {
        generation++
        active = false
        super.onPause()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        channel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "io.github.est716.authenticator/platform",
        ).apply { setMethodCallHandler(::handle) }
    }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        if (call.method == "getPlatformInfo") {
            result.success(mapOf("apiLevel" to Build.VERSION.SDK_INT, "protocolVersion" to 1))
            return
        }
        if (!active || entry != null) {
            result.error("inactive", null, null)
            return
        }
        val epoch = generation
        when (call.method) {
            "authenticate" -> {
                val action = call.argument<String>("action")
                if (action !in setOf("enable", "disable", "unlock") || !security.foreground()) {
                    result.error("inactive", null, null)
                    return
                }
                security.authenticate(this, requireNotNull(action)) { success ->
                    result.success(success)
                }
                return
            }
            "lock" -> {
                security.lock()
                result.success(null)
                return
            }
            "openTimeSettings" -> {
                try {
                    startActivity(Intent(Settings.ACTION_DATE_SETTINGS))
                    result.success(null)
                } catch (_: Exception) {
                    result.error("settings", null, null)
                }
                return
            }
            "getSecurityStatus", "setLockDelay", "openManualEntry", "openAccountScanner",
            "getOtpSnapshot", "updateAccount", "deleteAccount", "reorderAccounts",
            "copyOtp", "setPreferences", "startTransfer" -> Unit
            else -> return result.notImplemented()
        }
        worker.execute {
            val response = runCatching {
                check(active && security.foreground())
                if (call.method == "getSecurityStatus") {
                    security.status()
                } else {
                    check(security.allowed())
                    execute(call)
                }
            }
            main.post {
                if (epoch != generation || !active || !security.foreground() || response.isFailure) {
                    result.error("unavailable", null, null)
                    return@post
                }
                val value = response.getOrNull()
                when {
                    value is Snapshot -> copy(value, result)
                    call.method in setOf("startTransfer", "openManualEntry", "openAccountScanner") -> {
                        try {
                            check(entry == null)
                            val target = if (call.method == "startTransfer") {
                                Intent(this, TransferActivity::class.java).putExtra(
                                    "export", requireNotNull(call.argument<Boolean>("export")),
                                )
                            } else {
                                Intent(this, EntryActivity::class.java)
                                    .putExtra("manual", call.method == "openManualEntry")
                            }
                            startActivity(target)
                            entry = result
                        } catch (_: Exception) {
                            result.error("entry", null, null)
                        }
                    }
                    else -> result.success(value)
                }
            }
        }
    }

    private fun execute(call: MethodCall): Any? {
        fun text(key: String) = requireNotNull(call.argument<String>(key))
        when (call.method) {
            "setLockDelay" -> security.setDelay(requireNotNull(call.argument<Int>("seconds")))
            "getOtpSnapshot" -> return mapOf(
                "items" to accounts.list(),
                "sort" to prefs.getString("sort", "az"),
                "hidden" to prefs.getBoolean("hidden", false),
            )
            "copyOtp" -> return accounts.code(text("id"))
            "deleteAccount" -> accounts.delete(text("id"))
            "updateAccount" -> accounts.rename(text("id"), text("issuer"), text("accountName"))
            "reorderAccounts" -> {
                accounts.reorder(requireNotNull(call.argument<List<String>>("ids")))
                check(prefs.edit().putString("sort", "custom").commit())
            }
            "setPreferences" -> {
                val sort = text("sort")
                require(sort in setOf("custom", "az", "za", "newest", "oldest"))
                val hidden = requireNotNull(call.argument<Boolean>("hidden"))
                check(prefs.edit().putString("sort", sort).putBoolean("hidden", hidden).commit())
            }
        }
        return null
    }

    private fun copy(snapshot: Snapshot, result: MethodChannel.Result) {
        val remaining = snapshot.validUntil - System.currentTimeMillis() / 1000
        if (remaining !in 1L..snapshot.period.toLong() || !hasWindowFocus()) {
            result.error("expired", null, null)
            return
        }
        val clipboard = applicationContext.getSystemService(ClipboardManager::class.java)
        val token = UUID.randomUUID().toString()
        val clip = SensitiveClipboard.create(snapshot.code, token)
        try {
            clipboard.setPrimaryClip(clip)
        } catch (_: RuntimeException) {
            result.error("clipboard", null, null)
            return
        }
        // 僅比對本次隨機識別碼，不在延遲工作保留驗證碼。
        main.postDelayed({
            try {
                if (SensitiveClipboard.matches(clipboard.primaryClipDescription, token)) {
                    clipboard.clearPrimaryClip()
                }
            } catch (_: SecurityException) {
                // Android 可能限制背景剪貼簿存取。
            }
        }, 30_000)
        result.success(remaining <= 5)
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        channel?.setMethodCallHandler(null)
        channel = null
        entry = null
        worker.shutdown()
        super.cleanUpFlutterEngine(flutterEngine)
    }
}
