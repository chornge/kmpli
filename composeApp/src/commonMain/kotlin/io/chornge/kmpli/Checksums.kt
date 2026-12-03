@file:Suppress("MagicNumber")

package io.chornge.kmpli

/** The SHA-256 a template is pinned to, of [archive]'s files rather than its bytes. */
internal expect fun archiveContentSha256(archive: ByteArray): String

internal object Sha256 {
    private val ROUND_CONSTANTS: IntArray = (
        "428a2f98 71374491 b5c0fbcf e9b5dba5 3956c25b 59f111f1 923f82a4 ab1c5ed5 " +
            "d807aa98 12835b01 243185be 550c7dc3 72be5d74 80deb1fe 9bdc06a7 c19bf174 " +
            "e49b69c1 efbe4786 0fc19dc6 240ca1cc 2de92c6f 4a7484aa 5cb0a9dc 76f988da " +
            "983e5152 a831c66d b00327c8 bf597fc7 c6e00bf3 d5a79147 06ca6351 14292967 " +
            "27b70a85 2e1b2138 4d2c6dfc 53380d13 650a7354 766a0abb 81c2c92e 92722c85 " +
            "a2bfe8a1 a81a664b c24b8b70 c76c51a3 d192e819 d6990624 f40e3585 106aa070 " +
            "19a4c116 1e376c08 2748774c 34b0bcb5 391c0cb3 4ed8aa4a 5b9cca4f 682e6ff3 " +
            "748f82ee 78a5636f 84c87814 8cc70208 90befffa a4506ceb bef9a3f7 c67178f2"
        ).split(' ').map { it.toLong(16).toInt() }.toIntArray()

    private val INITIAL_STATE: IntArray =
        "6a09e667 bb67ae85 3c6ef372 a54ff53a 510e527f 9b05688c 1f83d9ab 5be0cd19"
            .split(' ').map { it.toLong(16).toInt() }.toIntArray()

    fun hex(input: ByteArray): String = digest(input).toHex()

    fun digest(input: ByteArray): ByteArray {
        val state = INITIAL_STATE.copyOf()
        val paddedLength = (input.size + 9 + 63) / 64 * 64
        val padded = input.copyOf(paddedLength)
        padded[input.size] = 0x80.toByte()
        val bitLength = input.size.toLong() * 8
        for (i in 0 until 8) {
            padded[paddedLength - 1 - i] = (bitLength ushr (8 * i)).toByte()
        }

        val schedule = IntArray(64)
        for (block in 0 until paddedLength step 64) {
            compress(padded, block, schedule, state)
        }
        return ByteArray(32) { (state[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
    }

    private fun compress(data: ByteArray, offset: Int, w: IntArray, state: IntArray) {
        for (t in 0 until 16) {
            val i = offset + 4 * t
            w[t] = (data[i].toInt() and 0xff shl 24) or
                (data[i + 1].toInt() and 0xff shl 16) or
                (data[i + 2].toInt() and 0xff shl 8) or
                (data[i + 3].toInt() and 0xff)
        }
        for (t in 16 until 64) {
            val s0 = w[t - 15].rotateRight(7) xor w[t - 15].rotateRight(18) xor (w[t - 15] ushr 3)
            val s1 = w[t - 2].rotateRight(17) xor w[t - 2].rotateRight(19) xor (w[t - 2] ushr 10)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }

        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]
        for (t in 0 until 64) {
            val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val choice = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + choice + ROUND_CONSTANTS[t] + w[t]
            val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val majority = (a and b) xor (a and c) xor (b and c)
            h = g
            g = f
            f = e
            e = d + temp1
            d = c
            c = b
            b = a
            a = temp1 + s0 + majority
        }
        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
        state[4] += e
        state[5] += f
        state[6] += g
        state[7] += h
    }
}

internal object Crc32 {
    private val TABLE = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) 0xedb88320.toInt() xor (c ushr 1) else c ushr 1 }
        c
    }

    fun of(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = -1
        for (i in offset until offset + length) {
            crc = TABLE[(crc xor data[i].toInt()) and 0xff] xor (crc ushr 8)
        }
        return crc.inv()
    }
}

internal fun ByteArray.toHex(): String =
    joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
