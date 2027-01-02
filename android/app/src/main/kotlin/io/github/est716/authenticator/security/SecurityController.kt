package io.github.est716.authenticator.security

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock.elapsedRealtime
import android.provider.Settings
import io.github.est716.authenticator.R
import io.github.est716.authenticator.storage.VaultLock
import java.io.File
import java.util.concurrent.Executors
import javax.crypto.Cipher

internal class SecurityController(context: Context) : Application.ActivityLifecycleCallbacks {
    private val app = context.applicationContext as Application
    private val guard = checkNotNull(app.getSystemService(KeyguardManager::class.java))
    private val power = checkNotNull(app.getSystemService(PowerManager::class.java))
    private val prefs = app.getSharedPreferences("security", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val policy = LockPolicy()
    private val resumed = mutableSetOf<Activity>()
    @Volatile private var active = false
    @Volatile private var delay = prefs.getInt("delay", 0).takeIf { it in LockPolicy.delays } ?: 0
    @Volatile private var request: Request? = null
    val vault = VaultLock(app)
    var onLocked: (() -> Unit)? = null

    private class Request(
        val activity: Activity,
        val action: String,
        val callback: (Boolean) -> Unit,
    ) {
        val signal = CancellationSignal()
        var approved = false
        var cipher: Cipher? = null
        var committing = false
    }

    init {
        app.registerActivityLifecycleCallbacks(this)
        // SCREEN_OFF 為系統保護廣播。螢幕關閉不適用背景寬限時間。
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) lock()
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    fun foreground(): Boolean = active && power.isInteractive && !guard.isDeviceLocked

    fun allowed(): Boolean = foreground() && request == null &&
        (vault.unlocked() || !vault.enabled()) && foreground() && request == null

    fun status(): Map<String, Any> {
        val enabled = vault.enabled()
        return mapOf(
            "enabled" to enabled,
            "locked" to (enabled && !vault.unlocked()),
            "secure" to guard.isDeviceSecure,
            "delay" to delay,
            "automatic" to (Settings.Global.getInt(
                app.contentResolver, Settings.Global.AUTO_TIME, 0,
            ) == 1),
            // 僅供提示，無法可靠偵測經隱藏的 Root。
            "rooted" to (Build.TAGS?.contains("test-keys") == true ||
                listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/magisk")
                    .any { File(it).exists() }),
        )
    }

    fun setDelay(seconds: Int) {
        require(seconds in LockPolicy.delays)
        check(allowed())
        prefs.edit().putInt("delay", seconds).apply()
        delay = seconds
    }

    fun lock() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { lock() }
            return
        }
        val old = request
        request = null
        old?.signal?.cancel()
        vault.lock()
        old?.callback?.invoke(false)
        onLocked?.invoke()
    }

    fun authenticate(activity: Activity, action: String, callback: (Boolean) -> Unit) {
        if (request != null || activity !in resumed || !foreground() || !guard.isDeviceSecure ||
            action !in setOf("enable", "unlock", "disable", "export")
        ) {
            callback(false)
            return
        }
        // 驗證期間可能跳轉到系統 PIN 畫面，先撤銷既有工作階段，
        // 避免在背景逾時後取消提示仍沿用先前解鎖狀態。
        vault.lock()
        val task = Request(activity, action, callback)
        request = task
        worker.execute {
            val prepared = runCatching {
                check(request === task && foreground())
                val enabled = vault.enabled()
                if (action != "export" || enabled) {
                    check(enabled == (action != "enable"))
                    task.cipher = vault.prepare(action == "enable")
                }
            }.isSuccess
            main.post {
                if (request !== task) return@post
                if (!prepared || activity !in resumed || !foreground()) {
                    finish(task, false)
                } else {
                    runCatching { prompt(task) }.onFailure { finish(task, false) }
                }
            }
        }
    }

    private fun prompt(task: Request) {
        val title = when (task.action) {
            "enable" -> R.string.security_enable
            "disable" -> R.string.security_disable
            "export" -> R.string.security_export
            else -> R.string.security_unlock
        }
        val prompt = BiometricPrompt.Builder(task.activity)
            .setTitle(task.activity.getString(title))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
        val cipher = task.cipher
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                finish(task, false)
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (request !== task) return
                if (result.cryptoObject?.cipher !== cipher) {
                    finish(task, false)
                    return
                }
                task.approved = true
                commitWhenResumed(task)
                if (!task.committing) {
                    // 僅給系統認證畫面短暫交回前景的時間，避免下次啟動沿用授權。
                    main.postDelayed({
                        if (request === task && !task.committing) finish(task, false)
                    }, 2000L)
                }
            }
        }
        if (cipher == null) {
            check(task.action == "export")
            prompt.authenticate(task.signal, app.mainExecutor, callback)
        } else {
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher), task.signal, app.mainExecutor, callback)
        }
    }

    // 系統 PIN 畫面可能暫停甚至停止 Activity，僅在原 Activity 回到前景後使用授權。
    private fun commitWhenResumed(task: Request) {
        if (!task.approved) return
        val cipher = task.cipher
        if (task.committing || task.activity !in resumed || !foreground()) return
        task.committing = true
        worker.execute {
            val success = runCatching {
                check(request === task && foreground())
                if (cipher == null) {
                    check(task.action == "export" && guard.isDeviceSecure && !vault.enabled())
                } else {
                    vault.complete(cipher, task.action == "enable", task.action == "disable")
                }
            }.isSuccess
            main.post { finish(task, success) }
        }
    }

    private fun finish(task: Request, success: Boolean) {
        if (request !== task) return
        if (!success) vault.cancel()
        request = null
        if (!foreground() && policy.expired(elapsedRealtime(), delay)) {
            lock()
        } else if (!success && task.action != "enable") {
            onLocked?.invoke()
        }
        task.callback(success && foreground())
    }

    private val timeout = Runnable {
        if (request == null && policy.expired(elapsedRealtime(), delay)) lock()
    }

    override fun onActivityPreStarted(activity: Activity) {
        main.removeCallbacks(timeout)
        if (policy.started(activity, elapsedRealtime(), delay) && request == null) lock()
    }

    override fun onActivityPreResumed(activity: Activity) {
        resumed.add(activity)
        active = true
        if (guard.isDeviceLocked) lock()
        request?.let { commitWhenResumed(it) }
    }

    override fun onActivityPrePaused(activity: Activity) {
        resumed.remove(activity)
        active = resumed.isNotEmpty()
    }

    override fun onActivityStopped(activity: Activity) {
        if (!policy.stopped(activity, elapsedRealtime())) return
        if (delay == 0) timeout.run() else main.postDelayed(timeout, delay * 1000L)
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (request?.activity === activity) lock()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
