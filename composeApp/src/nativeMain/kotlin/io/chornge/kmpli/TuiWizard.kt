package io.chornge.kmpli

import com.github.ajalt.mordant.rendering.TextColors.brightCyan
import com.github.ajalt.mordant.rendering.TextColors.brightGreen
import com.github.ajalt.mordant.rendering.TextColors.brightMagenta
import com.github.ajalt.mordant.rendering.TextColors.brightRed
import com.github.ajalt.mordant.rendering.TextColors.brightYellow
import com.github.ajalt.mordant.rendering.TextColors.gray
import com.github.ajalt.mordant.rendering.TextStyles.bold
import com.github.ajalt.mordant.terminal.Terminal
import okio.FileSystem
import okio.Path.Companion.toPath

@Suppress("TooManyFunctions")
class TuiWizard(
    private val terminal: Terminal = Terminal(),
    // Injectable because a TerminalRecorder reports raw mode as supported and then never sends a
    // key event, so the numbered fallback would otherwise be unreachable from a test.
    interactive: Boolean? = null,
    private val targetExists: (String) -> Boolean = { FileSystem.SYSTEM.metadataOrNull(it.toPath()) != null }
) {
    private val accent = brightMagenta
    private val highlight = brightCyan
    private val muted = gray
    private val success = brightGreen
    private val warning = brightYellow
    private val danger = brightRed

    private val input = WizardInput(terminal, interactive)

    internal val wasInputExhausted: Boolean get() = input.exhausted

    companion object {
        internal val PLATFORM_NAMES = mapOf(
            "android" to "Android",
            "ios" to "iOS",
            "desktop" to "Desktop",
            "web" to "Web",
            "server" to "Server"
        )

        internal val UI_LABELS = mapOf(
            "compose" to "Compose - shared UI across platforms",
            "swiftui" to "SwiftUI - native iOS experience",
            "react" to "React - TypeScript/React"
        )

        private const val BACK_OPTION = "← Back"
        private const val DONE_OPTION = "✓ Done"
        // No project name or package ID can start with it, so it never stands for one.
        private const val BACK_WORD = "<"

        internal fun platformLabel(id: String, chosen: Map<String, String?>): String {
            val check = if (id in chosen) brightGreen("✓") else gray("○")
            val hasChoice = (ProjectRules.UI_OPTIONS[id]?.size ?: 0) > 1
            val ui = chosen[id]?.takeIf { hasChoice }?.let { " " + gray("($it)") } ?: ""
            return "$check ${PLATFORM_NAMES.getValue(id)}$ui"
        }
    }

    private var template: Template? = null
    private var platforms: List<PlatformConfig> = ProjectRules.parsePlatforms(null)
    private var projectName = ""
    private var packageId = ""
    private var includeTests = true
    private var buildSystem = BuildSystem.GRADLE

    private val resolvedName get() = projectName.ifEmpty { ProjectRules.DEFAULT_NAME }
    private val resolvedPackageId get() = packageId.ifEmpty { ProjectRules.defaultPackageId(resolvedName) }

    private var result: ProjectRequest? = null

    private var editing = false

    /** Returns the project to create, or null when the user cancels or input runs out. */
    fun run(): ProjectRequest? {
        terminal.println()
        terminal.println(muted("  Create CMP/KMP projects in seconds."))
        terminal.println()
        var step: Step? = Step.START
        while (step != null && result == null) step = next(step)
        if (result == null && !input.exhausted) {
            terminal.println()
            terminal.println(muted("  Canceled."))
        }
        return result
    }

    private fun next(step: Step): Step? {
        val usingTemplate = template != null
        return when (step) {
            Step.START -> promptStart()
            Step.TEMPLATE -> promptTemplate().then(Step.START) { template = it; afterSource() }
            Step.PLATFORMS -> promptPlatforms().then(Step.START) { platforms = it; afterSource() }
            Step.NAME -> promptProjectName().then(if (usingTemplate) Step.TEMPLATE else Step.PLATFORMS) {
                projectName = it
                reviewOr(Step.PACKAGE)
            }
            Step.PACKAGE -> promptPackageId().then(Step.NAME) {
                // Accepting the suggestion keeps it derived, so renaming the project later updates it.
                packageId = it.takeUnless { id -> id == ProjectRules.defaultPackageId(resolvedName) }.orEmpty()
                reviewOr(if (usingTemplate) Step.CONFIRM else Step.TESTS)
            }
            Step.TESTS -> promptIncludeTests().then(Step.PACKAGE) { includeTests = it; reviewOr(Step.BUILD) }
            Step.BUILD -> promptBuildSystem().then(Step.TESTS) { buildSystem = it; Step.CONFIRM }
            Step.CONFIRM -> promptConfirmation(request())
            Step.EDIT -> promptEdit()
        }
    }

    private fun reviewOr(step: Step): Step = if (editing) Step.CONFIRM else step

    private fun afterSource(): Step {
        val problem = if (editing) ProjectRules.resourcePackageError(resolvedName, request().source) else null
        return when {
            !editing -> Step.NAME
            problem == null -> Step.CONFIRM
            else -> Step.NAME.also { terminal.println(danger("  ✗ $problem")) }
        }
    }

    private fun request() = ProjectRequest(
        name = resolvedName,
        packageId = resolvedPackageId,
        source = template?.let { ProjectSource.FromTemplate(it) }
            ?: ProjectSource.FromPlatforms(platforms, includeTests, buildSystem)
    )

    private fun promptStart(): Step? {
        terminal.println(bold("  How would you like to start?"))
        terminal.println()
        return when (input.choose(listOf("Use a template (recommended)", "Custom platform selection"))) {
            0 -> Step.TEMPLATE.also { template = template ?: Template.all.first() }
            1 -> Step.PLATFORMS.also { template = null }
            else -> null
        }
    }

    private fun promptTemplate(): NavResult<Template> {
        terminal.println()
        terminal.println(bold("  Pick a template"))
        terminal.println()
        val labels = Template.all.map { "${it.id} - ${it.description}" } + BACK_OPTION
        return when (val index = input.choose(labels, startIndex = Template.all.indexOf(template).coerceAtLeast(0))) {
            null -> NavResult.Cancel
            Template.all.size -> NavResult.Back
            else -> NavResult.Next(Template.all[index])
        }
    }

    private fun promptPlatforms(): NavResult<List<PlatformConfig>> {
        terminal.println()
        terminal.println(bold("  Select platforms"))
        terminal.println(muted("  Toggle platforms on/off, then select Done"))
        terminal.println()

        val ids = ProjectRules.UI_OPTIONS.keys.toList()
        val chosen = platforms.associate { it.name to it.ui }.toMutableMap()
        val done = ids.size
        var cursor = 0
        var result: NavResult<List<PlatformConfig>>? = null
        while (result == null) {
            val labels = ids.map { platformLabel(it, chosen) } + listOf(DONE_OPTION, BACK_OPTION)
            val index = input.choose(labels, showHint = false, startIndex = cursor, defaultIndex = done)
            cursor = index ?: cursor
            result = when {
                index == null -> NavResult.Cancel
                index == done + 1 -> NavResult.Back
                index == done && chosen.isEmpty() -> null.also {
                    terminal.println(danger("  ✗ Select at least one platform"))
                }
                index == done -> NavResult.Next(ids.filter { it in chosen }.map { PlatformConfig(it, chosen[it]) })
                ids[index] in chosen -> null.also { chosen.remove(ids[index]) }
                else -> NavResult.Cancel.takeUnless { pickUi(ids[index], chosen) }
            }
        }
        return result
    }

    /** Turns [platformId] on with the UI the user picks, or returns false if they quit instead. */
    private fun pickUi(platformId: String, chosen: MutableMap<String, String?>): Boolean {
        val options = ProjectRules.UI_OPTIONS.getValue(platformId)
        val index = if (options.size < 2) {
            0
        } else {
            terminal.println()
            terminal.println(bold("  ${PLATFORM_NAMES.getValue(platformId)} UI framework"))
            terminal.println()
            input.choose(options.map { UI_LABELS[it] ?: it }) ?: return false
        }
        chosen[platformId] = options.getOrNull(index)
        return true
    }

    private fun promptProjectName(): NavResult<String> {
        terminal.println()
        terminal.println(bold("  Configure your project"))
        terminal.println(muted("  Type '$BACK_WORD' to go back"))
        terminal.println()
        return promptText("Project name", resolvedName) { name ->
            ProjectRules.nameError(name)
                ?: ProjectRules.resourcePackageError(name, request().source)
                ?: "'$name' already exists in this directory".takeIf { targetExists(name) }
        }
    }

    private fun promptPackageId(): NavResult<String> =
        promptText("Package ID", resolvedPackageId) { ProjectRules.packageIdError(it) }

    // Re-asks until the answer is valid, so a typo never costs the answers already given.
    private fun promptText(label: String, default: String, problem: (String) -> String?): NavResult<String> {
        terminal.println(muted("  default: $default"))
        var result: NavResult<String>? = null
        while (result == null) {
            val answer = input.ask(label, default)
            val value = answer?.trim()?.ifEmpty { default }
            val goBack = value == BACK_WORD
            val error = value?.takeUnless { goBack }?.let(problem)
            result = when {
                value == null -> NavResult.Cancel
                goBack -> NavResult.Back
                error != null -> null.also { terminal.println(danger("  ✗ $error")) }
                else -> NavResult.Next(value)
            }
        }
        return result
    }

    private fun promptIncludeTests(): NavResult<Boolean> {
        terminal.println()
        terminal.println(bold("  Sample tests"))
        terminal.println()
        val options = listOf("Yes, include sample tests", "No tests", BACK_OPTION)
        return when (input.choose(options, startIndex = if (includeTests) 0 else 1)) {
            0 -> NavResult.Next(true)
            1 -> NavResult.Next(false)
            2 -> NavResult.Back
            else -> NavResult.Cancel
        }
    }

    private fun promptBuildSystem(): NavResult<BuildSystem> {
        terminal.println()
        terminal.println(bold("  Build system"))
        terminal.println()
        val options = listOf(
            "Gradle - flexible, mature plugin ecosystem",
            "Kotlin Toolchain - declarative, easier to read",
            BACK_OPTION
        )
        return when (val index = input.choose(options, startIndex = buildSystem.ordinal)) {
            null -> NavResult.Cancel
            BuildSystem.entries.size -> NavResult.Back
            else -> NavResult.Next(BuildSystem.entries[index])
        }
    }

    private fun promptConfirmation(request: ProjectRequest): Step? {
        editing = false
        terminal.println()
        terminal.println(bold("  Review your project"))
        terminal.println()
        terminal.println(muted("  ─────────────────────────────────────"))
        terminal.println()
        terminal.println("  ${muted("Name")}        ${highlight(request.name)}")
        terminal.println("  ${muted("Package")}     ${highlight(request.packageId)}")
        when (val source = request.source) {
            is ProjectSource.FromTemplate ->
                terminal.println("  ${muted("Template")}    ${highlight(source.template.id)}")
            is ProjectSource.FromPlatforms -> {
                val list = source.platforms.joinToString(muted(", ").toString()) { platform ->
                    val ui = platform.ui?.takeIf { it != "compose" }?.let { muted("($it)").toString() } ?: ""
                    "${highlight(platform.name)}$ui"
                }
                terminal.println("  ${muted("Platforms")}   $list")
                terminal.println("  ${muted("Build")}       ${highlight(source.buildSystem.id)}")
                val tests = if (source.includeTests) success("yes") else warning("no")
                terminal.println("  ${muted("Tests")}       $tests")
            }
        }
        terminal.println("  ${muted("Location")}    ${highlight("./${request.name}")}")
        terminal.println()
        terminal.println(muted("  ─────────────────────────────────────"))
        terminal.println()

        return when (input.choose(listOf("Create project", "Edit settings", "Cancel"))) {
            0 -> null.also { result = request }
            1 -> Step.EDIT
            else -> null
        }
    }

    private fun promptEdit(): Step? {
        terminal.println()
        terminal.println(bold("  Edit a setting"))
        terminal.println()
        val settings = if (template != null) {
            listOf("Name" to Step.NAME, "Package" to Step.PACKAGE, "Template" to Step.TEMPLATE)
        } else {
            listOf(
                "Name" to Step.NAME,
                "Package" to Step.PACKAGE,
                "Platforms" to Step.PLATFORMS,
                "Build" to Step.BUILD,
                "Tests" to Step.TESTS
            )
        }
        return when (val index = input.choose(settings.map { it.first } + BACK_OPTION)) {
            null -> null
            settings.size -> Step.CONFIRM
            else -> settings[index].second.also { editing = true }
        }
    }


    fun printProgress(message: String) {
        terminal.println()
        terminal.println(accent("  ◐ ") + message)
    }
}

private sealed class NavResult<out T> {
    data class Next<T>(val value: T) : NavResult<T>()
    data object Back : NavResult<Nothing>()
    data object Cancel : NavResult<Nothing>()
}

private enum class Step { START, TEMPLATE, PLATFORMS, NAME, PACKAGE, TESTS, BUILD, CONFIRM, EDIT }

private inline fun <T> NavResult<T>.then(back: Step, next: (T) -> Step?): Step? = when (this) {
    is NavResult.Next -> next(value)
    NavResult.Back -> back
    NavResult.Cancel -> null
}
