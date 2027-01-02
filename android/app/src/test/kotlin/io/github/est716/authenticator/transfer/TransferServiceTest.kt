package io.github.est716.authenticator.transfer

import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.scanner.QrDecoder
import io.github.est716.authenticator.storage.AccountStore
import io.github.est716.authenticator.storage.VaultFile
import java.nio.ByteBuffer
import javax.crypto.KeyGenerator
import org.junit.Assert.assertThrows
import org.junit.Test

class TransferServiceTest {
    private var time = 0L
    private var active = true
    private fun store(): AccountStore {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return AccountStore(object : VaultFile {
            var data: ByteArray? = null
            override fun read() = data?.copyOf()
            override fun replace(bytes: ByteArray) { data = bytes.copyOf() }
        }) { key }
    }

    private fun fixture(i: Int, seed: Int = i, period: Int = 60) =
        Account("測試", "example$i", ByteArray(32) { seed.toByte() }, digits = 8, period = period, sortOrder = i)

    private val old = store()
    private val target = store()
    private val source = TransferService(old, { time }) { active }
    private val destination = TransferService(target, { time }) { active }

    private fun scan(text: String): String {
        val matrix = TransferQr.matrix(text)
        val width = matrix.width * 4
        val pixels = ByteArray(width * width) {
            if (matrix[it % width / 4, it / width / 4]) 0 else -1
        }
        return checkNotNull(QrDecoder.decode(ByteBuffer.wrap(pixels), width, width, width))
    }

    private fun transfer(vararg indices: Int): Incoming {
        val receiver = destination.receive()
        return receiver.open(source.sender(receiver.qr).send(indices.toList()).qr)
    }

    @Test fun tenAccountsThroughBothQrImages() {
        old.update { List(10) { fixture(it) } }
        val receiver = destination.receive()
        val sender = source.sender(scan(receiver.qr))
        check(sender.fingerprint == receiver.fingerprint)
        val sent = sender.send(sender.rows.indices.toList())
        val incoming = receiver.open(scan(sent.qr))
        check(incoming.confirmation == sent.confirmation && incoming.remaining == 10)
        incoming.commit(incoming.rows.indices.toList())
        val originals = old.read()
        val imported = target.read()
        try {
            check(originals.size == 10 && imported.size == 10)
            originals.zip(imported).forEach { (a, b) ->
                check(a.id != b.id && a.snapshot(90).code == b.snapshot(90).code)
                check(b.digits == 8 && b.period == 60)
            }
        } finally {
            (originals + imported).forEach { it.close() }
        }
        assertThrows(Exception::class.java) { receiver.open(sent.qr) }
        assertThrows(Exception::class.java) { incoming.commit(listOf(0)) }
        assertThrows(Exception::class.java) { sender.send(listOf(0)) }
    }

    @Test fun tamperAndWrongSessionConsumeReceiver() {
        old.update { listOf(fixture(0)) }
        val receiver = destination.receive()
        val sent = source.sender(receiver.qr).send(listOf(0))
        val bytes = TransferQr.bytes(sent.qr)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { destination.receive().open(sent.qr) }
        assertThrows(Exception::class.java) { receiver.open(TransferQr.text(bytes)) }
        assertThrows(Exception::class.java) { receiver.open(sent.qr) }
        check(target.read().isEmpty())
    }

    @Test fun expiryCancellationAndChangedTargetAbort() {
        old.update { listOf(fixture(0)) }
        val expired = transfer(0)
        time = 120000
        assertThrows(Exception::class.java) { expired.commit(listOf(0)) }
        val cancelled = transfer(0)
        active = false
        assertThrows(Exception::class.java) { cancelled.commit(listOf(0)) }
        active = true
        val stale = transfer(0)
        target.update { listOf(fixture(1)) }
        assertThrows(Exception::class.java) { stale.commit(listOf(0)) }
        target.read().single().use { check(it.accountName == "example1") }
    }

    @Test fun duplicateConflictAndCapacity() {
        old.update { listOf(fixture(10, 1), fixture(11, 2, 30), fixture(12)) }
        target.update { List(9) { fixture(it) } }
        val incoming = transfer(0, 1, 2)
        check(incoming.remaining == 1 && incoming.rows[0].duplicate && incoming.rows[1].conflict)
        assertThrows(Exception::class.java) { incoming.commit(listOf(1, 2)) }
        assertThrows(Exception::class.java) { transfer(0).commit(listOf(0)) }
        transfer(1, 2).commit(listOf(1))
        val result = target.read()
        try { check(result.size == 10 && result.last().accountName == "example12") }
        finally { result.forEach { it.close() } }
    }

    @Test fun fullVaultReplacementPreservesIdentityAndOrder() {
        old.update { listOf(fixture(3, 23)) }
        target.update { List(10) { fixture(it) } }
        val before = target.read()
        val id = before[3].id
        before.forEach { it.close() }
        val incoming = transfer(0)
        check(incoming.remaining == 0 && incoming.rows.single().replace)
        incoming.commit(listOf(0))
        val after = target.read()
        try {
            val copy = after[3]
            check(after.size == 10 && copy.id == id && copy.sortOrder == 3)
            check(copy.withSecret { it.first().toInt() == 23 })
        } finally { after.forEach { it.close() } }
    }

    @Test fun cancelledAfterEncryptionDoesNotWrite() {
        assertThrows(Exception::class.java) {
            target.update(beforeCommit = { error("cancelled") }) { listOf(fixture(1)) }
        }
        check(target.read().isEmpty())
    }
}
