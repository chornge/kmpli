package io.chornge.kmpli

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class Kmpli(private val io: Platform = Platform()) {

    companion object {
        const val EXIT_OK = 0
        const val EXIT_FAILED = 1
        const val EXIT_USAGE = 2
    }

    fun run(args: Array<String>): Int = execute {
        when (val command = parseCommandLine(args)) {
            Command.Help -> printHelp()
            Command.Version -> io.printLine("kmpli $KMPLI_VERSION")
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
        if (!request.force) {
            io.existingTarget(request.outputDir, request.name)?.let { existing ->
                generationFailed(
                    "$existing already exists. Use --force to replace it, or --output to generate elsewhere."
                )
            }
        }
        val (archive, rewrite) = when (val source = request.source) {
            is ProjectSource.FromTemplate -> downloadTemplate(request, source.template)
            is ProjectSource.FromPlatforms -> downloadFromGenerator(request, source)
        }
        val path = io.install(archive, InstallPlan(request.outputDir, request.name, request.force, rewrite))
        io.printLine("Created $path")
    }

    private suspend fun downloadTemplate(request: ProjectRequest, template: Template): Pair<ByteArray, Rewrite> {
        io.printLine("Generating ${request.name} from template ${template.id} (${template.description})")
        io.printLine("Source: ${template.source.label}")
        val archive = io.download(template.source.url)
        verify(template, archive)
        val rewrite = Rewrite(
            replacements = listOf(
                template.oldPackageId to request.packageId,
                "KotlinProject" to request.name,
                "KMP-App-Template" to request.name
            ),
            packageMoves = listOf(template.oldPackageId.replace('.', '/') to request.packageId.replace('.', '/'))
        )
        return archive to rewrite
    }

    private fun verify(template: Template, archive: ByteArray) {
        val actual = Sha256.hex(archive)
        if (actual != template.source.sha256) {
            generationFailed(
                "The ${template.id} archive does not match its pinned SHA-256, so it was not used.\n" +
                    "  expected ${template.source.sha256}\n  received $actual"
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
        return io.download(url) to Rewrite()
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
            // Omitted at the default, as the web wizard does, so Gradle URLs keep their established shape.
            if (buildSystem != BuildSystem.GRADLE) put("build_system", JsonPrimitive(buildSystem.id))
        }

        val encodedSpec = io.urlEncode(Json.encodeToString(spec))
        return "https://kmp.jetbrains.com/generateKmtProject" +
            "?name=${io.urlEncode(name)}&id=${io.urlEncode(id)}&spec=$encodedSpec"
    }
}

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
      --force              Replace an existing project directory of the same name
      --help, -h           Show this help
      --version, -v        Show the installed version

    Exit codes: 0 success, 1 generation failed, 2 invalid command line.
"""
