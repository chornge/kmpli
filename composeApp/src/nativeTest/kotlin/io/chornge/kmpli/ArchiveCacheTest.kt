package io.chornge.kmpli

import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArchiveCacheTest {

    @Test
    fun whatIsWrittenCanBeReadBack() {
        val cache = ArchiveCache(freshTempDir("cache-roundtrip") / "cache")
        assertTrue(cache.write("abc.zip", byteArrayOf(1, 2, 3)))
        assertContentEquals(byteArrayOf(1, 2, 3), cache.read("abc.zip"))
    }

    @Test
    fun aWriteLeavesOnlyTheFinalFile() {
        val dir = freshTempDir("cache-atomic")
        ArchiveCache(dir).write("abc.zip", byteArrayOf(1))
        assertEquals(listOf("abc.zip"), fs.list(dir).map { it.name })
    }

    @Test
    fun aMissingEntryReadsAsNothing() {
        assertNull(ArchiveCache(freshTempDir("cache-miss")).read("nope.zip"))
    }

    @Test
    fun withoutADirectoryTheCacheIsDisabled() {
        val cache = ArchiveCache(null)
        assertFalse(cache.write("abc.zip", byteArrayOf(1)))
        assertNull(cache.read("abc.zip"))
    }

    @Test
    fun theDirectoryComesFromTheEnvironment() {
        val explicit = mapOf("KMPLI_CACHE_DIR" to "/custom", "HOME" to "/home/me")
        assertEquals("/custom".toPath(), ArchiveCache.defaultDirectory { explicit[it] })

        val fromHome = ArchiveCache.defaultDirectory { mapOf("HOME" to "/home/me")[it] }
        assertEquals(listOf("home", "me", ".kmpli", "cache"), fromHome?.segments)

        val fromProfile = ArchiveCache.defaultDirectory { mapOf("USERPROFILE" to "C:\\Users\\me")[it] }
        assertEquals(listOf(".kmpli", "cache"), fromProfile?.segments?.takeLast(2))

        assertNull(ArchiveCache.defaultDirectory { null })
    }
}
