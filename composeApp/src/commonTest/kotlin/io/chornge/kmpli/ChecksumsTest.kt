package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals

class ChecksumsTest {

    private fun sha(text: String) = Sha256.hex(text.encodeToByteArray())

    @Test
    fun sha256_matchesTheFipsVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            sha("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq")
        )
    }

    @Test
    fun sha256_handlesAMillionBytes() {
        assertEquals(
            "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
            Sha256.hex(ByteArray(1_000_000) { 'a'.code.toByte() })
        )
    }

    // 55 and 56 bytes straddle the point where the length no longer fits in the first block,
    // and 63, 64 and 65 straddle the block size itself.
    @Test
    fun sha256_isCorrectAroundEveryPaddingBoundary() {
        val expected = mapOf(
            55 to "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            56 to "b35439a4ac6f0948b6d6f9e3c6af0f5f590ce20f1bde7090ef7970686ec6738a",
            63 to "7d3e74a05d7db15bce4ad9ec0658ea98e3f06eeecf16b4c6fff2da457ddc2f34",
            64 to "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            65 to "635361c48bb9eab14198e76ea8ab7f1a41685d6ad62aa9146d301d4f17eb0ae0",
            119 to "31eba51c313a5c08226adf18d4a359cfdfd8d2e816b13f4af952f7ea6584dcfb",
            120 to "2f3d335432c70b580af0e8e1b3674a7c020d683aa5f73aaaedfdc55af904c21c"
        )
        for ((length, hash) in expected) {
            assertEquals(hash, sha("a".repeat(length)), "length $length")
        }
    }

    @Test
    fun sha256_isStableForAKnownSentence() {
        assertEquals(
            "d7a8fbb307d7809469ca9abcb0082e4f8d5651e46d3cdb762d02d0bf37c9e592",
            sha("The quick brown fox jumps over the lazy dog")
        )
    }

    @Test
    fun crc32_matchesTheStandardCheckValues() {
        assertEquals(0, Crc32.of(ByteArray(0)))
        assertEquals(0xcbf43926.toInt(), Crc32.of("123456789".encodeToByteArray()))
        assertEquals(0x414fa339, Crc32.of("The quick brown fox jumps over the lazy dog".encodeToByteArray()))
    }

    @Test
    fun crc32_coversOnlyTheRequestedRange() {
        val data = "xx123456789yy".encodeToByteArray()
        assertEquals(0xcbf43926.toInt(), Crc32.of(data, offset = 2, length = 9))
    }

    @Test
    fun toHex_padsEveryByteToTwoDigits() {
        assertEquals("00010aff", byteArrayOf(0, 1, 10, -1).toHex())
    }
}
