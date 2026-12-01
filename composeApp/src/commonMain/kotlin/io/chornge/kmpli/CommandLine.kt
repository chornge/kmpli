package io.chornge.kmpli

sealed interface Command {
    data object Help : Command
    data object Version : Command
    data class Generate(val request: ProjectRequest) : Command
}

internal class Option(val name: String, val takesValue: Boolean, val alias: String? = null)

internal val OPTIONS = listOf(
    Option("--name", takesValue = true),
    Option("--pid", takesValue = true),
    Option("--template", takesValue = true),
    Option("--platforms", takesValue = true),
    Option("--build-system", takesValue = true),
    Option("--include-tests", takesValue = false),
    Option("--output", takesValue = true),
    Option("--force", takesValue = false),
    Option("--help", takesValue = false, alias = "-h"),
    Option("--version", takesValue = false, alias = "-v")
)

private val TEMPLATE_CONFLICTS = listOf(
    "--platforms" to "a template already decides its platforms",
    "--include-tests" to "it only applies to --platforms generation",
    "--build-system" to "each template id already names its build system"
)

fun parseCommandLine(args: Array<String>): Command {
    val options = parseOptions(args)
    return when {
        "--version" in options -> Command.Version
        "--help" in options -> Command.Help
        else -> Command.Generate(toRequest(options))
    }
}

internal fun parseOptions(args: Array<String>): Map<String, String?> {
    val found = linkedMapOf<String, String?>()
    var i = 0
    while (i < args.size) {
        val option = optionFor(args[i])
        if (option.name in found) invalidInput("${option.name} was given more than once")
        val (value, consumed) = readValue(option, args[i], args.getOrNull(i + 1))
        found[option.name] = value
        i += consumed
    }
    return found
}

private fun optionFor(arg: String): Option {
    if (!arg.startsWith("-")) {
        invalidInput("Unexpected argument: '$arg'. Every value belongs to an option, e.g. --name=\"$arg\"")
    }
    val key = arg.substringBefore('=')
    return OPTIONS.firstOrNull { key == it.name || key == it.alias } ?: invalidInput(unknownOption(key))
}

private fun readValue(option: Option, arg: String, next: String?): Pair<String?, Int> {
    val inline = if ('=' in arg) arg.substringAfter('=') else null
    if (!option.takesValue) {
        if (inline != null) invalidInput("${option.name} does not take a value")
        return null to 1
    }
    val separate = next?.takeUnless { inline != null || it.startsWith("-") }
    val value = inline ?: separate
    if (value.isNullOrBlank()) invalidInput("${option.name} needs a value")
    return value to if (separate != null) 2 else 1
}

private fun unknownOption(key: String): String {
    val names = OPTIONS.map { it.name }
    val suggestion = names.firstOrNull { key.startsWith(it) } ?: names.minBy { editDistance(key, it) }
        .takeIf { editDistance(key, it) <= 2 }
    return "Unknown option: $key" + (suggestion?.let { ". Did you mean $it?" } ?: "")
}

private fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitution)
        }
        previous = current
    }
    return previous[b.length]
}

private fun toRequest(options: Map<String, String?>): ProjectRequest {
    val templateId = options["--template"]
    if (templateId != null) {
        TEMPLATE_CONFLICTS.firstOrNull { it.first in options }?.let { (flag, reason) ->
            invalidInput("--template cannot be combined with $flag: $reason")
        }
    }

    val source = if (templateId != null) {
        val template = Template.fromId(templateId)
            ?: invalidInput("Unknown template: '$templateId'. Available: ${Template.availableTemplates()}")
        ProjectSource.FromTemplate(template)
    } else {
        ProjectSource.FromPlatforms(
            platforms = ProjectRules.parsePlatforms(options["--platforms"]),
            includeTests = "--include-tests" in options,
            buildSystem = ProjectRules.parseBuildSystem(options["--build-system"])
        )
    }

    val name = options["--name"] ?: ProjectRules.DEFAULT_NAME
    ProjectRules.nameError(name)?.let(::invalidInput)
    val packageId = options["--pid"] ?: ProjectRules.defaultPackageId(name)
    ProjectRules.packageIdError(packageId)?.let(::invalidInput)

    return ProjectRequest(
        name = name,
        packageId = packageId,
        source = source,
        outputDir = options["--output"] ?: ".",
        force = "--force" in options
    )
}
