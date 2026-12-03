package io.chornge.kmpli

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Drives the wizard over its numbered-prompt path, which is what terminals without raw mode get.
 * Platform choices are numbered android 1, ios 2, desktop 3, web 4, server 5, Done 6, Back 7.
 */
class TuiWizardFlowTest {

    private class Run(val result: ProjectRequest?, val output: String, val exhausted: Boolean)

    private fun run(vararg input: String, existing: Set<String> = emptySet()): Run {
        val recorder = TerminalRecorder(width = 100, height = 40)
        recorder.inputLines += input.toList()
        val wizard = TuiWizard(Terminal(terminalInterface = recorder), interactive = false, targetExists = { it in existing })
        val result = wizard.run()
        return Run(result, recorder.output(), wizard.wasInputExhausted)
    }

    private val ProjectRequest?.template get() = (this?.source as? ProjectSource.FromTemplate)?.template
    private val ProjectRequest?.platforms get() = this?.source as? ProjectSource.FromPlatforms

    // --- templates --------------------------------------------------------------------

    @Test
    fun aTemplateRunProducesATemplateRequest() {
        val run = run("1", "3", "MyApp", "com.acme.app", "1")
        assertEquals(ProjectRequest("MyApp", "com.acme.app", ProjectSource.FromTemplate(Template.Library)), run.result)
    }

    @Test
    fun templatesAreNotAskedAboutTests() {
        assertFalse(run("1", "3", "MyApp", "com.acme.app", "1").output.contains("Sample tests"))
    }

    @Test
    fun everyTemplateIsOffered() {
        for ((index, template) in Template.all.withIndex()) {
            assertEquals(template, run("1", "${index + 1}", "MyApp", "com.acme.app", "1").result.template)
        }
    }

    @Test
    fun emptyAnswersFallBackToTheSharedDefaults() {
        val result = run("1", "3", "", "", "1").result
        assertEquals(ProjectRules.DEFAULT_NAME, result?.name)
        assertEquals(ProjectRules.defaultPackageId(ProjectRules.DEFAULT_NAME), result?.packageId)
    }

    @Test
    fun theDefaultPackageIdFollowsANameChangedOnTheWayBack() {
        val result = run("1", "3", "First", "<", "Second", "", "1").result
        assertEquals("Second", result?.name)
        assertEquals("org.cmp.second", result?.packageId)
    }

    @Test
    fun anAcceptedDefaultPackageIdFollowsARenameFromTheSummary() {
        // Accept the suggested ID, then edit the name from the summary.
        val result = run("1", "3", "First", "", "2", "1", "Second", "1").result
        assertEquals("org.cmp.second", result?.packageId)
    }

    @Test
    fun aTypedPackageIdSurvivesARename() {
        val result = run("1", "3", "First", "com.acme.mine", "2", "1", "Second", "1").result
        assertEquals("com.acme.mine", result?.packageId)
    }

    @Test
    fun typingTheBackSignReturnsToTheTemplateChoice() {
        val run = run("1", "3", "<", "1", "MyApp", "com.acme.app", "1")
        assertEquals(Template.SharedUi, run.result.template)
        assertTrue(run.output.split("Pick a template").size > 2, "the template prompt should reappear")
    }

    // --- editing from the summary ------------------------------------------------------
    // The edit list is numbered Name 1, Package 2, Template 3, Back 4 for a template.

    @Test
    fun anEditedNameGoesStraightBackToTheSummary() {
        val run = run("1", "3", "First", "com.acme.app", "2", "1", "Second", "1")
        assertEquals(ProjectRequest("Second", "com.acme.app", ProjectSource.FromTemplate(Template.Library)), run.result)
        assertEquals(1, run.output.split("Pick a template").size - 1, "the template must not be asked again")
        assertEquals(2, run.output.split("Review your project").size - 1, run.output)
    }

    @Test
    fun anEditedTemplateKeepsTheNameAndPackage() {
        val run = run("1", "3", "MyApp", "com.acme.app", "2", "3", "1", "1")
        assertEquals(ProjectRequest("MyApp", "com.acme.app", ProjectSource.FromTemplate(Template.SharedUi)), run.result)
    }

    @Test
    fun aTemplateThatCannotUseTheNameAsksForAnother() {
        // The library has no Compose resources, so it accepts a keyword name the app templates refuse.
        val run = run("1", "3", "Class", "com.acme.app", "2", "3", "1", "MyApp", "1")
        assertEquals(ProjectRequest("MyApp", "com.acme.app", ProjectSource.FromTemplate(Template.SharedUi)), run.result)
        assertTrue(run.output.contains("keyword"), run.output)
    }

    @Test
    fun backFromTheEditListChangesNothing() {
        val run = run("1", "3", "MyApp", "com.acme.app", "2", "4", "1")
        assertEquals(ProjectRequest("MyApp", "com.acme.app", ProjectSource.FromTemplate(Template.Library)), run.result)
    }

    @Test
    fun goingBackDuringAnEditCanSwitchToPlatforms() {
        // Edit the template, go back from it to the start, and pick platforms instead.
        val result = run("1", "3", "MyApp", "com.acme.app", "2", "3", "6", "2", "6", "1").result
        assertEquals("MyApp", result?.name)
        assertEquals("com.acme.app", result?.packageId)
        assertEquals(ProjectRules.parsePlatforms(null), result.platforms?.platforms)
    }

    @Test
    fun cancelingAtConfirmationReturnsNothing() {
        val run = run("1", "3", "MyApp", "com.acme.app", "3")
        assertNull(run.result)
        assertFalse(run.exhausted)
    }

    // --- validation, before anything is created ----------------------------------------

    @Test
    fun anInvalidNameIsReAskedWithoutLosingTheSession() {
        val run = run("1", "3", "1App", "MyApp", "com.acme.app", "1")
        assertEquals("MyApp", run.result?.name)
        assertTrue(run.output.contains("must start with a Latin letter"), run.output)
    }

    @Test
    fun anInvalidPackageIdIsReAsked() {
        val run = run("1", "3", "MyApp", "app", "org.class.app", "com.acme.app", "1")
        assertEquals("com.acme.app", run.result?.packageId)
        assertTrue(run.output.contains("at least one '.'"), run.output)
        assertTrue(run.output.contains("'class' is a Java or Kotlin keyword"), run.output)
    }

    @Test
    fun aNameThatIsAlreadyTakenIsReAsked() {
        val run = run("1", "3", "Taken", "Free", "com.acme.app", "1", existing = setOf("Taken"))
        assertEquals("Free", run.result?.name)
        assertTrue(run.output.contains("'Taken' already exists"), run.output)
    }

    // --- numbered choices -------------------------------------------------------------

    @Test
    fun aTypoReAsksInsteadOfCanceling() {
        val run = run("x", "9", "1", "3", "MyApp", "com.acme.app", "1")
        assertEquals(Template.Library, run.result.template)
        assertTrue(run.output.contains("Enter a number from 1 to 2"), run.output)
    }

    @Test
    fun aKeywordNameForAnAppTemplateIsAskedAgain() {
        val run = run("1", "1", "Class", "MyApp", "com.acme.app", "1")
        assertEquals("MyApp", run.result?.name)
        assertTrue(run.output.contains("keyword"), run.output)
    }

    @Test
    fun aProjectCanBeNamedBack() {
        assertEquals("Back", run("1", "3", "Back", "com.acme.app", "1").result?.name)
    }

    @Test
    fun qCancelsDeliberately() {
        val run = run("q")
        assertNull(run.result)
        assertFalse(run.exhausted, "quitting is a choice, not missing input")
        assertTrue(run.output.contains("Canceled"))
    }

    @Test
    fun exhaustedInputEndsTheWizardAndIsReportedAsSuch() {
        val run = run("1")
        assertNull(run.result)
        assertTrue(run.exhausted)
    }

    @Test
    fun aCompletedRunIsNotMistakenForExhaustedInput() {
        assertFalse(run("1", "3", "MyApp", "com.acme.app", "1").exhausted)
    }

    // --- platforms --------------------------------------------------------------------

    @Test
    fun aPlatformRunCarriesEveryChoice() {
        // Toggle iOS off and on again to pick SwiftUI, then decline tests and choose the Kotlin Toolchain.
        val result = run("2", "2", "2", "2", "6", "MyApp", "com.acme.app", "2", "2", "1").result
        assertEquals(listOf(PlatformConfig("android", "compose"), PlatformConfig("ios", "swiftui")), result.platforms?.platforms)
        assertEquals(false, result.platforms?.includeTests)
        assertEquals(BuildSystem.KOTLIN, result.platforms?.buildSystem)
    }

    // Once a UI is chosen, the platform's label carries color codes, so deselecting it must not
    // rely on parsing the label.
    @Test
    fun aPlatformWithAChosenUiCanBeDeselected() {
        val result = run("2", "4", "2", "4", "6", "MyApp", "com.acme.app", "1", "1", "1").result
        assertEquals(listOf("android", "ios"), result.platforms?.platforms?.map { it.name })
    }

    @Test
    fun doneWithNothingSelectedIsRefused() {
        val run = run("2", "1", "2", "6", "3", "6", "MyApp", "com.acme.app", "1", "1", "1")
        assertEquals(listOf(PlatformConfig("desktop", "compose")), run.result.platforms?.platforms)
        assertTrue(run.output.contains("Select at least one platform"), run.output)
    }

    @Test
    fun qInTheUiChoiceQuitsLikeEverywhereElse() {
        val run = run("2", "2", "2", "q")
        assertNull(run.result)
        assertFalse(run.exhausted, "quitting is a choice, not missing input")
    }

    @Test
    fun anEditedPlatformSettingGoesStraightBackToTheSummary() {
        // The edit list for platforms is Name 1, Package 2, Platforms 3, Build 4, Tests 5, Back 6.
        val run = run("2", "6", "MyApp", "com.acme.app", "1", "1", "2", "5", "2", "1")
        assertEquals(false, run.result.platforms?.includeTests)
        assertEquals(BuildSystem.GRADLE, run.result.platforms?.buildSystem)
        assertEquals("com.acme.app", run.result?.packageId)
        assertEquals(1, run.output.split("Build system").size - 1, "the build system must not be asked again")
    }

    @Test
    fun serverNeedsNoUiChoice() {
        val result = run("2", "5", "6", "MyApp", "com.acme.app", "1", "1", "1").result
        assertEquals(PlatformConfig("server", null), result.platforms?.platforms?.last())
    }
}
