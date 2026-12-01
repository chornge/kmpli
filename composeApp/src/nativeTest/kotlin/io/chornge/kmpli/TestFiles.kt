package io.chornge.kmpli

import okio.FileSystem
import okio.Path
import kotlin.random.Random

internal val fs: FileSystem = FileSystem.SYSTEM

internal fun freshTempDir(label: String): Path {
    val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "kmpli-test" / "$label-${Random.nextLong().toULong()}"
    fs.createDirectories(dir)
    return dir
}

internal fun Path.writeText(text: String) {
    parent?.let { fs.createDirectories(it) }
    fs.write(this) { writeUtf8(text) }
}

internal fun Path.writeBytes(bytes: ByteArray) {
    parent?.let { fs.createDirectories(it) }
    fs.write(this) { write(bytes) }
}

internal fun Path.readText(): String = fs.read(this) { readUtf8() }

internal fun Path.readBytes(): ByteArray = fs.read(this) { readByteArray() }

internal fun Path.exists(): Boolean = fs.exists(this)

internal fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/** A zip of uncompressed entries, written by Unix so modes survive. */
internal fun storedZip(vararg entries: Pair<String, String>, mode: Int = 0x81a4): ByteArray {
    val out = ArrayList<Byte>()
    val central = ArrayList<Byte>()
    fun MutableList<Byte>.u16(v: Int) = repeat(2) { add((v ushr (8 * it)).toByte()) }
    fun MutableList<Byte>.u32(v: Int) = repeat(4) { add((v ushr (8 * it)).toByte()) }

    for ((name, content) in entries) {
        val nameBytes = name.encodeToByteArray()
        val data = content.encodeToByteArray()
        val crc = Crc32.of(data)
        val offset = out.size
        out.u32(0x04034b50); out.u16(20); out.u16(0); out.u16(0); out.u32(0)
        out.u32(crc); out.u32(data.size); out.u32(data.size)
        out.u16(nameBytes.size); out.u16(0)
        out.addAll(nameBytes.toList()); out.addAll(data.toList())

        central.u32(0x02014b50); central.u16(0x0314); central.u16(20); central.u16(0); central.u16(0)
        central.u32(0); central.u32(crc); central.u32(data.size); central.u32(data.size)
        central.u16(nameBytes.size); central.u16(0); central.u16(0); central.u16(0); central.u16(0)
        central.u32(mode shl 16); central.u32(offset)
        central.addAll(nameBytes.toList())
    }
    val centralOffset = out.size
    out.addAll(central)
    out.u32(0x06054b50); out.u16(0); out.u16(0); out.u16(entries.size); out.u16(entries.size)
    out.u32(central.size); out.u32(centralOffset); out.u16(0)
    return out.toByteArray()
}
