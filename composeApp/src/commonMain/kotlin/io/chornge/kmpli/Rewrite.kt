package io.chornge.kmpli

data class Rewrite(
    val replacements: List<Pair<String, String>> = emptyList(),
    val packageMoves: List<Pair<String, String>> = emptyList(),
    val moves: List<Pair<String, String>> = emptyList(),
    val removals: List<String> = emptyList()
)

data class InstallPlan(
    val outputDir: String,
    val directoryName: String,
    val force: Boolean,
    val rewrite: Rewrite,
    val git: Boolean = false
)

/** The identifiers a project derives from its name and package ID, following kmp.jetbrains.com. */
class ProjectIdentity(val name: String, val packageId: String) {
    val rootProjectName: String = name.replace(" ", "")

    val resourcePackage: String = resourcePackageOf(name)

    val bundleId: String = sanitizeBundleId("$packageId.$rootProjectName")

    companion object {
        // Compose Multiplatform derives the Res class package from the root project name this way.
        fun resourcePackageOf(name: String): String = name.replace(" ", "").lowercase().replace('-', '_')
    }
}

private val URL = Regex("""https?://[^\s"'<>()\[\]{}`]+""")

private val BUNDLE_ID_LINE =
    Regex("""^(\s*(?:BUNDLE_ID|PRODUCT_BUNDLE_IDENTIFIER)\s*=\s*)([^\s$]+)""", RegexOption.MULTILINE)

/**
 * Replaces every occurrence of each key with its value in one left-to-right pass, preferring the
 * longest key, and never inside a URL.
 *
 * One pass matters: a replacement may contain another key, as when the project's package ID
 * extends the template's group, and a second pass would rewrite it again. URLs are skipped
 * because they point at the upstream repository, which keeps its name.
 */
internal fun replaceOutsideUrls(text: String, replacements: List<Pair<String, String>>): String {
    val keys = replacements.filter { it.first.isNotEmpty() }.sortedByDescending { it.first.length }
    if (keys.isEmpty()) return text
    val urls = URL.findAll(text).map { it.range }.iterator()
    var nextUrl = if (urls.hasNext()) urls.next() else null
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val url = nextUrl
        val match = if (url != null && i == url.first) null else keys.firstOrNull { text.startsWith(it.first, i) }
        when {
            url != null && i == url.first -> {
                out.append(text, i, url.last + 1)
                i = url.last + 1
                nextUrl = if (urls.hasNext()) urls.next() else null
            }
            match != null && (url == null || i + match.first.length <= url.first) -> {
                out.append(match.second)
                i += match.first.length
            }
            else -> out.append(text[i++])
        }
    }
    return out.toString()
}

/** Apple allows only ASCII letters, digits, '-' and '.' in a bundle identifier. */
internal fun sanitizeBundleId(raw: String): String = raw.split('.')
    .map { segment -> segment.map { if (it.isAsciiLetterOrDigit() || it == '-') it else '-' }.joinToString("") }
    .filter { it.isNotEmpty() }
    .joinToString(".")

private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

internal fun rewriteText(fileName: String, text: String, replacements: List<Pair<String, String>>): String {
    val replaced = replaceOutsideUrls(text, replacements)
    if (!fileName.endsWith(".xcconfig")) return replaced
    return BUNDLE_ID_LINE.replace(replaced) { it.groupValues[1] + sanitizeBundleId(it.groupValues[2]) }
}

internal fun templateRewrite(template: Template, identity: ProjectIdentity): Rewrite {
    val upstream = template.upstream
    val replacements = buildList {
        add(
            "rootProject.name = \"${upstream.rootProjectName}\"" to
                "rootProject.name = \"${identity.rootProjectName}\""
        )
        add("\"name\": \"${upstream.rootProjectName}\"" to "\"name\": \"${identity.rootProjectName.lowercase()}\"")
        add("BUNDLE_ID=${upstream.packageId}.${upstream.rootProjectName}" to "BUNDLE_ID=${identity.bundleId}")
        upstream.resourcePackage?.let { add("$it." to "${identity.resourcePackage}.") }
        upstream.group?.let { add("group = \"$it\"" to "group = \"${identity.packageId}\"") }
        upstream.androidNamespace?.let { add(it to identity.packageId) }
        upstream.appName?.let { add(it to identity.name) }
        add(upstream.packageId to identity.packageId)
        add(upstream.rootProjectName to identity.name)
    }
    return Rewrite(
        replacements = replacements,
        packageMoves = listOf(upstream.packageId.replace('.', '/') to identity.packageId.replace('.', '/')),
        moves = listOfNotNull(template.scaffolding.readme?.let { it to "README.md" }),
        removals = template.scaffolding.remove
    )
}
