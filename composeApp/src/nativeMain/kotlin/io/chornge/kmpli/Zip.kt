@file:Suppress("MagicNumber")
@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package io.chornge.kmpli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import okio.FileSystem
import okio.Path
import platform.posix.chmod
import platform.zlib.Z_FINISH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

internal actual fun archiveContentSha256(archive: ByteArray): String = Zip.contentSha256(archive)

internal object Zip {
    private const val END_OF_CENTRAL_DIRECTORY = 0x06054b50
    private const val CENTRAL_DIRECTORY_HEADER = 0x02014b50
    private const val LOCAL_FILE_HEADER = 0x04034b50
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val UNIX_HOST = 3
    private const val DEFLATE_WINDOW_BITS = 15

    // Every template is a few megabytes, so anything this large is a decompression bomb.
    const val MAX_EXTRACTED_BYTES = 512L * 1024 * 1024

    class Entry(val name: String, val size: Int, val unixMode: Int?, internal val header: Int) {
        val isDirectory: Boolean get() = name.endsWith("/") || unixMode?.let { it and 0xf000 == 0x4000 } == true
        val isSymlink: Boolean get() = unixMode?.let { it and 0xf000 == 0xa000 } == true
        val isExecutable: Boolean get() = unixMode?.let { it and 0x49 != 0 } == true
    }

    fun entries(zip: ByteArray): List<Entry> {
        val end = findEndOfCentralDirectory(zip)
        val count = zip.u16(end + 10)
        if (count == 0xffff) corrupt("zip64 is not supported")
        var at = zip.u32(end + 16).toSize("central directory offset")

        return List(count) {
            if (at > zip.size - 46 || zip.int32(at) != CENTRAL_DIRECTORY_HEADER) corrupt("bad central directory")
            if (zip.u16(at + 8) and 1 != 0) corrupt("encrypted entries are not supported")
            val nameLength = zip.u16(at + 28)
            if (at + 46 + nameLength > zip.size) corrupt("bad central directory")
            val madeByUnix = zip.u16(at + 4) ushr 8 == UNIX_HOST
            val entry = Entry(
                name = zip.decodeToString(at + 46, at + 46 + nameLength),
                size = zip.u32(at + 24).toSize("entry"),
                unixMode = if (madeByUnix) (zip.u32(at + 38) ushr 16).toInt() and 0xffff else null,
                header = at
            )
            at += 46 + nameLength + zip.u16(at + 30) + zip.u16(at + 32)
            entry
        }
    }

    fun read(zip: ByteArray, entry: Entry): ByteArray {
        val method = zip.u16(entry.header + 10)
        val crc = zip.int32(entry.header + 16)
        val compressedSize = zip.u32(entry.header + 20).toSize("entry")
        val local = zip.u32(entry.header + 42).toSize("entry offset")
        if (local > zip.size - 30 || zip.int32(local) != LOCAL_FILE_HEADER) corrupt("bad header for ${entry.name}")
        val start = local + 30 + zip.u16(local + 26) + zip.u16(local + 28)
        if (start.toLong() + compressedSize > zip.size) corrupt("${entry.name} is truncated")

        val data = when (method) {
            STORED -> if (entry.size == compressedSize) {
                zip.copyOfRange(start, start + entry.size)
            } else {
                corrupt("the sizes recorded for ${entry.name} disagree")
            }
            DEFLATED -> inflateRaw(zip, start, compressedSize, entry.size)
            else -> corrupt("${entry.name} uses unsupported compression method $method")
        }
        if (Crc32.of(data) != crc) corrupt("checksum mismatch in ${entry.name}")
        return data
    }

    fun safeSegments(name: String): List<String>? {
        val unsafe = name.startsWith("/") || name.any { it == '\\' || it == ':' || it == '\u0000' || it == '\n' }
        val segments = name.split('/').filter { it.isNotEmpty() && it != "." }
        return if (unsafe || ".." in segments) null else segments
    }

    /**
     * What a template is pinned to: the SHA-256 of the archive's files rather than of its bytes, so
     * a change in how GitHub builds archives leaves it unchanged. scripts/template_pins.py computes
     * the same value.
     *
     * Each regular file inside the archive's top-level folder contributes the line
     * `<SHA-256 of its content>  <path>\n`, with the path relative to that folder and joined with
     * '/'. The lines are sorted by the UTF-8 bytes of their paths, and the value is the SHA-256 of
     * all of them together. Directories and symbolic links, which [extract] never writes, are
     * left out.
     */
    fun contentSha256(zip: ByteArray): String {
        val files = entries(zip).filterNot { it.isDirectory || it.isSymlink }
        val total = files.sumOf { it.size.toLong() }
        if (total > MAX_EXTRACTED_BYTES) corrupt("it would expand to $total bytes")

        val lines = files.map { entry ->
            val segments = safeSegments(entry.name)
                ?: corrupt("entry '${entry.name}' would be written outside the project directory")
            if (segments.size < 2) corrupt("'${entry.name}' is not inside a top-level folder")
            val path = segments.drop(1).joinToString("/")
            path.encodeToByteArray() to "${Sha256.hex(read(zip, entry))}  $path\n"
        }
        val manifest = lines.sortedWith { a, b -> compareUnsigned(a.first, b.first) }.joinToString("") { it.second }
        return Sha256.hex(manifest.encodeToByteArray())
    }

    private fun compareUnsigned(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val order = (a[i].toInt() and 0xff).compareTo(b[i].toInt() and 0xff)
            if (order != 0) return order
        }
        return a.size.compareTo(b.size)
    }

    /**
     * Extract [zip] into [destination] without following or creating symbolic links.
     *
     * Link entries are skipped rather than recreated: a link can point anywhere, and the rewrite
     * that runs afterwards must only ever touch files inside the project.
     */
    fun extract(zip: ByteArray, destination: Path, fileSystem: FileSystem = FileSystem.SYSTEM) {
        val entries = entries(zip)
        val total = entries.sumOf { it.size.toLong() }
        if (total > MAX_EXTRACTED_BYTES) corrupt("it would expand to $total bytes")

        val placed = entries.map { entry ->
            val segments = safeSegments(entry.name)
                ?: corrupt("entry '${entry.name}' would be written outside the project directory")
            entry to segments
        }

        fileSystem.createDirectories(destination)
        for ((entry, segments) in placed) {
            val path = segments.fold(destination) { parent, segment -> parent / segment }
            when {
                segments.isEmpty() || entry.isSymlink -> Unit
                entry.isDirectory -> fileSystem.createDirectories(path)
                else -> writeEntry(fileSystem, path, read(zip, entry), entry.isExecutable)
            }
        }
    }

    private fun writeEntry(fileSystem: FileSystem, path: Path, data: ByteArray, executable: Boolean) {
        path.parent?.let { fileSystem.createDirectories(it) }
        fileSystem.write(path) { write(data) }
        if (executable && !isWindows()) {
            chmod(path.toString(), "755".toInt(8).convert())
        }
    }

    private fun findEndOfCentralDirectory(zip: ByteArray): Int {
        val lowest = maxOf(0, zip.size - 22 - 0xffff)
        for (at in zip.size - 22 downTo lowest) {
            if (zip.int32(at) == END_OF_CENTRAL_DIRECTORY) return at
        }
        corrupt("no end of central directory record")
    }

    private fun inflateRaw(input: ByteArray, offset: Int, length: Int, size: Int): ByteArray {
        val output = ByteArray(size)
        if (size == 0) return output
        if (length == 0) corrupt("empty compressed data")

        memScoped {
            val stream = alloc<z_stream>()
            stream.zalloc = null
            stream.zfree = null
            stream.opaque = null
            input.usePinned { source ->
                output.usePinned { target ->
                    stream.next_in = source.addressOf(offset).reinterpret()
                    stream.avail_in = length.convert()
                    stream.next_out = target.addressOf(0).reinterpret()
                    stream.avail_out = size.convert()
                    // Negative window bits select raw deflate, which is what zip entries hold.
                    val version = zlibVersion()?.toKString()
                    val init = inflateInit2_(stream.ptr, -DEFLATE_WINDOW_BITS, version, sizeOf<z_stream>().convert())
                    if (init != Z_OK) corrupt("zlib could not start (code $init)")
                    val result = try {
                        inflate(stream.ptr, Z_FINISH)
                    } finally {
                        inflateEnd(stream.ptr)
                    }
                    if (result != Z_STREAM_END || stream.avail_out.toInt() != 0) corrupt("bad compressed data")
                }
            }
        }
        return output
    }
}

private fun ByteArray.u16(at: Int): Int = (this[at].toInt() and 0xff) or (this[at + 1].toInt() and 0xff shl 8)

private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)

private fun ByteArray.int32(at: Int): Int = u32(at).toInt()

private fun Long.toSize(what: String): Int =
    if (this > Int.MAX_VALUE) corrupt("$what is too large (zip64 is not supported)") else toInt()

private fun corrupt(detail: String): Nothing =
    generationFailed("The downloaded file is not a usable zip archive: $detail")
