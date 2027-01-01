package io.github.est716.authenticator.account

import io.github.est716.authenticator.storage.AccountStore
import io.github.est716.authenticator.storage.VaultFile
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountServiceTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val file = object : VaultFile {
        var data: ByteArray? = null
        override fun read() = data?.copyOf()
        override fun replace(bytes: ByteArray) {
            data = bytes.copyOf()
        }
    }
    private val service = AccountService(AccountStore(file) { key })

    private fun fixture(index: Int, secret: Int = index, period: Int = 30) =
        Account("Example", "test$index", byteArrayOf(secret.toByte()), period = period)

    private fun add(index: Int): String = fixture(index).use {
        val decision = service.preview(it)
        assertEquals(Kind.ADD, decision.kind)
        service.confirm(it, decision)
        it.snapshot(0)
        it.id.toString()
    }

    @Test
    fun uriAndDisplayExposeOnlyRequiredFields() {
        AccountService.fromUri("otpauth://totp/Example:test?secret=MZXW6&digits=8&period=60").use {
            service.confirm(it, service.preview(it))
            val row = service.list().single()
            assertEquals(
                setOf("id", "issuer", "accountName", "createdAt", "period", "validUntil", "code"),
                row.keys,
            )
            assertEquals(60, row["period"])
            assertEquals("test", row["accountName"])
            val end = row["validUntil"] as Long
            assertTrue(it.snapshot(end - 1).code == row["code"])
            assertEquals(8, service.code(it.id.toString()).code.length)
        }
    }

    @Test
    fun renameReorderAndDeletePreserveIdentityAndRejectInvalidRequests() {
        val first = add(1)
        val second = add(2)
        service.reorder(listOf(second, first))
        service.rename(second, "New", "Name")
        assertThrows(IllegalArgumentException::class.java) { service.rename(second, "Example", "test1") }
        assertThrows(IllegalArgumentException::class.java) { service.reorder(listOf(first, first)) }
        assertThrows(IllegalArgumentException::class.java) { service.reorder(listOf(first)) }
        val rows = service.list()
        assertEquals(listOf(second, first), rows.map { it["id"] })
        assertEquals("New", rows.first()["issuer"])
        assertEquals("Name", rows.first()["accountName"])
        service.delete(second)
        assertEquals(first, service.list().single()["id"])
        assertThrows(NoSuchElementException::class.java) { service.code(second) }
    }

    @Test
    fun rejectDuplicateStaleAndSwappedCandidates() {
        val first = add(1)
        fixture(2, 1).use {
            val duplicate = service.preview(it)
            assertEquals(Kind.DUPLICATE, duplicate.kind)
            assertThrows(IllegalStateException::class.java) { service.confirm(it, duplicate) }
        }
        fixture(1, 2).use { replacement ->
            val decision = service.preview(replacement)
            fixture(1, 3).use {
                assertThrows(IllegalStateException::class.java) { service.confirm(it, decision) }
            }
            service.rename(first, "Example", "test1")
            assertThrows(IllegalStateException::class.java) { service.confirm(replacement, decision) }
        }
    }

    @Test
    fun conflictRequiresConfirmationAndReplacementKeepsPositionAtCapacity() {
        val first = add(1)
        fixture(2, 1, 60).use {
            val decision = service.preview(it)
            assertEquals(Kind.CONFLICT, decision.kind)
            assertEquals(1, service.list().size)
            service.confirm(it, decision)
        }
        (3..10).forEach { add(it) }
        fixture(11).use {
            val full = service.preview(it)
            assertEquals(Kind.FULL, full.kind)
            assertThrows(IllegalStateException::class.java) { service.confirm(it, full) }
        }
        val original = service.list().first()
        fixture(1, 11, 60).use {
            val decision = service.preview(it)
            assertEquals(Kind.REPLACE, decision.kind)
            service.confirm(it, decision)
        }
        val rows = service.list()
        assertEquals(10, rows.size)
        assertEquals(first, rows.first()["id"])
        assertEquals(original["createdAt"], rows.first()["createdAt"])
        assertEquals(60, rows.first()["period"])
    }
}
