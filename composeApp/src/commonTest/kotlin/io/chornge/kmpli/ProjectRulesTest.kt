package io.chornge.kmpli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectRulesTest {

    // --- names ------------------------------------------------------------------------

    @Test
    fun names_acceptWhatTheGeneratorAccepts() {
        for (name in listOf("A", "MyApp", "My App", "My-App_2", "a".repeat(ProjectRules.MAX_NAME_LENGTH))) {
            assertNull(ProjectRules.nameError(name), name)
        }
    }

    // kmp.jetbrains.com answers "Project name must start with Latin character" for these.
    @Test
    fun names_mustStartWithALetter() {
        for (name in listOf("1App", "-app", "_app")) {
            assertTrue(ProjectRules.nameError(name)!!.contains("start with a Latin letter"), name)
        }
    }

    // The name becomes a directory, and a trailing space in a directory name is easy to miss.
    @Test
    fun names_mustNotStartOrEndWithWhitespace() {
        for (name in listOf("Trail ", " Trail", "Trail\t", "  Trail  ")) {
            assertEquals(
                "Project name must not start or end with whitespace: '$name'. Did you mean 'Trail'?",
                ProjectRules.nameError(name),
                name
            )
        }
        assertEquals(
            "Project name must not start or end with whitespace: ' 1App'.",
            ProjectRules.nameError(" 1App"),
            "a trimmed name that is still invalid is not suggested"
        )
    }

    @Test
    fun names_rejectCharactersOutsideTheAllowedSet() {
        for (name in listOf("My.App", "a\$b", "Café", "My@Project!")) {
            assertNotNull(ProjectRules.nameError(name), name)
        }
    }

    // The resource package comes from the name, and `import class.shared.generated.resources.Res`
    // does not compile.
    @Test
    fun names_cannotMakeAKeywordTheResourcePackageOfAComposeProject() {
        val appTemplate = ProjectSource.FromTemplate(Template.SharedUi)
        val composeUi = ProjectSource.FromPlatforms(listOf(PlatformConfig("android", "compose")))
        for (name in listOf("Class", "In", "Is", "Object", "Package", "Fun")) {
            assertTrue(ProjectRules.resourcePackageError(name, appTemplate)!!.contains("keyword"), name)
            assertTrue(ProjectRules.resourcePackageError(name, composeUi)!!.contains("keyword"), name)
        }
        assertNull(ProjectRules.resourcePackageError("My Class", appTemplate))
    }

    @Test
    fun names_mayBeKeywordsWhereNothingUsesComposeResources() {
        val library = ProjectSource.FromTemplate(Template.Library)
        val serverOnly = ProjectSource.FromPlatforms(listOf(PlatformConfig("server", null)))
        assertNull(ProjectRules.resourcePackageError("Object", library))
        assertNull(ProjectRules.resourcePackageError("Object", serverOnly))
    }

    @Test
    fun names_haveALengthLimitAndCannotBeEmpty() {
        assertNotNull(ProjectRules.nameError(""))
        assertNotNull(ProjectRules.nameError("a".repeat(ProjectRules.MAX_NAME_LENGTH + 1)))
    }

    // --- package IDs ------------------------------------------------------------------

    @Test
    fun packageIds_acceptWhatTheGeneratorAccepts() {
        for (id in listOf("org.example", "com.acme.my_app", "a.a_", "com.example123.app456", "org.record.app")) {
            assertNull(ProjectRules.packageIdError(id), id)
        }
    }

    // kmp.jetbrains.com answers "Project ID must contain at least one '.' separator" for this.
    @Test
    fun packageIds_needAtLeastTwoSegments() {
        assertTrue(ProjectRules.packageIdError("app")!!.contains("at least one '.'"))
    }

    @Test
    fun packageIds_rejectSegmentsTheGeneratorRejects() {
        for (id in listOf("com.Example.app", "org.1abc.x", "org.example-app", "org._x.y", "org..example", "org.example.")) {
            assertTrue(ProjectRules.packageIdError(id)!!.contains("lowercase Latin letter"), id)
        }
    }

    // The generator rejects Java keywords. Kotlin's hard keywords would produce a package that
    // does not compile, so they are rejected here even though the generator lets them through.
    @Test
    fun packageIds_rejectJavaAndKotlinKeywords() {
        for (keyword in listOf("class", "int", "goto", "const", "interface", "fun", "val", "object", "when", "is")) {
            val message = ProjectRules.packageIdError("org.$keyword.app")
            assertTrue(message!!.contains("'$keyword' is a Java or Kotlin keyword"), keyword)
        }
    }

    @Test
    fun packageIds_haveALengthLimit() {
        assertNull(ProjectRules.packageIdError("a." + "a".repeat(ProjectRules.MAX_PACKAGE_ID_LENGTH - 2)))
        assertNotNull(ProjectRules.packageIdError("a." + "a".repeat(ProjectRules.MAX_PACKAGE_ID_LENGTH - 1)))
    }

    // --- defaults ---------------------------------------------------------------------

    @Test
    fun defaultPackageId_isDerivedFromTheName() {
        assertEquals("org.cmp.cmpproject", ProjectRules.defaultPackageId(ProjectRules.DEFAULT_NAME))
        assertEquals("org.cmp.myapptest", ProjectRules.defaultPackageId("My-App_Test"))
        assertEquals("org.cmp.myapptest", ProjectRules.defaultPackageId("My App Test"))
    }

    @Test
    fun defaultPackageId_fallsBackWhenTheNameCannotBeASegment() {
        assertEquals("org.cmp.project", ProjectRules.defaultPackageId("Class"))
        assertEquals("org.cmp.project", ProjectRules.defaultPackageId("---"))
    }

    @Test
    fun defaultPackageId_isAlwaysValidForAValidName() {
        for (name in listOf("A", "Fun", "Object", "My App", "x_1", "a".repeat(ProjectRules.MAX_NAME_LENGTH))) {
            assertNull(ProjectRules.nameError(name), name)
            assertNull(ProjectRules.packageIdError(ProjectRules.defaultPackageId(name)), name)
        }
    }

    // --- platforms --------------------------------------------------------------------

    @Test
    fun platforms_defaultToAndroidAndIos() {
        assertEquals(
            listOf(PlatformConfig("android", "compose"), PlatformConfig("ios", "compose")),
            ProjectRules.parsePlatforms(null)
        )
    }

    @Test
    fun platforms_takeAnExplicitUiOrDefaultToCompose() {
        val parsed = ProjectRules.parsePlatforms(" android , ios(swiftui), web(react) ,desktop")
        assertEquals(listOf("compose", "swiftui", "react", "compose"), parsed.map { it.ui })
    }

    @Test
    fun platforms_serverHasNoUi() {
        assertEquals(PlatformConfig("server", null), ProjectRules.parsePlatforms("server").single())
    }

    @Test
    fun platforms_tolerateSpacingAroundTheUi() {
        assertEquals("swiftui", ProjectRules.parsePlatforms("ios (swiftui)").single().ui)
        assertEquals("swiftui", ProjectRules.parsePlatforms("ios( swiftui )").single().ui)
    }

    @Test
    fun platforms_rejectMalformedEntriesQuotingTheText() {
        val unbalanced = assertFailsWith<InvalidInputException> { ProjectRules.parsePlatforms("ios(swiftui") }
        assertTrue(unbalanced.message!!.contains("'ios(swiftui'"))
        val empty = assertFailsWith<InvalidInputException> { ProjectRules.parsePlatforms("android,,ios") }
        assertTrue(empty.message!!.contains("Empty platform entry in 'android,,ios'"))
        assertFailsWith<InvalidInputException> { ProjectRules.parsePlatforms("android!!!") }
        assertFailsWith<InvalidInputException> { ProjectRules.parsePlatforms("ios()") }
    }

    @Test
    fun platforms_rejectAUiThePlatformDoesNotOffer() {
        assertFailsWith<InvalidInputException> { ProjectRules.parsePlatforms("android(swiftui)") }
    }

    @Test
    fun buildSystem_defaultsToGradleAndIgnoresCase() {
        assertEquals(BuildSystem.GRADLE, ProjectRules.parseBuildSystem(null))
        assertEquals(BuildSystem.KOTLIN, ProjectRules.parseBuildSystem("KOTLIN"))
        val message = assertFailsWith<InvalidInputException> { ProjectRules.parseBuildSystem("maven") }.message!!
        assertTrue(message.contains("gradle, kotlin"), message)
    }

    // --- templates --------------------------------------------------------------------

    @Test
    fun templates_resolveCaseInsensitively() {
        assertEquals("shared-ui", Template.fromId("SHARED-UI")?.id)
        assertNull(Template.fromId("nope"))
        assertEquals(5, Template.all.map { it.id }.toSet().size)
    }
}
