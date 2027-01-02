package io.github.est716.authenticator.security

import android.app.KeyguardManager
import android.content.ClipData
import android.content.Intent
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.est716.authenticator.AuthenticatorApplication
import io.github.est716.authenticator.entry.EntryActivity
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecurityDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val security get() = (context.applicationContext as AuthenticatorApplication).security

    private fun manualEntry(): ActivityScenario<EntryActivity> {
        val intent = Intent(context, EntryActivity::class.java)
            .putExtra("manual", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return ActivityScenario.launch<EntryActivity>(intent)
    }

    @Test
    fun manualEntryRemainsSecureAfterRecreation() {
        manualEntry().use { scenario ->
            fun checkWindow() {
                scenario.onActivity { activity ->
                    val flags = activity.window.attributes.flags
                    assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                }
            }
            checkWindow()
            scenario.moveToState(Lifecycle.State.CREATED)
            assertFalse(security.foreground())
            assertFalse(security.allowed())
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.recreate()
            checkWindow()
        }
    }

    @Test
    fun deviceWithoutScreenLockRejectsEnablingProtection() {
        // 僅在原本就沒有螢幕鎖的測試環境執行，不調整系統設定。
        assumeFalse(checkNotNull(context.getSystemService(KeyguardManager::class.java)).isDeviceSecure)
        val initial = security.status()
        assumeFalse(initial["enabled"] == true)
        assertEquals(false, initial["secure"])
        assertEquals(false, initial["enabled"])
        val responses = LinkedBlockingQueue<Boolean>()
        manualEntry().use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(security.foreground())
                security.authenticate(activity, "enable") { responses.offer(it) }
                security.authenticate(activity, "export") { responses.offer(it) }
            }
            assertEquals(false, responses.poll(10, TimeUnit.SECONDS))
            assertEquals(false, responses.poll(10, TimeUnit.SECONDS))
            assertEquals(false, security.status()["enabled"])
        }
    }

    @Test
    fun sensitiveClipCleanupIsScopedToTheOriginalCopy() {
        // 使用 Android 真實 ClipData，不碰使用者的系統剪貼簿。
        val token = UUID.randomUUID().toString()
        val clip = SensitiveClipboard.create("000000", token)
        val newer = SensitiveClipboard.create("000000", UUID.randomUUID().toString())
        val unrelated = ClipData.newPlainText("Other", "000000")
        assertTrue(clip.description.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
        assertTrue(clip.getItemAt(0).text.toString() == "000000")
        assertTrue(SensitiveClipboard.matches(clip.description, token))
        assertFalse(SensitiveClipboard.matches(newer.description, token))
        assertFalse(SensitiveClipboard.matches(unrelated.description, token))
        assertFalse(SensitiveClipboard.matches(null, token))
        assertFalse(SensitiveClipboard.matches(clip.description, ""))
    }
}
