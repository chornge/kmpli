package io.chornge.kmpli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import platform.posix.getenv
import platform.posix.getpid

internal class ArchiveCache(val directory: Path?, private val fileSystem: FileSystem = FileSystem.SYSTEM) {

    fun read(key: String): ByteArray? {
        val file = directory?.div(key) ?: return null
        return try {
            fileSystem.read(file) { readByteArray() }
        } catch (_: IOException) {
            null
        }
    }

    // Written beside the final name and renamed, so a reader never sees a partial archive.
    fun write(key: String, bytes: ByteArray): Boolean {
        val dir = directory ?: return false
        val partial = dir / "$key.${getpid()}.partial"
        return try {
            fileSystem.createDirectories(dir)
            fileSystem.write(partial) { write(bytes) }
            fileSystem.atomicMove(partial, dir / key)
            true
        } catch (_: IOException) {
            runCatching { fileSystem.delete(partial) }
            false
        }
    }

    companion object {
        @OptIn(ExperimentalForeignApi::class)
        fun defaultDirectory(env: (String) -> String? = { getenv(it)?.toKString() }): Path? {
            env("KMPLI_CACHE_DIR")?.takeIf { it.isNotBlank() }?.let { return it.toPath() }
            val home = listOf("HOME", "USERPROFILE")
                .firstNotNullOfOrNull { name -> env(name)?.takeIf { it.isNotBlank() } }
            return home?.toPath()?.div(".kmpli")?.div("cache")
        }
    }
}
