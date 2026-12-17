package io.chornge.kmpli

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KmpliTest {
    class MockPlatformIO : Platform {
        val printed = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val httpCalls = mutableListOf<String>()
        val installs = mutableListOf<InstallPlan>()
        val existing = mutableSetOf<String>()
        val forceRefusals = mutableMapOf<String, String>()
        val cache = mutableMapOf<String, ByteArray>()
        var cacheLocation: String? = "/home/me/.kmpli/cache"
        var hasGit = true
        val responses = mutableMapOf<String, String>()
        var failure: Exception? = null

        override fun printLine(message: String) {
            printed += message
        }

        override fun printError(message: String) {
            errors += message
        }

        override suspend fun download(url: String): ByteArray {
            httpCalls += url
            failure?.let { throw it }
            return (responses[url] ?: "fake-zip-data").encodeToByteArray()
        }

        override fun install(archive: ByteArray, plan: InstallPlan): String {
            installs += plan
            return "/abs/${plan.outputDir}/${plan.directoryName}"
        }

        override fun existingTarget(outputDir: String, directoryName: String): ExistingTarget? =
            "$outputDir/$directoryName".takeIf { it in existing }?.let { ExistingTarget(it, forceRefusals[it]) }

        override fun gitAvailable(): Boolean = hasGit

        override fun readCache(key: String): ByteArray? = cache[key]

        override fun writeCache(key: String, bytes: ByteArray): Boolean {
            if (cacheLocation == null) return false
            cache[key] = bytes
            return true
        }

        override fun cacheLocation(): String? = cacheLocation

        override fun urlEncode(value: String): String = value.replace(" ", "%20")
    }

    private lateinit var io: MockPlatformIO
    private lateinit var cli: Kmpli

    @BeforeTest
    fun setup() {
        io = MockPlatformIO()
        cli = Kmpli(io, contentSha256 = ::fakeContentSha256)
    }

    private fun run(vararg args: String): Int = cli.run(arrayOf(*args))

    private val fakeArchive = "fake-zip-data".encodeToByteArray()

    private val fakeTemplate = Template(
        id = "fake",
        description = "Fake",
        source = Pin("Kotlin/fake", "main", "0123456789abcdef0123456789abcdef01234567", Sha256.hex(fakeArchive)),
        upstream = Upstream(packageId = "com.jetbrains.kmpapp", rootProjectName = "KMP-App-Template")
    )

    private val cacheKey = "${fakeTemplate.source.commit}.zip"

    private fun templateRequest(force: Boolean = false, outputDir: String = ".", offline: Boolean = false) =
        ProjectRequest(
            name = "Foo",
            packageId = "org.foo.app",
            source = ProjectSource.FromTemplate(fakeTemplate),
            outputDir = outputDir,
            force = force,
            offline = offline
        )

    private fun request(vararg args: String): ProjectRequest =
        (parseCommandLine(arrayOf(*args)) as Command.Generate).request

    private fun assertUsageError(vararg args: String, expected: String) {
        val code = run(*args)
        assertEquals(Kmpli.EXIT_USAGE, code, "exit code for ${args.toList()}")
        assertTrue(io.errors.any { it.contains(expected) }, "stderr should mention '$expected': ${io.errors}")
        assertTrue(io.printed.isEmpty(), "nothing belongs on stdout for a usage error: ${io.printed}")
        assertTrue(io.httpCalls.isEmpty(), "nothing may be downloaded for a usage error")
    }

    // --- help and version ---------------------------------------------------------------

    @Test
    fun help_goesToStdoutAndExitsZero() {
        assertEquals(Kmpli.EXIT_OK, run("--help"))
        assertTrue(io.printed.any { it.startsWith("Usage:") })
        assertTrue(io.errors.isEmpty())
    }

    @Test
    fun version_printsTheBuildVersion() {
        assertEquals(Kmpli.EXIT_OK, run("-v"))
        assertEquals(listOf("kmpli $KMPLI_VERSION"), io.printed)
    }

    @Test
    fun version_takesPrecedenceOverHelp() {
        run("--help", "--version")
        assertTrue(io.printed.single().contains(KMPLI_VERSION))
    }

    @Test
    fun help_documentsEveryOption() {
        run("--help")
        val text = io.printed.joinToString("\n")
        for (option in OPTIONS) assertTrue(text.contains(option.name), "help omits ${option.name}")
        assertTrue(text.contains("${ProjectRules.MAX_PACKAGE_ID_LENGTH}"), "help should state the package ID limit")
        assertTrue(text.contains("spaces"), "help should say names may contain spaces")
    }

    @Test
    fun help_documentsTheExitCodes() {
        run("--help")
        val text = io.printed.joinToString("\n")
        assertTrue(text.contains("1 generation failed") && text.contains("2 invalid command line"), text)
    }

    // --- shell completions --------------------------------------------------------------

    @Test
    fun completions_nameEveryOptionAndTemplate() {
        for (shell in Shell.entries) {
            assertEquals(Kmpli.EXIT_OK, run("--completions=${shell.id}"))
            val text = io.printed.joinToString("\n")
            for (option in OPTIONS) {
                assertTrue(text.contains(option.name), "${shell.id} completion omits ${option.name}")
            }
            for (template in Template.all) {
                assertTrue(text.contains(template.id), "${shell.id} completion omits ${template.id}")
            }
            assertTrue(io.errors.isEmpty())
            setup()
        }
    }

    @Test
    fun completions_acceptTheShellAsASeparateValue() {
        assertEquals(Kmpli.EXIT_OK, run("--completions", "bash"))
        assertTrue(io.printed.single().contains("complete -F _kmpli kmpli"))
    }

    @Test
    fun completions_refuseAnUnknownShell() =
        assertUsageError("--completions=powershell", expected = "Unknown shell: 'powershell'")

    @Test
    fun completions_cannotBeCombinedWithAnotherOption() =
        assertUsageError("--completions=fish", "--offline", expected = "--completions cannot be combined with --offline")

    // --- strict argument contract -------------------------------------------------------

    @Test
    fun unknownOption_isAUsageError() = assertUsageError("--bogus", expected = "Unknown option: --bogus")

    @Test
    fun aTypoIsReportedWithASuggestion() {
        assertUsageError("--nmae=Foo", expected = "Did you mean --name?")
    }

    @Test
    fun anOptionWithAnExtraSuffixIsNotAcceptedAsTheOption() {
        assertUsageError("--nameXYZ=Foo", expected = "Unknown option: --nameXYZ")
    }

    @Test
    fun aStrayArgumentIsAUsageError() = assertUsageError("MyApp", expected = "Unexpected argument: 'MyApp'")

    @Test
    fun anOptionGivenTwiceIsAUsageError() {
        assertUsageError("--name=A", "--name=B", expected = "--name was given more than once")
    }

    @Test
    fun aMissingValueIsAUsageError() {
        assertUsageError("--name", expected = "--name needs a value")
        setup()
        assertUsageError("--name=", "--pid=org.example.app", expected = "--name needs a value")
        setup()
        assertUsageError("--name", "--version", expected = "--name needs a value")
    }

    @Test
    fun aSwitchGivenAValueIsAUsageError() {
        assertUsageError("--include-tests=yes", expected = "--include-tests does not take a value")
    }

    @Test
    fun templateWithPlatformsIsAConflict() {
        assertUsageError("--template=library", "--platforms=android", expected = "cannot be combined with --platforms")
    }

    @Test
    fun templateWithIncludeTestsIsAConflict() {
        assertUsageError("--template=library", "--include-tests", expected = "cannot be combined with --include-tests")
    }

    @Test
    fun templateWithBuildSystemIsAConflict() {
        assertUsageError("--template=library", "--build-system=kotlin", expected = "cannot be combined with --build-system")
    }

    @Test
    fun everyInvalidValueIsAUsageError() {
        val badInputs = listOf(
            arrayOf("--name=!!!"),
            arrayOf("--name=1App"),
            arrayOf("--name=Foo", "--pid=org.Example.app"),
            arrayOf("--name=Foo", "--pid=app"),
            arrayOf("--name=Foo", "--pid=org.class.app"),
            arrayOf("--name=Foo", "--pid=org." + "a".repeat(120)),
            arrayOf("--name=Foo", "--template=nope"),
            arrayOf("--name=Foo", "--platforms=bogus"),
            arrayOf("--name=Foo", "--platforms=a,,b"),
            arrayOf("--name=Foo", "--platforms=ios(x"),
            arrayOf("--name=Foo", "--platforms=android(swiftui)"),
            arrayOf("--name=Foo", "--platforms=android,android"),
            arrayOf("--name=Foo", "--build-system=maven")
        )
        for (args in badInputs) {
            setup()
            assertEquals(Kmpli.EXIT_USAGE, run(*args), "exit code for ${args.toList()}")
            assertTrue(io.httpCalls.isEmpty(), "no download for ${args.toList()}")
        }
    }

    @Test
    fun aNameWithATrailingSpaceIsAUsageError() {
        assertUsageError("--name=Trail ", "--template=library", expected = "Did you mean 'Trail'?")
    }

    @Test
    fun valuesMayFollowAsSeparateArguments() {
        val parsed = request("--name", "Foo", "--pid", "org.foo.app", "--template", "library", "--output", "out", "--force")
        assertEquals(
            ProjectRequest("Foo", "org.foo.app", ProjectSource.FromTemplate(Template.Library), "out", force = true),
            parsed
        )
    }

    // --- failures ---------------------------------------------------------------------

    @Test
    fun aServerErrorIsReportedOnceWithItsBody() {
        io.failure = HttpStatusException(
            describeHttpFailure(
                "https://kmp.jetbrains.com/generateKmtProject?x",
                400,
                "400 Bad Request: io.ktor.server.plugins.BadRequestException: Project name must not be empty"
            )
        )

        assertEquals(Kmpli.EXIT_FAILED, run("--name=Foo"))
        val reported = io.errors.filter { it.contains("HTTP 400") }
        assertEquals(1, reported.size, io.errors.toString())
        assertEquals("Error: kmp.jetbrains.com returned HTTP 400: Project name must not be empty", reported.single())
    }

    @Test
    fun aTlsFailureAddsTroubleshootingAdvice() {
        io.failure = IllegalStateException("SSL peer certificate or SSH remote key was not OK")
        assertEquals(Kmpli.EXIT_FAILED, run("--name=Foo"))
        assertTrue(io.errors.any { it.contains("ca-certificates") }, io.errors.toString())
    }

    @Test
    fun httpFailureDescriptions_dropTheExceptionNoise() {
        assertEquals(
            "kmp.jetbrains.com returned HTTP 400: 'class' cannot be part of project ID as it is Java keyword",
            describeHttpFailure(
                "https://kmp.jetbrains.com/generateKmtProject",
                400,
                "400 Bad Request: io.ktor.server.plugins.BadRequestException: " +
                    "'class' cannot be part of project ID as it is Java keyword"
            )
        )
    }

    @Test
    fun httpFailureDescriptions_omitHtmlAndEmptyBodies() {
        assertEquals("codeload.github.com returned HTTP 404", describeHttpFailure("https://codeload.github.com/x", 404, "<html>no</html>"))
        assertEquals("codeload.github.com returned HTTP 502", describeHttpFailure("https://codeload.github.com/x", 502, ""))
        assertEquals("codeload.github.com returned HTTP 503", describeHttpFailure("https://codeload.github.com/x", 503, null))
    }

    // --- generation -------------------------------------------------------------------

    @Test
    fun templateGeneration_downloadsThePinnedCommitAndInstallsIt() {
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest()))
        assertEquals(listOf(fakeTemplate.source.url), io.httpCalls)
        val plan = io.installs.single()
        assertEquals(".", plan.outputDir)
        assertEquals("Foo", plan.directoryName)
        assertFalse(plan.force)
    }

    @Test
    fun templateGeneration_reportsTheCommitAndTheVerifiedHash() {
        cli.create(templateRequest())
        assertTrue(io.printed.any { it.contains("Kotlin/fake at commit 0123456789ab (main)") }, io.printed.toString())
        assertTrue(io.printed.any { it == "Verified SHA-256 ${fakeTemplate.source.contentSha256}" }, io.printed.toString())
    }

    @Test
    fun anArchiveThatDoesNotMatchItsPinIsRefused() {
        assertEquals(Kmpli.EXIT_FAILED, run("--template=library", "--name=Foo", "--pid=org.foo.app"))
        assertTrue(io.errors.first().contains("does not match its pinned SHA-256"), io.errors.toString())
        assertTrue(io.installs.isEmpty(), "an unverified archive must never be installed")
    }

    @Test
    fun templateGeneration_plansTheRewriteForTheProject() {
        cli.create(templateRequest())
        val rewrite = io.installs.single().rewrite
        assertTrue(rewrite.replacements.contains("com.jetbrains.kmpapp" to "org.foo.app"), rewrite.toString())
        assertEquals(listOf("com/jetbrains/kmpapp" to "org/foo/app"), rewrite.packageMoves)
    }

    @Test
    fun platformGeneration_keepsTheGeneratorsOutput() {
        run("--name=Bar", "--pid=org.bar.app", "--platforms=android")
        assertEquals(Rewrite(), io.installs.single().rewrite)
    }

    @Test
    fun gitIsPassedThroughToTheInstall() {
        run("--name=Bar", "--pid=org.bar.app", "--git")
        assertTrue(io.installs.single().git)
        assertTrue(io.printed.any { it.contains("git repository") }, io.printed.toString())
    }

    @Test
    fun theFinalPathIsReportedLastWithGitToo() {
        run("--name=Bar", "--pid=org.bar.app", "--output=projects", "--git")
        assertEquals("Created /abs/projects/Bar", io.printed.last())
    }

    @Test
    fun gitWithoutGitInstalledFailsBeforeDownloading() {
        io.hasGit = false
        assertEquals(Kmpli.EXIT_FAILED, run("--name=Bar", "--pid=org.bar.app", "--git"))
        assertTrue(io.errors.first().contains("--git needs git"), io.errors.toString())
        assertTrue(io.httpCalls.isEmpty())
    }

    // --- offline cache -----------------------------------------------------------------

    @Test
    fun aDownloadedArchiveIsCachedUnderItsCommit() {
        cli.create(templateRequest())
        assertTrue(io.cache.getValue(cacheKey).contentEquals(fakeArchive))
    }

    @Test
    fun aVerifiedCachedArchiveIsUsedWithoutTheNetwork() {
        io.cache[cacheKey] = fakeArchive
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest()))
        assertTrue(io.httpCalls.isEmpty(), "a cache hit needs no download")
        assertEquals(1, io.installs.size)
    }

    @Test
    fun aCachedArchiveThatFailsVerificationIsReplaced() {
        io.cache[cacheKey] = "tampered".encodeToByteArray()
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest()))
        assertEquals(1, io.httpCalls.size)
        assertTrue(io.errors.any { it.contains("does not match its pin") }, io.errors.toString())
        assertTrue(io.cache.getValue(cacheKey).contentEquals(fakeArchive))
    }

    @Test
    fun aCachedArchiveThatCannotBeReadIsReplaced() {
        io.cache[cacheKey] = UNREADABLE.encodeToByteArray()
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest()))
        assertEquals(1, io.httpCalls.size)
        assertTrue(io.cache.getValue(cacheKey).contentEquals(fakeArchive))
    }

    @Test
    fun offlineGenerationUsesTheCache() {
        io.cache[cacheKey] = fakeArchive
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest(offline = true)))
        assertTrue(io.httpCalls.isEmpty())
    }

    @Test
    fun offlineGenerationFailsClearlyWhenTheTemplateWasNeverCached() {
        assertEquals(Kmpli.EXIT_FAILED, cli.create(templateRequest(offline = true)))
        assertTrue(io.httpCalls.isEmpty(), "--offline must never touch the network")
        assertTrue(io.errors.first().contains("kmpli --prefetch"), io.errors.toString())
    }

    @Test
    fun offlineNeedsATemplate() {
        assertUsageError("--offline", "--name=Foo", expected = "--offline needs --template")
    }

    @Test
    fun prefetchDownloadsOnlyWhatIsMissing() {
        val other = Template(
            "other", "Other", Pin("Kotlin/other", "main", "f".repeat(40), Sha256.hex(fakeArchive)),
            fakeTemplate.upstream
        )
        io.cache[cacheKey] = fakeArchive
        val prefetcher = Kmpli(io, templates = listOf(fakeTemplate, other), contentSha256 = ::fakeContentSha256)

        assertEquals(Kmpli.EXIT_OK, prefetcher.run(arrayOf("--prefetch")))
        assertEquals(listOf(other.source.url), io.httpCalls)
        assertTrue(io.cache.containsKey("${"f".repeat(40)}.zip"))
        assertTrue(io.printed.last().contains("All 2 templates are cached"), io.printed.toString())
    }

    @Test
    fun prefetchFailsWhenNothingCanBeCached() {
        io.cacheLocation = null
        assertEquals(Kmpli.EXIT_FAILED, Kmpli(io, listOf(fakeTemplate), ::fakeContentSha256).run(arrayOf("--prefetch")))
        assertTrue(io.errors.first().contains("KMPLI_CACHE_DIR"), io.errors.toString())
    }

    @Test
    fun prefetchStandsAlone() {
        assertUsageError("--prefetch", "--offline", expected = "--prefetch cannot be combined with --offline")
    }

    @Test
    fun theFinalPathIsReported() {
        cli.create(templateRequest(outputDir = "projects"))
        assertEquals("Created /abs/projects/Foo", io.printed.last())
    }

    @Test
    fun anExistingTargetIsRefusedBeforeDownloading() {
        io.existing += "./Foo"
        assertEquals(Kmpli.EXIT_FAILED, run("--template=library", "--name=Foo", "--pid=org.foo.app"))
        assertTrue(io.errors.first().contains("./Foo already exists"), io.errors.toString())
        assertTrue(io.errors.first().contains("--force"), io.errors.toString())
        assertTrue(io.httpCalls.isEmpty(), "nothing should be downloaded")
        assertTrue(io.installs.isEmpty())
    }

    @Test
    fun forceReplacesAnExistingTarget() {
        io.existing += "./Foo"
        assertEquals(Kmpli.EXIT_OK, cli.create(templateRequest(force = true)))
        assertTrue(io.installs.single().force)
    }

    @Test
    fun forceRefusesATargetThatIsNotAProjectBeforeDownloading() {
        io.existing += "./Foo"
        io.forceRefusals["./Foo"] = "--force only replaces an empty directory or a project, so it will not replace ./Foo"
        assertUsageError(
            "--template=library", "--name=Foo", "--pid=org.foo.app", "--force",
            expected = "it will not replace ./Foo"
        )
        assertTrue(io.installs.isEmpty())
    }

    @Test
    fun platformGeneration_requestsTheGeneratorWithTheSpec() {
        assertEquals(Kmpli.EXIT_OK, run("--name=Bar", "--pid=org.bar.app", "--platforms=desktop,server", "--include-tests"))
        val url = io.httpCalls.single()
        assertTrue(url.startsWith("https://kmp.jetbrains.com/generateKmtProject?name=Bar&id=org.bar.app&spec="), url)
        assertTrue(url.contains("include_tests"), url)
    }

    @Test
    fun defaultsAreAppliedWhenNameAndPackageAreOmitted() {
        val parsed = request("--template=library")
        assertEquals("CMPProject", parsed.name)
        assertEquals("org.cmp.cmpproject", parsed.packageId)
        assertEquals(".", parsed.outputDir)
    }

    @Test
    fun theDefaultPackageIdIsTheSameInTemplateAndPlatformModes() {
        run("--name=My-App_Test")
        assertTrue(io.httpCalls.single().contains("id=org.cmp.myapptest"), io.httpCalls.single())
    }

    // --- updates ----------------------------------------------------------------------

    private val latestRelease = "https://api.github.com/repos/chornge/kmpli/releases/latest"

    @Test
    fun update_explainsHowToInstallANewerRelease() {
        io.responses[latestRelease] = """{"tag_name": "v99.0.0", "name": "v99.0.0"}"""
        assertEquals(Kmpli.EXIT_OK, run("--update"))
        val text = io.printed.joinToString("\n")
        assertTrue(text.contains("kmpli v99.0.0 is available; this is $KMPLI_VERSION"), text)
        assertTrue(text.contains("brew upgrade kmpli") && text.contains("scoop update kmpli"), text)
    }

    @Test
    fun update_saysSoWhenAlreadyCurrent() {
        io.responses[latestRelease] = """{"tag_name": "$KMPLI_VERSION"}"""
        assertEquals(Kmpli.EXIT_OK, run("--update"))
        assertEquals(listOf("kmpli $KMPLI_VERSION is up to date."), io.printed)
    }

    @Test
    fun update_failsOnAnUnreadableResponse() {
        io.responses[latestRelease] = "<html>rate limited</html>"
        assertEquals(Kmpli.EXIT_FAILED, run("--update"))
    }

    @Test
    fun update_standsAlone() = assertUsageError("--update", "--name=Foo", expected = "--update cannot be combined with --name")

    @Test
    fun versionsCompareNumerically() {
        assertEquals(listOf(1, 10, 0), versionParts("v1.10.0"))
        assertEquals(null, versionParts("1.10.0"))
        assertTrue(compareVersions(listOf(1, 10, 0), listOf(1, 9, 9)) > 0)
        assertEquals(0, compareVersions(listOf(1, 8, 0), listOf(1, 8, 0)))
    }

    // --- url building -----------------------------------------------------------------

    @Test
    fun buildUrl_omitsBuildSystemForGradle() {
        val platforms = ProjectRules.parsePlatforms("android")
        val url = cli.buildUrl("Foo", "org.foo.app", platforms, false)
        assertEquals(url, cli.buildUrl("Foo", "org.foo.app", platforms, false, BuildSystem.GRADLE))
        assertFalse(url.contains("build_system"), url)
    }

    @Test
    fun buildUrl_emitsBuildSystemForKotlin() {
        val url = cli.buildUrl("Foo", "org.foo.app", ProjectRules.parsePlatforms("android"), false, BuildSystem.KOTLIN)
        assertTrue(url.contains("build_system") && url.contains("kotlin"), url)
    }

    @Test
    fun buildUrl_encodesNameAndPackageId() {
        val url = cli.buildUrl("My Project", "org.my.project", ProjectRules.parsePlatforms("android"), false)
        assertTrue(url.contains("name=My%20Project"), url)
    }

    @Test
    fun buildUrl_includesTestsOnlyWhenRequested() {
        val platforms = ProjectRules.parsePlatforms("android")
        assertTrue(cli.buildUrl("Foo", "org.foo.app", platforms, true).contains("include_tests"))
        assertFalse(cli.buildUrl("Foo", "org.foo.app", platforms, false).contains("include_tests"))
    }

    @Test
    fun buildUrl_usesAnEngineForServerAndAUiForEverythingElse() {
        val url = cli.buildUrl("T", "org.t.app", ProjectRules.parsePlatforms("ios(swiftui),server"), false)
        assertTrue(url.contains("swiftui"), url)
        assertTrue(url.contains("engine") && url.contains("ktor"), url)
    }

    // --- version contract ---------------------------------------------------------------

    @Test
    fun version_isSemverWithAVPrefix() {
        assertTrue(Regex("""^v\d+\.\d+\.\d+$""").matches(KMPLI_VERSION), "appVersion was '$KMPLI_VERSION'")
    }

    private companion object {
        const val UNREADABLE = "not-a-zip"

        // The archives here are not zips, so their bytes stand in for their contents.
        fun fakeContentSha256(archive: ByteArray): String =
            if (archive.decodeToString() == UNREADABLE) generationFailed("not a usable zip") else Sha256.hex(archive)
    }
}
