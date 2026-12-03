package io.chornge.kmpli

import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPath
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readRemaining
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.io.readByteArray
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.posix.fflush
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.stderr
import platform.posix.stdout

private const val REQUEST_TIMEOUT_MILLIS = 30_000L

private const val MEGABYTE = 1024L * 1024
private const val MAX_DOWNLOAD_BYTES = 64 * MEGABYTE

actual fun Platform(): Platform = NativePlatform()

internal class NativePlatform(
    private val installer: Installer = Installer(),
    private val cache: ArchiveCache = ArchiveCache(ArchiveCache.defaultDirectory())
) : Platform {
    private val client by lazy { NetClient() }

    override suspend fun download(url: String): ByteArray {
        val response = client.get(url)
        if (!response.status.isSuccess()) {
            val body = runCatching { response.bodyAsText() }.getOrNull()
            throw HttpStatusException(describeHttpFailure(url, response.status.value, body))
        }
        return response.bodyAsChannel().readAtMost(MAX_DOWNLOAD_BYTES, hostOf(url))
    }

    override fun install(archive: ByteArray, plan: InstallPlan): String = installer.install(archive, plan).toString()

    override fun existingTarget(outputDir: String, directoryName: String): ExistingTarget? =
        installer.existingTarget(outputDir, directoryName)?.let {
            ExistingTarget(it.toString(), installer.forceRefusal(it))
        }

    override fun gitAvailable(): Boolean = Git().isAvailable()

    override fun readCache(key: String): ByteArray? = cache.read(key)

    override fun writeCache(key: String, bytes: ByteArray): Boolean = cache.write(key, bytes)

    override fun cacheLocation(): String? = cache.directory?.toString()

    override fun printLine(message: String) = println(message)

    override fun printError(message: String) = writeStderr(message)

    override fun urlEncode(value: String): String = value.encodeURLPath()
}

@OptIn(ExperimentalForeignApi::class)
internal fun writeStderr(message: String) {
    fflush(stdout)
    fputs("$message\n", stderr)
}

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal fun isLinux() = kotlin.native.Platform.osFamily == kotlin.native.OsFamily.LINUX

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal fun isWindows() = kotlin.native.Platform.osFamily == kotlin.native.OsFamily.WINDOWS

// ktor's Linux curl links a static OpenSSL whose compiled-in CA file is /etc/ssl/cert.pem, which
// Debian and Ubuntu never create, and it has no fallback. So kmpli has to say where the store is.
internal val LINUX_CA_FILES = listOf(
    "/etc/ssl/certs/ca-certificates.crt", // Debian, Ubuntu, Arch
    "/etc/pki/tls/certs/ca-bundle.crt", // Fedora, RHEL, CentOS
    "/etc/ssl/ca-bundle.pem", // openSUSE
    "/etc/pki/tls/cacert.pem", // older RHEL
    "/etc/ssl/cert.pem" // OpenSSL's compiled-in default
)

private const val LINUX_CA_DIR = "/etc/ssl/certs"

// macOS and Windows read the OS trust store themselves, and a path there would override it.
@OptIn(ExperimentalForeignApi::class)
internal fun linuxCaFile(
    candidates: List<String> = LINUX_CA_FILES,
    env: (String) -> String? = { getenv(it)?.toKString() },
    onLinux: Boolean = isLinux()
): String? {
    if (!onLinux) return null
    val fromEnv = listOf("CURL_CA_BUNDLE", "SSL_CERT_FILE").mapNotNull { env(it) }.firstOrNull { it.isNotBlank() }
    return fromEnv ?: candidates.firstOrNull { FileSystem.SYSTEM.exists(it.toPath()) }
}

private fun linuxCaDir(): String? =
    if (isLinux() && FileSystem.SYSTEM.exists(LINUX_CA_DIR.toPath())) LINUX_CA_DIR else null

actual fun NetClient(): HttpClient {
    val caFile = linuxCaFile()
    val caDir = if (caFile == null) linuxCaDir() else null

    return HttpClient(Curl) {
        engine {
            sslVerify = true
            caFile?.let { caInfo = it }
            caDir?.let { caPath = it }
        }
        install(HttpTimeout) {
            requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        }
        // api.github.com refuses requests that carry no User-Agent.
        install(UserAgent) {
            agent = "kmpli/$KMPLI_VERSION"
        }
        expectSuccess = false
    }
}

internal suspend fun ByteReadChannel.readAtMost(max: Long, host: String): ByteArray {
    val body = readRemaining(max + 1).readByteArray()
    if (body.size > max) {
        generationFailed("$host sent more than ${max / MEGABYTE} MB, which is larger than any project archive")
    }
    return body
}
