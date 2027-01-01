package io.github.est716.authenticator.security

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle

internal object SensitiveClipboard {
    // API 30 起可使用相同鍵名，API 33 起由系統提供對應常數。
    private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
    private const val COPY_ID = "copyId"

    fun create(code: String, token: String): ClipData {
        require(token.isNotEmpty())
        return ClipData.newPlainText("Authenticator", code).apply {
            description.extras = PersistableBundle().apply {
                putBoolean(SENSITIVE, true)
                putString(COPY_ID, token)
            }
        }
    }

    // 延遲清除只看中繼資料，不讀取可能由其他應用程式寫入的剪貼簿本文。
    fun matches(description: ClipDescription?, token: String): Boolean {
        if (token.isEmpty()) return false
        return try {
            val extras = description?.extras ?: return false
            extras.getBoolean(SENSITIVE) && extras.getString(COPY_ID) == token
        } catch (_: RuntimeException) {
            false
        }
    }
}
