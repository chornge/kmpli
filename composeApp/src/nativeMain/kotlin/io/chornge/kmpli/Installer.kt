package io.chornge.kmpli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import platform.posix.chmod
import platform.posix.getenv
import platform.posix.getpid
import kotlin.random.Random

private const val READ_WRITE = 0b110_110_110

// The files a Gradle build or the Kotlin Toolchain needs at a project's root.
private val PROJECT_FILES = listOf("settings.gradle.kts", "settings.gradle", "project.yaml")

internal class Installer(
    private val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val git: Git = Git(),
    private val interrupts: Interrupts = NativeInterrupts(),
    private val home: String? = homeDirectory()
) {

    fun existingTarget(outputDir: String, directoryName: String): Path? {
        val target = expandHome(outputDir, home).toPath() / directoryName
        return target.takeIf { fileSystem.metadataOrNull(it) != null }
    }

    /**
     * Everything happens in a staging directory beside the destination, never in the destination
     * itself. A rename is only atomic within one filesystem, and the system temp directory is
     * often on another, so staging there would turn the final step into a copy.
     */
    fun install(archive: ByteArray, plan: InstallPlan): Path {
        val outputDir = expandHome(plan.outputDir, home).toPath()
        val created = generateSequence(outputDir) { it.parent }
            .takeWhile { fileSystem.metadataOrNull(it) == null }
            .toList()
        fileSystem.createDirectories(outputDir)
        val target = outputDir / plan.directoryName
        var installed = false
        try {
            ensureAvailable(target, plan.force)
            val staging = outputDir / ".kmpli-${getpid()}-${Random.nextInt(0, Int.MAX_VALUE)}"
            interrupts.staging {
                fileSystem.createDirectory(staging, mustCreate = true)
                try {
                    val unpacked = staging / "unpacked"
                    Zip.extract(archive, unpacked, fileSystem)
                    interrupts.stopIfInterrupted()
                    val project = singleTopLevelDirectory(unpacked)
                    applyRewrite(project, plan.rewrite)
                    interrupts.stopIfInterrupted()
                    if (plan.git) git.commitEverything(fileSystem.canonicalize(project))
                    interrupts.stopIfInterrupted()
                    ensureAvailable(target, plan.force)
                    moveIntoPlace(project, target, staging / "replaced")
                } finally {
                    runCatching { deleteTree(staging) }
                }
            }
            installed = true
        } finally {
            // Innermost first; each is empty by now, since staging is already gone.
            if (!installed) created.forEach { runCatching { fileSystem.delete(it, mustExist = false) } }
        }
        return fileSystem.canonicalize(target)
    }

    // Git marks its object files read-only, and Windows refuses to delete a read-only file, so a
    // project replaced with --force would otherwise survive inside the staging directory.
    @OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)
    private fun deleteTree(path: Path) {
        val metadata = fileSystem.metadataOrNull(path) ?: return
        if (isWindows()) {
            val files = if (metadata.isDirectory) fileSystem.listRecursively(path) else sequenceOf(path)
            files.filter { fileSystem.metadataOrNull(it)?.isRegularFile == true }
                .forEach { chmod(it.toString(), READ_WRITE.convert()) }
        }
        fileSystem.deleteRecursively(path, mustExist = false)
    }

    /** Why --force must not replace [target], or null when it may. */
    fun forceRefusal(target: Path): String? {
        val metadata = fileSystem.metadataOrNull(target)
        val reason = when {
            // Only the link itself is ever moved or deleted, so what it points to is never at risk.
            metadata == null || metadata.symlinkTarget != null -> null
            !metadata.isDirectory -> "it is a file"
            fileSystem.listOrNull(target)?.isEmpty() == true -> null
            PROJECT_FILES.any { fileSystem.metadataOrNull(target / it)?.isRegularFile == true } -> null
            else -> "it is not empty, and has no settings.gradle.kts, settings.gradle or project.yaml at its root"
        }
        return reason?.let {
            "--force only replaces an empty directory or a project, so it will not replace $target: $it. " +
                "Remove or rename it yourself, or choose another --name or --output."
        }
    }

    private fun ensureAvailable(target: Path, force: Boolean) {
        if (fileSystem.metadataOrNull(target) == null) return
        if (!force) {
            generationFailed("$target already exists. Use --force to replace it, or --output to generate elsewhere.")
        }
        forceRefusal(target)?.let(::generationFailed)
    }

    private fun singleTopLevelDirectory(unpacked: Path): Path {
        val children = fileSystem.list(unpacked)
        val only = children.singleOrNull()
        if (only == null || fileSystem.metadataOrNull(only)?.isDirectory != true) {
            generationFailed(
                "The archive should hold exactly one top-level folder, but it holds ${children.size} entries"
            )
        }
        return only
    }

    private fun moveIntoPlace(project: Path, target: Path, replaced: Path) {
        val replacing = fileSystem.metadataOrNull(target) != null
        if (replacing) fileSystem.atomicMove(target, replaced)
        try {
            fileSystem.atomicMove(project, target)
        } catch (e: IOException) {
            if (replacing) fileSystem.atomicMove(replaced, target)
            throw e
        }
    }

    fun applyRewrite(project: Path, rewrite: Rewrite) {
        for ((from, to) in rewrite.moves) {
            val source = project / from.toPath()
            if (fileSystem.metadataOrNull(source) == null) continue
            val destination = project / to.toPath()
            deleteTree(destination)
            fileSystem.atomicMove(source, destination)
        }
        for (removal in rewrite.removals) {
            deleteTree(project / removal.toPath())
        }
        for (file in regularFiles(project)) {
            rewriteFile(file, rewrite.replacements)
        }
        for ((oldPackage, newPackage) in rewrite.packageMoves) {
            movePackageDirectories(project, oldPackage.split('/'), newPackage.split('/'))
        }
    }

    /** Every regular file under [root]. Symbolic links are neither followed nor returned. */
    fun regularFiles(root: Path): List<Path> {
        val files = mutableListOf<Path>()
        fun visit(dir: Path) {
            for (child in fileSystem.list(dir)) {
                val metadata = fileSystem.metadataOrNull(child)
                when {
                    metadata == null || metadata.symlinkTarget != null -> Unit
                    metadata.isDirectory -> visit(child)
                    metadata.isRegularFile -> files += child
                }
            }
        }
        visit(root)
        return files
    }

    /**
     * Rewrites one file, leaving anything that is not text byte-for-byte alone.
     *
     * Decoding must be strict: a lenient decode turns invalid bytes into U+FFFD, and writing
     * that back corrupts every jar and image in the project.
     */
    fun rewriteFile(path: Path, replacements: List<Pair<String, String>>) {
        val text = readTextOrNull(path) ?: return
        val updated = rewriteText(path.name, text, replacements)
        if (updated != text) fileSystem.write(path) { writeUtf8(updated) }
    }

    private fun readTextOrNull(path: Path): String? {
        val bytes = fileSystem.read(path) { readByteArray() }
        if (bytes.any { it == 0.toByte() }) return null
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }
    }

    fun movePackageDirectories(root: Path, oldPackage: List<String>, newPackage: List<String>) {
        if (oldPackage == newPackage) return
        val matches = mutableListOf<Path>()
        fun visit(dir: Path, relative: List<String>) {
            for (child in fileSystem.list(dir).filter(::isRealDirectory)) {
                val path = relative + child.name
                if (path.size >= oldPackage.size && path.takeLast(oldPackage.size) == oldPackage) {
                    matches += child
                } else {
                    visit(child, path)
                }
            }
        }
        visit(root, emptyList())
        for (match in matches) movePackage(match, oldPackage.size, newPackage)
    }

    private fun isRealDirectory(path: Path): Boolean =
        fileSystem.metadataOrNull(path)?.let { it.isDirectory && it.symlinkTarget == null } == true

    private fun movePackage(packageDir: Path, depth: Int, newPackage: List<String>) {
        var base = packageDir
        repeat(depth) { base = checkNotNull(base.parent) }
        val parked = base / ".kmpli-package"
        fileSystem.atomicMove(packageDir, parked)

        var emptied = checkNotNull(packageDir.parent)
        while (emptied != base && fileSystem.list(emptied).isEmpty()) {
            fileSystem.delete(emptied)
            emptied = checkNotNull(emptied.parent)
        }

        val destination = newPackage.fold(base) { parent, segment -> parent / segment }
        if (fileSystem.metadataOrNull(destination) == null) {
            destination.parent?.let { fileSystem.createDirectories(it) }
            fileSystem.atomicMove(parked, destination)
            return
        }
        for (child in fileSystem.list(parked)) {
            val moved = destination / child.name
            if (fileSystem.metadataOrNull(moved) != null) generationFailed("Cannot move $child: $moved already exists")
            fileSystem.atomicMove(child, moved)
        }
        fileSystem.delete(parked)
    }
}

/**
 * Shells expand `~` only at the start of a word, so `--output=~/dev` arrives as typed. It means the
 * home directory either way.
 */
internal fun expandHome(dir: String, home: String?): String = when {
    home == null -> dir
    dir == "~" -> home
    dir.startsWith("~/") || dir.startsWith("~\\") -> home + dir.substring(1)
    else -> dir
}

@OptIn(ExperimentalForeignApi::class)
private fun homeDirectory(): String? =
    listOf("HOME", "USERPROFILE").firstNotNullOfOrNull { getenv(it)?.toKString()?.takeIf(String::isNotEmpty) }
