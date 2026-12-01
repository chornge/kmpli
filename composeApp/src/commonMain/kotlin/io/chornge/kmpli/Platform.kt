package io.chornge.kmpli

import io.ktor.client.HttpClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

interface Platform {
    suspend fun download(url: String): ByteArray

    /** Unpacks [archive] next to its destination, rewrites it, then moves it into place. Returns the final path. */
    fun install(archive: ByteArray, plan: InstallPlan): String

    /** The path that already occupies the destination, or null when it is free. */
    fun existingTarget(outputDir: String, directoryName: String): String?

    fun gitAvailable(): Boolean

    fun readCache(key: String): ByteArray?

    /** Stores [bytes] under [key], returning false when the cache cannot be written. */
    fun writeCache(key: String, bytes: ByteArray): Boolean

    fun cacheLocation(): String?

    fun printLine(message: String)
    fun printError(message: String)
    fun urlEncode(value: String): String
}

expect fun Platform(): Platform

expect fun NetClient(): HttpClient

@OptIn(ExperimentalForeignApi::class)
fun osName(): String = getenv("OSTYPE")?.toKString() ?: "unknown"

class HttpStatusException(message: String) : GenerationException(message)

internal fun describeHttpFailure(url: String, status: Int, body: String?): String {
    val host = url.substringAfter("://").substringBefore('/')
    val detail = body?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        ?.takeUnless { it.startsWith("<") }
        ?.replace(Regex("""^\d{3}[^:]*:\s*"""), "")
        ?.replace(Regex("""^(?:[A-Za-z_][\w$]*\.)+[A-Z][\w$]*(?:Exception|Error):\s*"""), "")
        ?.take(MAX_ERROR_DETAIL)
        ?.takeIf { it.isNotEmpty() }
    return "$host returned HTTP $status" + (detail?.let { ": $it" } ?: "")
}

private const val MAX_ERROR_DETAIL = 400

internal fun tlsHint(message: String?): List<String> {
    val text = message.orEmpty()
    val isTls = listOf("TLS", "SSL", "certificate").any { text.contains(it, ignoreCase = true) }
    if (!isTls) return emptyList()
    return listOf(
        "",
        "The server's certificate could not be verified.",
        "On Linux this usually means the system trust store is missing:",
        "  sudo apt-get install -y ca-certificates   # Debian, Ubuntu",
        "  sudo dnf install -y ca-certificates       # Fedora, RHEL",
        "macOS and Windows read the system trust store directly, so a failure there is more",
        "likely a proxy or antivirus intercepting TLS.",
        "To point kmpli at a specific CA bundle instead:",
        "  export CURL_CA_BUNDLE=/path/to/cert.pem"
    )
}
