package io.chornge.kmpli

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The probe is Linux-only behavior, so its gate is a parameter: these run on whichever host builds.
class PlatformNativeTest {

    private fun tempDir(name: String): String = freshTempDir(name).toString()

    private fun write(path: String, text: String) = path.toPath().writeText(text)

    @Test
    fun caProbeTakesTheFirstCandidateThatExists() {
        val dir = tempDir("ca-order")
        val missing = "$dir/absent.pem"
        val present = "$dir/present.pem"
        val alsoPresent = "$dir/also.pem"
        write(present, "cert")
        write(alsoPresent, "cert")

        val found = linuxCaFile(
            candidates = listOf(missing, present, alsoPresent),
            env = { null },
            onLinux = true
        )

        assertEquals(present, found, "the earliest existing candidate wins")
    }

    @Test
    fun caProbePrefersTheEnvironmentOverAnyCandidate() {
        val dir = tempDir("ca-env")
        val onDisk = "$dir/ondisk.pem"
        write(onDisk, "cert")

        val found = linuxCaFile(
            candidates = listOf(onDisk),
            env = { if (it == "CURL_CA_BUNDLE") "/custom/bundle.pem" else null },
            onLinux = true
        )

        assertEquals("/custom/bundle.pem", found, "CURL_CA_BUNDLE should win")
    }

    @Test
    fun caProbeFallsBackToSslCertFile() {
        val found = linuxCaFile(
            candidates = emptyList(),
            env = { if (it == "SSL_CERT_FILE") "/ssl/cert.pem" else null },
            onLinux = true
        )

        assertEquals("/ssl/cert.pem", found)
    }

    @Test
    fun caProbeIgnoresBlankEnvironmentValues() {
        val dir = tempDir("ca-blank")
        val onDisk = "$dir/ondisk.pem"
        write(onDisk, "cert")

        val found = linuxCaFile(candidates = listOf(onDisk), env = { "" }, onLinux = true)

        assertEquals(onDisk, found, "a blank variable should not shadow a real bundle")
    }

    @Test
    fun caProbeReturnsNothingWhenNoCandidateExists() {
        assertNull(linuxCaFile(candidates = listOf("/nope/absent.pem"), env = { null }, onLinux = true))
    }

    @Test
    fun caProbeIsSkippedOffLinux() {
        val dir = tempDir("ca-nonlinux")
        val onDisk = "$dir/ondisk.pem"
        write(onDisk, "cert")

        assertNull(
            linuxCaFile(candidates = listOf(onDisk), env = { null }, onLinux = false),
            "macOS and Windows resolve trust through the OS, so nothing should be returned"
        )
    }

    @Test
    fun aDownloadAtTheLimitIsKept() {
        val body = runBlocking { ByteReadChannel(ByteArray(MEGABYTE)).readAtMost(MEGABYTE.toLong(), "example.com") }
        assertEquals(MEGABYTE, body.size)
    }

    @Test
    fun aDownloadPastTheLimitIsStopped() {
        val failure = assertFailsWith<GenerationException> {
            runBlocking { ByteReadChannel(ByteArray(MEGABYTE + 1)).readAtMost(MEGABYTE.toLong(), "example.com") }
        }
        assertTrue(failure.message!!.startsWith("example.com sent more than 1 MB"), failure.message)
    }

    private companion object {
        const val MEGABYTE = 1024 * 1024
    }
}
