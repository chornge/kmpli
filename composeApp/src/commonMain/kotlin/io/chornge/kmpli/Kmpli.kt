package io.chornge.kmpli

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class Kmpli(
    private val io: Platform = Platform(),
    private val templates: List<Template> = Template.all,
    private val contentSha256: (ByteArray) -> String = ::archiveContentSha256
) {

    companion object {
        const val EXIT_OK = 0
        const val EXIT_FAILED = 1
        const val EXIT_USAGE = 2
    }

    fun run(args: Array<String>): Int = execute {
        when (val command = parseCommandLine(args)) {
            Command.Help -> printHelp()
            Command.Version -> io.printLine("kmpli $KMPLI_VERSION")
            Command.Prefetch -> prefetch()
            Command.Update -> checkForUpdate()
            is Command.Completions -> io.printLine(completionScript(command.shell))
            is Command.Generate -> generate(command.request)
        }
    }

    fun create(request: ProjectRequest): Int = execute { generate(request) }

    @Suppress("TooGenericExceptionCaught")
    private fun execute(block: suspend () -> Unit): Int = runBlocking {
        try {
            block()
            EXIT_OK
        } catch (e: InvalidInputException) {
            io.printError("Error: ${e.message}")
            io.printError("Run 'kmpli --help' for usage.")
            EXIT_USAGE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            io.printError("Error: ${e.message ?: e::class.simpleName}")
            tlsHint(e.message).forEach(io::printError)
            EXIT_FAILED
        }
    }

    private fun printHelp() {
        HELP.trimIndent().lines().forEach(io::printLine)
    }

    private suspend fun generate(request: ProjectRequest) {
        ProjectRules.resourcePackageError(request.name, request.source)?.let(::invalidInput)
        io.existingTarget(request.outputDir, request.name)?.let { existing ->
            if (!request.force) {
                generationFailed(
                    "${existing.path} already exists. Use --force to replace it, or --output to generate elsewhere."
                )
            }
            existing.forceRefusal?.let(::invalidInput)
        }
        if (request.git && !io.gitAvailable()) generationFailed("--git needs git on your PATH")
        val (archive, rewrite) = when (val source = request.source) {
            is ProjectSource.FromTemplate -> downloadTemplate(request, source.template)
            is ProjectSource.FromPlatforms -> downloadFromGenerator(request, source)
        }
        val plan = InstallPlan(request.outputDir, request.name, request.force, rewrite, request.git)
        val path = io.install(archive, plan)
        if (request.git) io.printLine("Initialized a git repository with the generated files as its first commit")
        // Scripts read the project's path from the last line.
        io.printLine("Created $path")
    }

    private suspend fun downloadTemplate(request: ProjectRequest, template: Template): Pair<ByteArray, Rewrite> {
        io.printLine("Generating ${request.name} from template ${template.id} (${template.description})")
        io.printLine("Source: ${template.source.label}")
        val archive = cachedArchive(template) ?: if (request.offline) {
            generationFailed(
                "Template ${template.id} is not in the offline cache (${io.cacheLocation() ?: "unavailable"}). " +
                    "Run 'kmpli --prefetch' while online first."
            )
        } else {
            downloadArchive(template).also { io.writeCache(cacheKey(template), it) }
        }
        return archive to templateRewrite(template, ProjectIdentity(request.name, request.packageId))
    }

    private fun cacheKey(template: Template) = "${template.source.commit}.zip"

    private fun cachedArchive(template: Template): ByteArray? {
        val cached = io.readCache(cacheKey(template))
        // An unreadable cached archive is downloaded again, like one with the wrong files.
        val verified = cached != null &&
            runCatching { contentSha256(cached) }.getOrNull() == template.source.contentSha256
        when {
            verified ->
                io.printLine("Using the cached archive, verified against SHA-256 ${template.source.contentSha256}")
            cached != null -> io.printError("Ignoring a cached ${template.id} archive that does not match its pin")
        }
        return cached.takeIf { verified }
    }

    private suspend fun downloadArchive(template: Template): ByteArray {
        io.printLine("Downloading ${template.source.url}")
        return io.download(template.source.url).also { verify(template, it) }
    }

    private suspend fun prefetch() {
        val location = io.cacheLocation()
            ?: generationFailed("There is nowhere to cache templates: set KMPLI_CACHE_DIR or HOME")
        for (template in templates) {
            io.printLine("${template.id}: ${template.source.label}")
            if (cachedArchive(template) == null && !io.writeCache(cacheKey(template), downloadArchive(template))) {
                generationFailed("Could not write to the template cache at $location")
            }
        }
        io.printLine("All ${templates.size} templates are cached in $location, ready for --offline.")
    }

    private fun verify(template: Template, archive: ByteArray) {
        val actual = contentSha256(archive)
        if (actual != template.source.contentSha256) {
            generationFailed(
                "The ${template.id} archive does not match its pinned SHA-256, so it was not used.\n" +
                    "  expected ${template.source.contentSha256}\n  received $actual"
            )
        }
        io.printLine("Verified SHA-256 $actual")
    }

    private suspend fun downloadFromGenerator(
        request: ProjectRequest,
        source: ProjectSource.FromPlatforms
    ): Pair<ByteArray, Rewrite> {
        val targets = source.platforms.joinToString(", ") { platform ->
            platform.ui?.let { "${platform.name} ($it)" } ?: platform.name
        }
        val tests = if (source.includeTests) ", including tests" else ""
        io.printLine("Generating ${request.name} for $targets with ${source.buildSystem.label}$tests")
        val url = buildUrl(request.name, request.packageId, source.platforms, source.includeTests, source.buildSystem)
        io.printLine("Downloading $url")
        return io.download(url) to Rewrite()
    }

    private suspend fun checkForUpdate() {
        val body = io.download(LATEST_RELEASE).decodeToString()
        val latest = runCatching { Json.parseToJsonElement(body).jsonObject["tag_name"]?.jsonPrimitive?.content }
            .getOrNull()
            ?.takeIf { versionParts(it) != null }
            ?: generationFailed("Could not read the latest release from $LATEST_RELEASE")
        val installed = versionParts(KMPLI_VERSION)
        val newest = versionParts(latest)
        when {
            installed == null || newest == null -> generationFailed("Cannot compare $KMPLI_VERSION with $latest")
            compareVersions(newest, installed) <= 0 -> io.printLine("kmpli $KMPLI_VERSION is up to date.")
            else -> UPDATE_INSTRUCTIONS.trimIndent().replace("{latest}", latest).lines().forEach(io::printLine)
        }
    }

    fun buildUrl(
        name: String,
        id: String,
        platforms: List<PlatformConfig>,
        tests: Boolean,
        buildSystem: BuildSystem = BuildSystem.GRADLE
    ): String {
        val targets = buildJsonObject {
            platforms.forEach {
                if (it.name == "server") {
                    put("server", buildJsonObject { put("engine", JsonArray(listOf(JsonPrimitive("ktor")))) })
                } else {
                    put(it.name, buildJsonObject { put("ui", JsonArray(listOf(JsonPrimitive(it.ui ?: "compose")))) })
                }
            }
        }

        val spec = buildJsonObject {
            put("template_id", JsonPrimitive("kmt"))
            put("targets", targets)
            if (tests) put("include_tests", JsonPrimitive(true))
            // Omitted at the default, as the web wizard does.
            if (buildSystem != BuildSystem.GRADLE) put("build_system", JsonPrimitive(buildSystem.id))
        }

        val encodedSpec = io.urlEncode(Json.encodeToString(spec))
        return "https://kmp.jetbrains.com/generateKmtProject" +
            "?name=${io.urlEncode(name)}&id=${io.urlEncode(id)}&spec=$encodedSpec"
    }
}

private const val LATEST_RELEASE = "https://api.github.com/repos/chornge/kmpli/releases/latest"

private val UPDATE_INSTRUCTIONS = """
    kmpli {latest} is available; this is $KMPLI_VERSION.
    Update it with whichever tool installed it:
      Homebrew:        brew upgrade kmpli
      Scoop:           scoop update kmpli
      Docker:          docker pull ghcr.io/chornge/kmpli
      Install script:  rerun it, as described at https://github.com/chornge/kmpli#updating
    Release notes: https://github.com/chornge/kmpli/releases/tag/{latest}
"""

internal fun versionParts(version: String): List<Int>? =
    Regex("""v(\d+)\.(\d+)\.(\d+)""").matchEntire(version)?.groupValues?.drop(1)?.map { it.toInt() }

internal fun compareVersions(a: List<Int>, b: List<Int>): Int =
    a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0

private val HELP = """
    Usage: kmpli [options]
           kmpli                (no options: interactive wizard)

    Options:
      --name TEXT          Project name: Latin letters, digits, spaces, '_' and '-', starting
                           with a letter (1-${ProjectRules.MAX_NAME_LENGTH} chars). Default: ${ProjectRules.DEFAULT_NAME}
      --pid TEXT           Package ID with at least two segments, e.g. com.example.app
                           (max ${ProjectRules.MAX_PACKAGE_ID_LENGTH} chars). Default: org.cmp.<name>
      --template ID        Start from a template: ${Template.availableTemplates()}
      --platforms LIST     Comma-separated targets, each NAME or NAME(UI):
                           android, ios(compose|swiftui), desktop, web(compose|react), server
                           Default: ${ProjectRules.DEFAULT_PLATFORMS}
      --build-system ID    gradle (default) or kotlin, for --platforms only
      --include-tests      Include sample tests, for --platforms only
      --output DIR         Directory to create the project in. Default: the current directory
      --force              Replace an existing project directory of the same name: one that is
                           empty or has settings.gradle.kts, settings.gradle or project.yaml
      --git                Initialize a git repository and commit the generated project
      --offline            Use only the template cache, never the network (--template only)
      --prefetch           Download every pinned template into the cache, then exit
      --update             Check for a newer release and say how to install it
      --completions SHELL  Print shell completions for bash, zsh or fish, then exit
      --help, -h           Show this help
      --version, -v        Show the installed version

    Exit codes: 0 success, 1 generation failed, 2 invalid command line.
"""
