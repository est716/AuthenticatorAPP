package io.github.est716.authenticator

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.est716.authenticator.entry.EntryActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryDeviceTest {
    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        if (this@walk is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).walk())
        }
    }

    @Test
    fun manualEntryRejectsBadInputWithoutOpeningCamera() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, EntryActivity::class.java)
            .putExtra("manual", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<EntryActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val window = activity.window
                assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                val views = window.decorView.walk()
                val fields = views.filterIsInstance<EditText>().toList()
                assertTrue(fields.size == 3 && fields.none { it.isSaveEnabled })
                fields[0].setText("Example")
                fields[1].setText("sample")
                fields[2].setText("!")
                views.filterIsInstance<Button>()
                    .single { it.text == activity.getString(R.string.entry_review) }.performClick()
                assertTrue(views.filterIsInstance<TextView>().any {
                    it.text == activity.getString(R.string.entry_invalid)
                })
            }
        }
    }
}
