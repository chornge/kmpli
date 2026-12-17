package io.chornge.kmpli

enum class Shell(val id: String) {
    BASH("bash"),
    ZSH("zsh"),
    FISH("fish");

    companion object {
        fun fromId(id: String): Shell? = entries.find { it.id == id }
        fun available(): String = entries.joinToString(", ") { it.id }
    }
}

sealed interface Command {
    data object Help : Command
    data object Version : Command
    data object Prefetch : Command
    data object Update : Command
    data class Completions(val shell: Shell) : Command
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
    Option("--offline", takesValue = false),
    Option("--git", takesValue = false),
    Option("--prefetch", takesValue = false),
    Option("--update", takesValue = false),
    Option("--completions", takesValue = true),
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
        "--prefetch" in options -> standalone(options, "--prefetch", Command.Prefetch)
        "--update" in options -> standalone(options, "--update", Command.Update)
        "--completions" in options -> {
            checkStandalone(options, "--completions")
            val value = options["--completions"] ?: invalidInput("--completions needs a shell")
            val shell = Shell.fromId(value)
                ?: invalidInput("Unknown shell: '$value'. Available: ${Shell.available()}")
            Command.Completions(shell)
        }
        else -> Command.Generate(toRequest(options))
    }
}

private fun standalone(options: Map<String, String?>, flag: String, command: Command): Command {
    checkStandalone(options, flag)
    return command
}

private fun checkStandalone(options: Map<String, String?>, flag: String) {
    (options.keys - flag).firstOrNull()?.let { invalidInput("$flag cannot be combined with $it") }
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

    if (templateId == null && "--offline" in options) {
        invalidInput("--offline needs --template: --platforms projects are generated by kmp.jetbrains.com")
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
        force = "--force" in options,
        offline = "--offline" in options,
        git = "--git" in options
    )
}
