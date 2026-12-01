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
        when (val source = request.source) {
            is ProjectSource.FromTemplate -> generateFromTemplate(request, source.template)
            is ProjectSource.FromPlatforms -> generateFromPlatforms(request, source)
        }
        io.printLine("Project generation complete!")
    }

    private suspend fun generateFromTemplate(request: ProjectRequest, template: Template) {
        io.printLine("Generating template: ${template.id} -> ${template.description}")
        val zipBytes = io.httpGetBytes(template.url)
        val extractedDir = io.extractZip(zipBytes, request.name)
        io.replacePlaceholders(extractedDir, request.name, request.packageId, template.oldPackageId)
    }

    private suspend fun generateFromPlatforms(request: ProjectRequest, source: ProjectSource.FromPlatforms) {
        val url = buildUrl(request.name, request.packageId, source.platforms, source.includeTests, source.buildSystem)

        io.printLine("Generating project for platform(s):")
        source.platforms.forEach { io.printLine("• ${it.name}${it.ui?.let { ui -> " ($ui)" } ?: ""}") }
        if (source.includeTests) io.printLine("• including tests")

        val zipBytes = io.httpGetBytes(url)
        val extractedDir = io.extractZip(zipBytes, request.name)
        io.replacePlaceholders(extractedDir, request.name, request.packageId, "org.example.project")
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
      --help, -h           Show this help
      --version, -v        Show the installed version

    Exit codes: 0 success, 1 generation failed, 2 invalid command line.
"""
