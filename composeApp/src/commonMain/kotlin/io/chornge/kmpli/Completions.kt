package io.chornge.kmpli

private val TEMPLATE_VALUES = Template.all.map { it.id }
private val PLATFORM_VALUES = ProjectRules.UI_OPTIONS.flatMap { (platform, uis) ->
    if (uis.isEmpty()) listOf(platform) else uis.map { ui -> "$platform($ui)" }
}
private val BUILD_SYSTEM_VALUES = BuildSystem.entries.map { it.id }

internal fun completionScript(shell: Shell): String = when (shell) {
    Shell.BASH -> bashCompletions()
    Shell.ZSH -> zshCompletions()
    Shell.FISH -> fishCompletions()
}

private fun valuesFor(option: String): List<String>? = when (option) {
    "--template" -> TEMPLATE_VALUES
    "--platforms" -> PLATFORM_VALUES
    "--build-system" -> BUILD_SYSTEM_VALUES
    "--completions" -> Shell.entries.map { it.id }
    else -> null
}

private fun bashCompletions(): String {
    val options = OPTIONS.joinToString(" ") { it.name }
    val cases = OPTIONS.mapNotNull { option ->
        val values = valuesFor(option.name) ?: return@mapNotNull null
        val words = values.joinToString(" ")
        """            ${option.name}) COMPREPLY=( """ +
            """$(compgen -W "$words" -- "${'$'}cur") ); return 0 ;;"""
    }.joinToString("\n")
    return """
        # bash completion for kmpli
        _kmpli() {
            local cur prev
            COMPREPLY=()
            cur="${'$'}{COMP_WORDS[COMP_CWORD]}"
            prev="${'$'}{COMP_WORDS[COMP_CWORD-1]}"
            case "${'$'}prev" in
        $cases
            esac
            if [[ "${'$'}cur" == -* ]]; then
                COMPREPLY=( $(compgen -W "$options" -- "${'$'}cur") )
            fi
        }
        complete -F _kmpli kmpli
    """.trimIndent()
}

private fun zshCompletions(): String {
    val arguments = OPTIONS.joinToString(" \\\n") { option ->
        val name = option.name
        val values = valuesFor(name)
        val argument = when {
            values != null -> ":${name.removePrefix("--")}:(${values.joinToString(" ")})"
            option.takesValue -> ":${name.removePrefix("--")}:"
            else -> ""
        }
        "    '$name[${name.removePrefix("--")}]$argument'"
    }
    val aliases = OPTIONS.mapNotNull { option ->
        option.alias?.let { "    '$it[${option.name.removePrefix("--")}]'" }
    }.joinToString(" \\\n")
    return """
        #compdef kmpli

        _arguments \
        $arguments \
        $aliases
    """.trimIndent()
}

private fun fishCompletions(): String = OPTIONS.flatMap { option ->
    val short = option.alias?.removePrefix("-")?.let { " -s $it" }.orEmpty()
    val required = if (option.takesValue) " -r" else ""
    val values = valuesFor(option.name)
    val choices = values?.joinToString(" ")?.let { " -a '$it'" }.orEmpty()
    listOf(
        "complete -c kmpli -l ${option.name.removePrefix("--")}$short$required$choices -d '${option.name}'"
    )
}.joinToString("\n")
