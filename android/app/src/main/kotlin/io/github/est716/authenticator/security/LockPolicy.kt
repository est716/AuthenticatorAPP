package io.github.est716.authenticator.security

/** 以最後一個 Activity 停止為背景起點，時間由 elapsedRealtime 提供。 */
internal class LockPolicy {
    private val visible = mutableSetOf<Any>()
    private var since: Long? = null

    fun started(owner: Any, now: Long, delay: Int): Boolean {
        val expired = expired(now, delay)
        visible.add(owner)
        since = null
        return expired
    }

    fun stopped(owner: Any, now: Long): Boolean {
        if (!visible.remove(owner) || visible.isNotEmpty()) return false
        since = now
        return true
    }

    fun expired(now: Long, delay: Int): Boolean =
        since?.let { now - it >= delay * 1000L } ?: false

    companion object {
        val delays = setOf(0, 15, 30, 60, 300)
    }
}
