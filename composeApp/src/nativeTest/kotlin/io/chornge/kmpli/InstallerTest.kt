package io.chornge.kmpli

import kotlinx.cinterop.convert
import okio.Path
import okio.Path.Companion.toPath
import platform.posix.SIGINT
import platform.posix.SIGTERM
import platform.posix.chmod
import platform.posix.raise
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.UnsafeNumber::class)
class InstallerTest {

    private val installer = Installer()

    private val archive = storedZip(
        "upstream-main/README.md" to "KotlinProject",
        "upstream-main/src/com/jetbrains/kmpapp/App.kt" to "package com.jetbrains.kmpapp\n"
    )

    private val rewrite = Rewrite(
        replacements = listOf("com.jetbrains.kmpapp" to "com.acme.app", "KotlinProject" to "MyApp"),
        packageMoves = listOf("com/jetbrains/kmpapp" to "com/acme/app")
    )

    private fun plan(output: Path, force: Boolean = false) = InstallPlan(output.toString(), "MyApp", force, rewrite)

    private fun leftovers(output: Path) = fs.list(output).map { it.name }.filter { it.startsWith(".kmpli-") }

    // --- placement ----------------------------------------------------------------------

    @Test
    fun theProjectLandsUnderTheProjectNameAndIsRewritten() {
        val output = freshTempDir("install-ok")
        val path = installer.install(archive, plan(output))

        assertEquals(fs.canonicalize(output / "MyApp"), path)
        assertEquals("MyApp", (path / "README.md").readText())
        assertEquals("package com.acme.app\n", (path / "src/com/acme/app/App.kt").readText())
        assertFalse((path / "src/com/jetbrains").exists(), "the old package directories should be gone")
        assertEquals(listOf("MyApp"), fs.list(output).map { it.name }, "only the project may be left behind")
    }

    @Test
    fun aMissingOutputDirectoryIsCreated() {
        val output = freshTempDir("install-mkdir") / "nested" / "deeper"
        installer.install(archive, plan(output))
        assertTrue((output / "MyApp/README.md").exists())
    }

    @Test
    fun anExistingTargetIsRefusedAndLeftUntouched() {
        val output = freshTempDir("install-exists")
        (output / "MyApp/mine.txt").writeText("keep me")

        val message = assertFailsWith<GenerationException> { installer.install(archive, plan(output)) }.message!!

        assertTrue(message.contains("already exists") && message.contains("--force"), message)
        assertEquals("keep me", (output / "MyApp/mine.txt").readText())
        assertTrue(leftovers(output).isEmpty(), "staging must be cleaned up: ${leftovers(output)}")
    }

    @Test
    fun anExistingFileIsAlsoRefused() {
        val output = freshTempDir("install-file")
        (output / "MyApp").writeText("a file, not a directory")
        assertFailsWith<GenerationException> { installer.install(archive, plan(output)) }
    }

    @Test
    fun forceReplacesTheExistingTarget() {
        val output = freshTempDir("install-force")
        (output / "MyApp/settings.gradle.kts").writeText("rootProject.name = \"MyApp\"")
        (output / "MyApp/stale.txt").writeText("old")

        installer.install(archive, plan(output, force = true))

        assertFalse((output / "MyApp/stale.txt").exists(), "the old project should be gone")
        assertEquals("MyApp", (output / "MyApp/README.md").readText())
        assertTrue(leftovers(output).isEmpty(), "staging must be cleaned up: ${leftovers(output)}")
    }

    @Test
    fun forceReplacesAProjectHoldingReadOnlyFiles() {
        val output = freshTempDir("install-force-readonly")
        (output / "MyApp/settings.gradle.kts").writeText("")
        val gitObject = output / "MyApp/.git/objects/ab/cdef"
        gitObject.writeText("blob")
        chmod(gitObject.toString(), "444".toInt(8).convert())

        installer.install(archive, plan(output, force = true))

        assertFalse((output / "MyApp/.git").exists(), "the old project should be gone")
        assertEquals(listOf("MyApp"), fs.list(output).map { it.name }, "staging must be cleaned up")
    }

    @Test
    fun forceReplacesAnEmptyDirectory() {
        val output = freshTempDir("install-force-empty")
        fs.createDirectories(output / "MyApp")

        installer.install(archive, plan(output, force = true))

        assertEquals("MyApp", (output / "MyApp/README.md").readText())
    }

    @Test
    fun forceReplacesGroovyAndKotlinToolchainProjects() {
        for (marker in listOf("settings.gradle", "project.yaml")) {
            val output = freshTempDir("install-force-$marker")
            (output / "MyApp/$marker").writeText("")

            installer.install(archive, plan(output, force = true))

            assertFalse((output / "MyApp/$marker").exists(), "a project with $marker should have been replaced")
        }
    }

    @Test
    fun forceRefusesADirectoryThatIsNotAProject() {
        val output = freshTempDir("install-force-precious")
        (output / "MyApp/notes.txt").writeText("notes")
        (output / "MyApp/sub/data.txt").writeText("data")

        val message = assertFailsWith<GenerationException> { installer.install(archive, plan(output, force = true)) }.message!!

        assertTrue(message.contains("MyApp") && message.contains("is not empty") && message.contains("settings.gradle.kts"), message)
        assertEquals("notes", (output / "MyApp/notes.txt").readText())
        assertEquals("data", (output / "MyApp/sub/data.txt").readText())
        assertTrue(leftovers(output).isEmpty(), "staging must be cleaned up: ${leftovers(output)}")
    }

    @Test
    fun forceRefusesAFile() {
        val output = freshTempDir("install-force-file")
        (output / "MyApp").writeText("a file, not a directory")

        val message = assertFailsWith<GenerationException> { installer.install(archive, plan(output, force = true)) }.message!!

        assertTrue(message.contains("it is a file"), message)
        assertEquals("a file, not a directory", (output / "MyApp").readText())
    }

    @Test
    fun forceReplacesASymbolicLinkWithoutTouchingWhatItPointsTo() {
        if (isWindows()) return
        val output = freshTempDir("install-force-link")
        (output / "Precious/notes.txt").writeText("notes")
        fs.createSymlink(output / "MyApp", output / "Precious")

        installer.install(archive, plan(output, force = true))

        assertEquals(null, fs.metadata(output / "MyApp").symlinkTarget, "the link should have been replaced")
        assertEquals("MyApp", (output / "MyApp/README.md").readText())
        assertEquals(listOf("notes.txt"), fs.list(output / "Precious").map { it.name })
    }

    @Test
    fun forceChecksTheTargetAgainBeforeReplacingIt() {
        val output = freshTempDir("install-force-recheck")
        (output / "MyApp/settings.gradle.kts").writeText("")
        // The directory stops being a project while the new one is generated.
        val shell = ShellDuringAdd {
            fs.delete(output / "MyApp/settings.gradle.kts")
            (output / "MyApp/notes.txt").writeText("notes")
            0
        }

        assertFailsWith<GenerationException> {
            Installer(git = Git(shell)).install(archive, plan(output, force = true).copy(git = true))
        }

        assertEquals("notes", (output / "MyApp/notes.txt").readText())
        assertTrue(leftovers(output).isEmpty(), "staging must be cleaned up: ${leftovers(output)}")
    }

    @Test
    fun aFailedGenerationLeavesNothingBehind() {
        val output = freshTempDir("install-fail")
        val corrupt = archive.copyOf(archive.size - 10)

        assertFailsWith<GenerationException> { installer.install(corrupt, plan(output)) }

        assertTrue(fs.list(output).isEmpty(), "neither the target nor staging may remain: ${fs.list(output)}")
    }

    @Test
    fun aFailedGenerationRemovesTheOutputDirectoriesItMade() {
        val parent = freshTempDir("install-fail-mkdir")
        val corrupt = archive.copyOf(archive.size - 10)

        assertFailsWith<GenerationException> { installer.install(corrupt, plan(parent / "new" / "deeper")) }

        assertTrue(fs.list(parent).isEmpty(), "the directories made for this run must go: ${fs.list(parent)}")
    }

    @Test
    fun aTildeInTheOutputDirectoryMeansHome() {
        val home = freshTempDir("install-home")

        val path = Installer(home = home.toString()).install(archive, plan("~/projects".toPath()))

        assertEquals(fs.canonicalize(home / "projects" / "MyApp"), path)
    }

    @Test
    fun aFailedForcedGenerationKeepsTheOriginal() {
        val output = freshTempDir("install-fail-force")
        (output / "MyApp/settings.gradle.kts").writeText("")
        (output / "MyApp/mine.txt").writeText("keep me")

        assertFailsWith<GenerationException> { installer.install(byteArrayOf(1, 2, 3), plan(output, force = true)) }

        assertEquals("keep me", (output / "MyApp/mine.txt").readText())
        assertTrue(leftovers(output).isEmpty())
    }

    @Test
    fun anArchiveWithoutASingleTopLevelFolderIsRefused() {
        val output = freshTempDir("install-shape")
        val flat = storedZip("a.txt" to "a", "b.txt" to "b")

        val message = assertFailsWith<GenerationException> { installer.install(flat, plan(output)) }.message!!

        assertTrue(message.contains("exactly one top-level folder"), message)
        assertTrue(fs.list(output).isEmpty())
    }

    @Test
    fun siblingsInTheOutputDirectoryAreNeverTouched() {
        val output = freshTempDir("install-siblings")
        (output / "KMP-App-Template-main/keep.txt").writeText("KotlinProject")
        (output / "notes.txt").writeText("KotlinProject")

        installer.install(archive, plan(output))

        assertEquals("KotlinProject", (output / "KMP-App-Template-main/keep.txt").readText())
        assertEquals("KotlinProject", (output / "notes.txt").readText())
    }

    @Test
    fun scaffoldingIsRemovedAndTheCleanReadmePromoted() {
        val output = freshTempDir("install-scaffolding")
        val upstream = storedZip(
            "KMP-App-Template-abc/README.md" to "This is a template",
            "KMP-App-Template-abc/.github/CLEAN_README.md" to "# KotlinProject",
            "KMP-App-Template-abc/.github/workflows/template-cleanup.yml" to "rm LICENSE",
            "KMP-App-Template-abc/list.json" to "[]",
            "KMP-App-Template-abc/LICENSE" to "Apache"
        )
        val cleanup = rewrite.copy(moves = listOf(".github/CLEAN_README.md" to "README.md"), removals = listOf(".github", "list.json"))

        val path = installer.install(upstream, InstallPlan(output.toString(), "MyApp", false, cleanup))

        assertEquals("# MyApp", (path / "README.md").readText())
        assertFalse((path / ".github").exists(), "the cleanup workflow would delete LICENSE on the first push")
        assertFalse((path / "list.json").exists())
        assertTrue((path / "LICENSE").exists(), "the license must be kept")
    }

    @Test
    fun generatedBundleIdsAreSanitizedWithoutAnyReplacements() {
        val output = freshTempDir("install-xcconfig")
        val generated = storedZip("App/iosApp/Configuration/Config.xcconfig" to "PRODUCT_BUNDLE_IDENTIFIER=com.acme.my_app.My_App\$(TEAM_ID)\n")

        val path = installer.install(generated, InstallPlan(output.toString(), "My_App", false, Rewrite()))

        assertEquals(
            "PRODUCT_BUNDLE_IDENTIFIER=com.acme.my-app.My-App\$(TEAM_ID)\n",
            (path / "iosApp/Configuration/Config.xcconfig").readText()
        )
    }

    // --- git ---------------------------------------------------------------------------

    private class RecordingShell(val failOn: String? = null) : CommandRunner {
        val calls = mutableListOf<Pair<String, String>>()
        override fun run(directory: String, command: String): Int {
            calls += directory to command
            return if (failOn != null && command.startsWith(failOn)) 1 else 0
        }
    }

    @Test
    fun gitRunsInsideTheStagedProjectBeforeItIsMoved() {
        val output = freshTempDir("install-git")
        val shell = RecordingShell()

        Installer(git = Git(shell)).install(archive, plan(output).copy(git = true))

        assertEquals(listOf("git init -q", "git add -A", "git commit -q -m \"Initial commit\""), shell.calls.map { it.second })
        assertTrue(shell.calls.all { ".kmpli-" in it.first }, "git must run in staging: ${shell.calls}")
        assertTrue((output / "MyApp/README.md").exists())
    }

    @Test
    fun aFailedCommitLeavesNothingBehind() {
        val output = freshTempDir("install-git-fail")
        val shell = RecordingShell(failOn = "git commit")

        val message = assertFailsWith<GenerationException> {
            Installer(git = Git(shell)).install(archive, plan(output).copy(git = true))
        }.message!!

        assertTrue(message.contains("git commit") && message.contains("nothing was created"), message)
        assertTrue(fs.list(output).isEmpty(), "neither the project nor staging may remain: ${fs.list(output)}")
    }

    // system() returns a wait status: git's exit code 128 arrives as 32768.
    @Test
    fun aWaitStatusIsReadAsTheCommandsExitCode() {
        assertEquals(0, exitCode(0, windows = false))
        assertEquals(1, exitCode(256, windows = false))
        assertEquals(128, exitCode(32768, windows = false))
        assertEquals(130, exitCode(2, windows = false))
        assertEquals(-1, exitCode(-1, windows = false))
        assertEquals(128, exitCode(128, windows = true))
    }

    @Test
    fun withoutGitTheShellIsNeverUsed() {
        val shell = RecordingShell()
        Installer(git = Git(shell)).install(archive, plan(freshTempDir("install-no-git")))
        assertTrue(shell.calls.isEmpty())
    }

    // --- interrupts -------------------------------------------------------------------

    private class HeldInterrupts : Interrupts {
        var arrived = false
        var endedInterrupted = false
        override fun beginStaging() = Unit
        override fun endStaging() {
            endedInterrupted = arrived
        }
        override fun pending() = arrived
    }

    // Runs [onAdd] at `git add`, by which point the project is fully staged.
    private class ShellDuringAdd(val onAdd: (String) -> Int) : CommandRunner {
        override fun run(directory: String, command: String): Int =
            if (command.startsWith("git add")) onAdd(directory) else 0
    }

    @Test
    fun anInterruptWhileStagedLeavesNothingBehind() {
        val output = freshTempDir("interrupt-held")
        val interrupts = HeldInterrupts()
        val shell = ShellDuringAdd { interrupts.arrived = true; 0 }

        assertFailsWith<InterruptedException> {
            Installer(git = Git(shell), interrupts = interrupts).install(archive, plan(output).copy(git = true))
        }

        assertTrue(interrupts.endedInterrupted, "staging must end knowing it was interrupted")
        assertTrue(fs.list(output).isEmpty(), "neither the project nor staging may remain: ${fs.list(output)}")
    }

    @Test
    fun anInterruptWhileForcingKeepsTheOriginal() {
        val output = freshTempDir("interrupt-force")
        (output / "MyApp/settings.gradle.kts").writeText("")
        (output / "MyApp/mine.txt").writeText("keep me")
        val interrupts = HeldInterrupts()
        val shell = ShellDuringAdd { interrupts.arrived = true; 0 }

        assertFailsWith<InterruptedException> {
            Installer(git = Git(shell), interrupts = interrupts).install(archive, plan(output, force = true).copy(git = true))
        }

        assertEquals("keep me", (output / "MyApp/mine.txt").readText())
        assertTrue(leftovers(output).isEmpty(), "staging must be cleaned up: ${leftovers(output)}")
    }

    private fun assertSignalRemovesStaging(signal: Int, label: String, onAdd: (String) -> Int) {
        if (isWindows()) return
        val output = freshTempDir(label)
        val ended = mutableListOf<Int>()
        val interrupts = NativeInterrupts(terminate = { ended += it })

        assertFails {
            Installer(git = Git(ShellDuringAdd(onAdd)), interrupts = interrupts).install(archive, plan(output).copy(git = true))
        }

        assertEquals(listOf(signal), ended, "the process must end as signal $signal would")
        assertTrue(fs.list(output).isEmpty(), "neither the project nor staging may remain: ${fs.list(output)}")
        assertFalse(interrupts.pending(), "a handled interrupt must not carry over")
        Installer(interrupts = interrupts).install(archive, plan(output))
        assertTrue(ended.size == 1 && (output / "MyApp/README.md").exists(), "the next run must be unaffected")
    }

    @Test
    fun sigintWhileStagedRemovesStaging() =
        assertSignalRemovesStaging(SIGINT, "interrupt-sigint") { raise(SIGINT); 0 }

    @Test
    fun sigtermWhileStagedRemovesStaging() =
        assertSignalRemovesStaging(SIGTERM, "interrupt-sigterm") { raise(SIGTERM); 0 }

    // system() shields kmpli from SIGINT while git runs, so a Ctrl-C there only kills git.
    @Test
    fun ctrlCReachingOnlyGitRemovesStaging() =
        assertSignalRemovesStaging(SIGINT, "interrupt-child") { SystemShell.run(it, "kill -INT \$\$") }

    // --- symbolic links ---------------------------------------------------------------

    @Test
    fun theWalkDoesNotFollowSymbolicLinks() {
        if (isWindows()) return
        val root = freshTempDir("walk-links")
        val outside = root / "outside"
        (outside / "secret.txt").writeText("KotlinProject")
        val project = root / "project"
        (project / "real.txt").writeText("KotlinProject")
        fs.createSymlink(project / "linked-dir", outside)
        fs.createSymlink(project / "linked-file.txt", outside / "secret.txt")

        assertEquals(listOf(project / "real.txt"), installer.regularFiles(project))

        installer.applyRewrite(project, rewrite)
        assertEquals("MyApp", (project / "real.txt").readText())
        assertEquals("KotlinProject", (outside / "secret.txt").readText(), "a link target outside must be untouched")
    }

    // --- rewriting --------------------------------------------------------------------

    @Test
    fun binaryFilesAreLeftByteIdentical() {
        val dir = freshTempDir("rewrite-binary")
        // A placeholder inside invalid UTF-8: without strict decoding this file would be rewritten.
        val jar = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "KotlinProject".encodeToByteArray() +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xC3.toByte())
        (dir / "gradle-wrapper.jar").writeBytes(jar)

        installer.rewriteFile(dir / "gradle-wrapper.jar", rewrite.replacements)

        assertContentEquals(jar, (dir / "gradle-wrapper.jar").readBytes())
    }

    @Test
    fun filesContainingNulBytesAreLeftAlone() {
        val dir = freshTempDir("rewrite-nul")
        val blob = "KotlinProject".encodeToByteArray() + byteArrayOf(0) + "tail".encodeToByteArray()
        (dir / "icon.bin").writeBytes(blob)

        installer.rewriteFile(dir / "icon.bin", rewrite.replacements)

        assertContentEquals(blob, (dir / "icon.bin").readBytes())
    }

    @Test
    fun nestedFilesAreRewritten() {
        val dir = freshTempDir("rewrite-nested")
        (dir / "a/b/c/Deep.kt").writeText("com.jetbrains.kmpapp")

        installer.applyRewrite(dir, Rewrite(replacements = rewrite.replacements))

        assertEquals("com.acme.app", (dir / "a/b/c/Deep.kt").readText())
    }

    @Test
    fun aPackageNestedInsideTheOldOneIsMovedCorrectly() {
        val dir = freshTempDir("move-nested")
        (dir / "kotlin/com/jetbrains/kmpapp/App.kt").writeText("x")

        installer.movePackageDirectories(dir, "com/jetbrains/kmpapp".split('/'), "com/jetbrains/kmpapp/feature".split('/'))

        assertTrue((dir / "kotlin/com/jetbrains/kmpapp/feature/App.kt").exists())
        assertFalse((dir / "kotlin/com/jetbrains/kmpapp/App.kt").exists())
    }

    @Test
    fun aShorterPackageIsMovedCorrectly() {
        val dir = freshTempDir("move-shorter")
        (dir / "kotlin/com/jetbrains/kmpapp/screens/List.kt").writeText("x")

        installer.movePackageDirectories(dir, "com/jetbrains/kmpapp".split('/'), "org/acme".split('/'))

        assertTrue((dir / "kotlin/org/acme/screens/List.kt").exists())
        assertFalse((dir / "kotlin/com").exists(), "emptied directories should be pruned")
    }

    @Test
    fun everySourceSetIsMoved() {
        val dir = freshTempDir("move-many")
        (dir / "shared/src/commonMain/kotlin/com/jetbrains/kmpapp/App.kt").writeText("x")
        (dir / "shared/src/iosMain/kotlin/com/jetbrains/kmpapp/Ios.kt").writeText("x")

        installer.movePackageDirectories(dir, "com/jetbrains/kmpapp".split('/'), "com/acme/app".split('/'))

        assertTrue((dir / "shared/src/commonMain/kotlin/com/acme/app/App.kt").exists())
        assertTrue((dir / "shared/src/iosMain/kotlin/com/acme/app/Ios.kt").exists())
    }

    @Test
    fun identicalPackagesAreANoOp() {
        val dir = freshTempDir("move-same")
        (dir / "src/com/acme/app/App.kt").writeText("x")
        installer.movePackageDirectories(dir, "com/acme/app".split('/'), "com/acme/app".split('/'))
        assertTrue((dir / "src/com/acme/app/App.kt").exists())
    }
}
