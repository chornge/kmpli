@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package io.chornge.kmpli

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import okio.Path
import platform.posix.chdir
import platform.posix.getcwd
import platform.posix.system

internal fun interface CommandRunner {
    fun run(directory: String, command: String): Int
}

// Running from inside the directory keeps every path out of the command line, so nothing has to
// be quoted for sh on one platform and cmd.exe on another.
internal object SystemShell : CommandRunner {
    private const val PATH_BUFFER = 4096

    override fun run(directory: String, command: String): Int {
        val previous = memScoped {
            val buffer = allocArray<ByteVar>(PATH_BUFFER)
            getcwd(buffer, PATH_BUFFER.convert())?.toKString()
        }
        if (previous == null || chdir(directory) != 0) return -1
        return try {
            system(command).also(NativeInterrupts::commandFinished)
        } finally {
            chdir(previous)
        }
    }
}

internal class Git(private val shell: CommandRunner = SystemShell) {

    fun isAvailable(): Boolean = shell.run(".", "git --version ${if (isWindows()) ">NUL" else ">/dev/null"} 2>&1") == 0

    fun commitEverything(project: Path) {
        for (command in COMMANDS) {
            val code = shell.run(project.toString(), command)
            if (code != 0) {
                generationFailed("--git: '$command' failed with exit code $code, so nothing was created")
            }
        }
    }

    private companion object {
        val COMMANDS = listOf("git init -q", "git add -A", "git commit -q -m \"Initial commit\"")
    }
}
