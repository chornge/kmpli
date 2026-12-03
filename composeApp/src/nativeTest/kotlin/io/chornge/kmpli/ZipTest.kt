package io.chornge.kmpli

import platform.posix.X_OK
import platform.posix.access
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZipTest {

    // Written by Python's zipfile with deflate: a directory, an executable gradlew, a source file,
    // an empty file and a symbolic link pointing two levels up.
    private val fixture = hex(
        "504b03041400000000000000215c0000000000000000000000000500000070726f6a2f504b0304140000000800000021" +
            "5cec5af4681c000000d60100000c00000070726f6a2f677261646c65775356d44fcaccd32fcee04a4dcec857c8ce2dc8" +
            "c94426478587a23000504b03041400000008000000215c98cd74b524000000220100000f00000070726f6a2f7372632f" +
            "4170702e6b742b484cce4e4c4f5548cecfd5cb4a2d492a4acccc2bd6cbce2d482c28e02a18952ce00200504b03041400" +
            "000008000000215c0000000002000000000000000e00000070726f6a2f656d7074792e7478740300504b030414000000" +
            "00000000215c404affb10d0000000d0000000900000070726f6a2f6c696e6b2e2e2f2e2e2f6f757473696465504b0102" +
            "14031400000000000000215c000000000000000000000000050000000000000000000000ed410000000070726f6a2f50" +
            "4b010214031400000008000000215cec5af4681c000000d60100000c0000000000000000000000ed812300000070726f" +
            "6a2f677261646c6577504b010214031400000008000000215c98cd74b524000000220100000f00000000000000000000" +
            "00a4816900000070726f6a2f7372632f4170702e6b74504b010214031400000008000000215c00000000020000000000" +
            "00000e0000000000000000000000a481ba00000070726f6a2f656d7074792e747874504b010214031400000000000000" +
            "215c404affb10d0000000d000000090000000000000000000000ffa1e800000070726f6a2f6c696e6b504b0506000000" +
            "00050005001d0100001c0100000000"
    )

    @Test
    fun deflatedAndStoredEntriesAreExtracted() {
        val dir = freshTempDir("zip-extract")
        Zip.extract(fixture, dir)

        assertEquals("#!/bin/sh\n" + "echo kmpli kmpli kmpli\n".repeat(20), (dir / "proj/gradlew").readText())
        assertEquals("package com.jetbrains.kmpapp\n".repeat(10), (dir / "proj/src/App.kt").readText())
        assertEquals("", (dir / "proj/empty.txt").readText())
    }

    @Test
    fun theExecutableBitSurvives() {
        if (isWindows()) return
        val dir = freshTempDir("zip-mode")
        Zip.extract(fixture, dir)

        assertEquals(0, access((dir / "proj/gradlew").toString(), X_OK), "gradlew must stay executable")
        assertFalse(access((dir / "proj/src/App.kt").toString(), X_OK) == 0, "sources must not become executable")
    }

    @Test
    fun symbolicLinksAreNeverCreated() {
        val dir = freshTempDir("zip-link")
        Zip.extract(fixture, dir)

        assertNull(fs.metadataOrNull(dir / "proj/link"), "a link entry must be skipped, not recreated")
    }

    @Test
    fun entriesThatClimbOutOfTheTargetAreRefused() {
        val root = freshTempDir("zip-slip")
        val target = root / "target"
        val evil = storedZip("proj/ok.txt" to "fine", "proj/../../escaped.txt" to "gotcha")

        assertFailsWith<GenerationException> { Zip.extract(evil, target) }
        assertFalse((root / "escaped.txt").exists(), "nothing may be written outside the target")
        assertFalse((target / "proj/ok.txt").exists(), "a bad archive must be refused before anything is written")
    }

    @Test
    fun unsafeEntryNamesAreRecognized() {
        assertNull(Zip.safeSegments("/etc/passwd"))
        assertNull(Zip.safeSegments("proj/../../x"))
        assertNull(Zip.safeSegments("proj\\..\\x"))
        assertNull(Zip.safeSegments("C:/Windows/x"))
        assertNull(Zip.safeSegments("proj/a\n0000  b"))
        assertEquals(listOf("proj", "src", "A.kt"), Zip.safeSegments("proj/./src//A.kt"))
        assertEquals(emptyList(), Zip.safeSegments("./"))
    }

    @Test
    fun aCorruptEntryIsReported() {
        val broken = fixture.copyOf()
        // Inside gradlew's compressed data.
        broken[90] = (broken[90].toInt() xor 0x5a).toByte()

        val dir = freshTempDir("zip-corrupt")
        val message = assertFailsWith<GenerationException> { Zip.extract(broken, dir) }.message!!
        assertTrue(message.contains("not a usable zip"), message)
    }

    @Test
    fun somethingThatIsNotAZipIsReported() {
        val html = "<html><body>Not Found</body></html>".encodeToByteArray()
        val message = assertFailsWith<GenerationException> { Zip.extract(html, freshTempDir("zip-html")) }.message!!
        assertTrue(message.contains("not a usable zip"), message)
    }

    @Test
    fun entryMetadataIsReadFromTheCentralDirectory() {
        val entries = Zip.entries(fixture).associateBy { it.name }

        assertTrue(entries.getValue("proj/").isDirectory)
        assertTrue(entries.getValue("proj/gradlew").isExecutable)
        assertTrue(entries.getValue("proj/link").isSymlink)
        assertFalse(entries.getValue("proj/src/App.kt").isExecutable)
        assertEquals(290, entries.getValue("proj/src/App.kt").size)
    }

    // --- content hash -----------------------------------------------------------------

    @Test
    fun theContentHashAgreesWithThePinScript() {
        // python3 scripts/template_pins.py hash, on the fixture above.
        assertEquals("5d4caccdb5557129eb5021290a55f382b6d2474420766eac0060988fde5ed3fe", Zip.contentSha256(fixture))
    }

    @Test
    fun theContentHashIsOfEachFileAndItsPath() {
        val manifest = "${Sha256.hex("1".encodeToByteArray())}  a.txt\n" +
            "${Sha256.hex("2".encodeToByteArray())}  src/b.kt\n"
        val zip = storedZip("proj/a.txt" to "1", "proj/src/b.kt" to "2")
        assertEquals(Sha256.hex(manifest.encodeToByteArray()), Zip.contentSha256(zip))
    }

    @Test
    fun theContentHashIgnoresEntryOrderAndTheTopLevelFolderName() {
        val zip = storedZip("proj/a.txt" to "1", "proj/b.txt" to "2")
        assertEquals(Zip.contentSha256(zip), Zip.contentSha256(storedZip("other/b.txt" to "2", "other/a.txt" to "1")))
    }

    @Test
    fun theContentHashLeavesOutDirectories() {
        val zip = storedZip("proj/a.txt" to "1")
        assertEquals(Zip.contentSha256(zip), Zip.contentSha256(storedZip("proj/" to "", "proj/a.txt" to "1")))
    }

    @Test
    fun aChangedFileChangesTheContentHash() {
        val zip = storedZip("proj/a.txt" to "1", "proj/b.txt" to "2")
        assertNotEquals(Zip.contentSha256(zip), Zip.contentSha256(storedZip("proj/a.txt" to "1", "proj/b.txt" to "3")))
    }

    @Test
    fun aRenamedFileChangesTheContentHash() {
        val zip = storedZip("proj/a.txt" to "1")
        assertNotEquals(Zip.contentSha256(zip), Zip.contentSha256(storedZip("proj/c.txt" to "1")))
    }

    @Test
    fun aPathAndContentSplitDifferentlyHashDifferently() {
        val zip = storedZip("proj/a" to "bc")
        assertNotEquals(Zip.contentSha256(zip), Zip.contentSha256(storedZip("proj/ab" to "c")))
    }

    @Test
    fun aFileOutsideATopLevelFolderIsRefused() {
        val message = assertFailsWith<GenerationException> { Zip.contentSha256(storedZip("a.txt" to "1")) }.message!!
        assertTrue(message.contains("top-level folder"), message)
    }

    // --- damaged archives --------------------------------------------------------------

    @Test
    fun storedSizesThatDisagreeAreReported() {
        val zip = storedZip("proj/a.txt" to "1")
        zip.putU32(zip.centralDirectory() + 24, 1000)

        val message = assertFailsWith<GenerationException> { Zip.contentSha256(zip) }.message!!
        assertTrue(message.contains("sizes recorded for proj/a.txt disagree"), message)
    }

    @Test
    fun offsetsNearTheIntegerLimitAreReported() {
        val central = storedZip("proj/a.txt" to "1")
        central.putU32(central.size - 6, Int.MAX_VALUE - 10L)
        assertFailsWith<GenerationException> { Zip.entries(central) }

        val local = storedZip("proj/a.txt" to "1")
        local.putU32(local.centralDirectory() + 42, Int.MAX_VALUE - 10L)
        assertFailsWith<GenerationException> { Zip.contentSha256(local) }
    }

    @Test
    fun damageAnywhereFailsOnlyAsADamagedArchive() {
        val truncated = fixture.indices.map { fixture.copyOf(it) }
        val overwritten = fixture.indices.flatMap { at ->
            listOf(0x00, 0xff).map { value -> fixture.copyOf().also { it[at] = value.toByte() } }
        }
        for ((index, zip) in (truncated + overwritten).withIndex()) {
            val failure = runCatching { Zip.entries(zip).forEach { Zip.read(zip, it) } }.exceptionOrNull()
            assertTrue(failure == null || failure is GenerationException, "damaged copy $index: $failure")
        }
    }

    private fun ByteArray.centralDirectory(): Int = (0..3).sumOf { (this[size - 6 + it].toInt() and 0xff) shl (8 * it) }

    private fun ByteArray.putU32(at: Int, value: Long) = repeat(4) { this[at + it] = (value ushr (8 * it)).toByte() }
}
