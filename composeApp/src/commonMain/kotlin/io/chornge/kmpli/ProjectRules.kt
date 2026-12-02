package io.chornge.kmpli

data class PlatformConfig(val name: String, val ui: String? = null)

enum class BuildSystem(val id: String, val label: String) {
    GRADLE("gradle", "Gradle"),
    KOTLIN("kotlin", "the Kotlin Toolchain")
}

sealed interface ProjectSource {
    data class FromTemplate(val template: Template) : ProjectSource

    data class FromPlatforms(
        val platforms: List<PlatformConfig>,
        val includeTests: Boolean = false,
        val buildSystem: BuildSystem = BuildSystem.GRADLE
    ) : ProjectSource
}

data class ProjectRequest(
    val name: String,
    val packageId: String,
    val source: ProjectSource,
    val outputDir: String = ".",
    val force: Boolean = false,
    val offline: Boolean = false,
    val git: Boolean = false
)

// Mirrors what kmp.jetbrains.com enforces, so any input accepted here is accepted by the generator.
object ProjectRules {
    const val DEFAULT_NAME = "CMPProject"
    const val MAX_NAME_LENGTH = 50
    const val MAX_PACKAGE_ID_LENGTH = 100
    const val DEFAULT_PLATFORMS = "android(compose),ios(compose)"

    private const val DEFAULT_PACKAGE_PREFIX = "org.cmp"
    private const val FALLBACK_SEGMENT = "project"

    private val NAME_CHARACTERS = Regex("[A-Za-z0-9 _-]+")
    private val PACKAGE_SEGMENT = Regex("[a-z][a-z0-9_]*")

    // The Java keywords kmp.jetbrains.com rejects, plus Kotlin's hard keywords and Java's literals.
    // The generator accepts the Kotlin ones, but `package org.fun.app` does not compile.
    private val RESERVED_SEGMENTS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
        "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
        "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
        "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
        "volatile", "while", "as", "false", "fun", "in", "is", "null", "object", "true", "typealias",
        "typeof", "val", "var", "when"
    )

    val UI_OPTIONS: Map<String, List<String>> = linkedMapOf(
        "android" to listOf("compose"),
        "ios" to listOf("compose", "swiftui"),
        "desktop" to listOf("compose"),
        "web" to listOf("compose", "react"),
        "server" to emptyList()
    )

    fun nameError(name: String): String? = when {
        name.isEmpty() -> "Project name must not be empty"
        name.trim() != name -> surroundingWhitespaceError(name)
        name.length > MAX_NAME_LENGTH ->
            "Project name is ${name.length} characters long; the limit is $MAX_NAME_LENGTH"
        name[0] !in 'a'..'z' && name[0] !in 'A'..'Z' -> "Project name must start with a Latin letter: '$name'"
        !NAME_CHARACTERS.matches(name) ->
            "Project name may only contain Latin letters, digits, spaces, '_' and '-': '$name'"
        else -> null
    }

    /**
     * Why [name] cannot be used for a project with Compose resources, or null when it can. Their
     * package comes from the name, and `import class.shared.generated.resources.Res` does not
     * compile.
     */
    fun resourcePackageError(name: String, source: ProjectSource): String? {
        val usesResources = when (source) {
            is ProjectSource.FromTemplate -> source.template.upstream.resourcePackage != null
            is ProjectSource.FromPlatforms -> source.platforms.any { it.ui == "compose" }
        }
        val resourcePackage = ProjectIdentity.resourcePackageOf(name)
        return if (usesResources && resourcePackage in RESERVED_SEGMENTS) {
            "'$name' would put the project's Compose resources in package '$resourcePackage', " +
                "a Java or Kotlin keyword, which does not compile. Choose another name"
        } else {
            null
        }
    }

    private fun surroundingWhitespaceError(name: String): String {
        val trimmed = name.trim()
        val hint = if (nameError(trimmed) == null) " Did you mean '$trimmed'?" else ""
        return "Project name must not start or end with whitespace: '$name'.$hint"
    }

    fun packageIdError(packageId: String): String? {
        val segments = packageId.split('.')
        val reserved = segments.firstOrNull { it in RESERVED_SEGMENTS }
        return when {
            packageId.isEmpty() -> "Package ID must not be empty"
            packageId.length > MAX_PACKAGE_ID_LENGTH ->
                "Package ID is ${packageId.length} characters long; the limit is $MAX_PACKAGE_ID_LENGTH"
            segments.size < 2 -> "Package ID must contain at least one '.', e.g. com.example.app: '$packageId'"
            segments.any { !PACKAGE_SEGMENT.matches(it) } ->
                "Each part of a package ID must start with a lowercase Latin letter and contain only " +
                    "lowercase Latin letters, digits and '_': '$packageId'"
            reserved != null -> "'$reserved' is a Java or Kotlin keyword and cannot be part of a package ID"
            else -> null
        }
    }

    fun defaultPackageId(name: String): String {
        val segment = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        val usable = segment.isNotEmpty() && segment[0] !in '0'..'9' && segment !in RESERVED_SEGMENTS
        return "$DEFAULT_PACKAGE_PREFIX.${if (usable) segment else FALLBACK_SEGMENT}"
    }

    fun parsePlatforms(input: String?): List<PlatformConfig> {
        val raw = input?.takeIf { it.isNotBlank() } ?: DEFAULT_PLATFORMS
        val entry = Regex("""(\w+)\s*(\(\s*([^)\s]+)\s*\))?""")
        val parsed = raw.split(",").map { part ->
            val text = part.trim()
            val match = entry.matchEntire(text) ?: invalidInput(
                if (text.isEmpty()) {
                    "Empty platform entry in '$raw'. Expected a comma-separated list, e.g. \"android,ios(swiftui)\""
                } else {
                    "Invalid platform entry: '$text'. Expected NAME or NAME(UI), e.g. \"android\" or \"ios(swiftui)\""
                }
            )
            val (rawName, _, rawUi) = match.destructured
            val name = rawName.lowercase()
            val uis = UI_OPTIONS[name]
                ?: invalidInput("Invalid platform: '$name'. Valid platforms: ${UI_OPTIONS.keys.joinToString(", ")}")
            val ui = rawUi.lowercase().ifEmpty { uis.firstOrNull() }
            if (ui != null && uis.isNotEmpty() && ui !in uis) {
                invalidInput("Invalid UI '$ui' for platform '$name'. Valid options: ${uis.joinToString(", ")}")
            }
            PlatformConfig(name, ui.takeIf { uis.isNotEmpty() })
        }
        val repeated = parsed.groupBy { it.name }.filterValues { it.size > 1 }.keys
        if (repeated.isNotEmpty()) invalidInput("Platform listed more than once: ${repeated.joinToString(", ")}")
        return parsed
    }

    fun parseBuildSystem(value: String?): BuildSystem {
        val resolved = value?.takeIf { it.isNotBlank() } ?: return BuildSystem.GRADLE
        return BuildSystem.entries.firstOrNull { it.id == resolved.lowercase() } ?: invalidInput(
            "Invalid build system: '$resolved'. Valid options: ${BuildSystem.entries.joinToString(", ") { it.id }}"
        )
    }
}
