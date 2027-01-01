package io.github.est716.authenticator.totp

internal object Base32 {
    fun decode(input: String): ByteArray {
        val length = input.indexOf('=').let { if (it < 0) input.length else it }
        require(length > 0 && length % 8 in listOf(0, 2, 4, 5, 7))
        if (length != input.length) {
            require(input.length - length == 8 - length % 8 && length % 8 != 0)
            require((length until input.length).all { input[it] == '=' })
        }
        val output = ByteArray((length * 5L / 8).toInt())
        var bits = 0
        var buffer = 0
        var index = 0
        try {
            for (i in 0 until length) {
                val value = when (val c = input[i]) {
                    in 'A'..'Z' -> c - 'A'
                    in 'a'..'z' -> c - 'a'
                    in '2'..'7' -> c - '2' + 26
                    else -> throw IllegalArgumentException()
                }
                buffer = (buffer shl 5) or value
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    output[index++] = (buffer ushr bits).toByte()
                }
            }
            require(buffer and ((1 shl bits) - 1) == 0)
            return output
        } catch (error: IllegalArgumentException) {
            output.fill(0)
            throw error
        }
    }
}
